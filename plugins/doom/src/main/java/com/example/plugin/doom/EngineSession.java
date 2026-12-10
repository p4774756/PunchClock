package com.example.plugin.doom;

import java.awt.Image;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 一局遊戲（#1644）：每次開始都用新的類別載入器載入 Mocha Doom 引擎（引擎有很多靜態狀態），
 * 在自己的背景執行緒跑；結束後關掉載入器，引擎的類別、記憶體與檔案控制代碼一起釋放。
 *
 * <p>外掛與引擎之間只傳 JDK 型別（{@link Image}、{@link KeyEvent}、{@link Consumer}），用反射呼叫
 * {@code mochadoom.EmbeddedHost}，引擎類別不會漏進外掛的載入器。
 */
final class EngineSession {

    /** Mocha Doom 原始碼的頂層套件（{@code plugins/doom/src/main/java} 底下除了 com 以外的資料夾）。 */
    static final Set<String> ENGINE_PACKAGES = Set.of(
            "automap", "awt", "boom", "data", "defines", "demo", "doom", "f", "g", "hu", "i", "m",
            "mochadoom", "n", "p", "pooling", "rr", "s", "savegame", "st", "timing", "utils", "v", "w");
    static final String HOST_CLASS = "mochadoom.EmbeddedHost";

    interface Listener {
        /** 引擎執行緒呼叫：新畫面。 */
        void frame(Image image);

        /** 引擎執行緒呼叫：這局結束（exitCode 0 為正常離開；error 為引擎例外）。 */
        void ended(int exitCode, Throwable error);
    }

    private final ClassLoader loader;
    private final Method setPaused;
    private final Method requestStop;
    private final Method key;
    private final Thread thread;
    private volatile boolean alive = true;
    private volatile boolean paused;

    private EngineSession(ClassLoader loader, Method run, Method setPaused, Method requestStop, Method key,
                          String[] argv, File engineDir, Listener listener) {
        this.loader = loader;
        this.setPaused = setPaused;
        this.requestStop = requestStop;
        this.key = key;
        Consumer<Image> sink = listener::frame;
        this.thread = new Thread(() -> {
            int code = 0;
            Throwable error = null;
            Thread.currentThread().setContextClassLoader(loader);
            try {
                code = (Integer) run.invoke(null, argv, engineDir, sink);
            } catch (InvocationTargetException e) {
                error = e.getCause() == null ? e : e.getCause();
            } catch (Throwable t) {
                error = t;
            } finally {
                alive = false;
                closeLoader();
                listener.ended(code, error);
            }
        }, "syshelper-doom");
        thread.setDaemon(true);
        thread.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
    }

    /** 啟動一局。{@code wad} 必須是 IWAD；{@code sound} 為 false 時引擎完全不開音效裝置。 */
    static EngineSession start(Path wad, Path engineDir, boolean sound, Listener listener) throws IOException {
        Files.createDirectories(engineDir);
        ClassLoader loader = newEngineLoader();
        try {
            Class<?> host = Class.forName(HOST_CLASS, true, loader);
            Method run = host.getMethod("run", String[].class, File.class, Consumer.class);
            Method setPaused = host.getMethod("setPaused", boolean.class);
            Method requestStop = host.getMethod("requestStop");
            Method key = host.getMethod("key", KeyEvent.class, boolean.class);
            EngineSession s = new EngineSession(loader, run, setPaused, requestStop, key,
                    arguments(wad, sound), engineDir.toFile(), listener);
            s.thread.start();
            return s;
        } catch (ReflectiveOperationException | LinkageError e) {
            if (loader instanceof URLClassLoader) {
                ((URLClassLoader) loader).close();
            }
            throw new IOException("載入遊戲引擎失敗：" + e, e);
        }
    }

    static String[] arguments(Path wad, boolean sound) {
        List<String> args = new ArrayList<>();
        args.add("-iwad");
        args.add(wad.toAbsolutePath().toString());
        // 320×200 原生解析度，由面板放大：最省 CPU
        args.add("-multiply");
        args.add("1");
        if (!sound) {
            args.add("-nosound");
            args.add("-nomusic");
        }
        return args.toArray(new String[0]);
    }

    /** 子優先的載入器：引擎套件由自己從外掛 jar（或測試時的 classes 資料夾）重新載入，其餘交給外掛。 */
    static ClassLoader newEngineLoader() throws IOException {
        ClassLoader parent = EngineSession.class.getClassLoader();
        java.security.CodeSource cs = EngineSession.class.getProtectionDomain().getCodeSource();
        URL src = cs == null ? null : cs.getLocation();
        if (src == null) {
            throw new IOException("找不到外掛檔案位置");
        }
        return new EngineClassLoader(src, parent);
    }

    static boolean isEnginePackage(String className) {
        int dot = className.indexOf('.');
        return dot > 0 && ENGINE_PACKAGES.contains(className.substring(0, dot));
    }

    static final class EngineClassLoader extends URLClassLoader {
        static {
            registerAsParallelCapable();
        }

        EngineClassLoader(URL src, ClassLoader parent) {
            super("syshelper-doom-engine", new URL[] {src}, parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!isEnginePackage(name)) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null) {
                    c = findClass(name);
                }
                if (resolve) {
                    resolveClass(c);
                }
                return c;
            }
        }
    }

    boolean isAlive() {
        return alive;
    }

    boolean isPaused() {
        return paused;
    }

    ClassLoader loader() {
        return loader;
    }

    void setPaused(boolean value) {
        paused = value;
        invoke(setPaused, value);
    }

    /** 要求結束：引擎下一個畫面就離開迴圈。 */
    void stop() {
        invoke(requestStop);
    }

    /** 等這局真的結束（毫秒）；回傳是否已結束。 */
    boolean await(long millis) throws InterruptedException {
        thread.join(Math.max(1, millis));
        return !thread.isAlive();
    }

    void key(KeyEvent e, boolean down) {
        invoke(key, e, down);
    }

    private void invoke(Method m, Object... args) {
        if (!alive) {
            return;
        }
        try {
            m.invoke(null, args);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 引擎剛好結束；忽略
        }
    }

    private void closeLoader() {
        if (loader instanceof URLClassLoader) {
            try {
                ((URLClassLoader) loader).close();
            } catch (IOException ignored) {
                // 已關
            }
        }
    }
}
