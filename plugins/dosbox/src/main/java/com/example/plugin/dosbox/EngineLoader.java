package com.example.plugin.dosbox;

import java.io.Closeable;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.CodeSource;

/**
 * 每次開機用一個全新的類別載入器載入 jDOSBox（#1649）。jDOSBox 是 C++ DOSBox 的直譯移植，
 * 狀態都放在靜態欄位；換一個載入器就等於全新的模擬器，關掉後整包類別連同記憶體一起被回收。
 */
final class EngineLoader {

    static final String BRIDGE_CLASS = "jdos.gui.SysHelperBridge";
    static final String ENGINE_PACKAGE = "jdos.";

    private EngineLoader() {
    }

    /** 一次開機：引擎與它專屬的類別載入器。 */
    static final class Session implements Closeable {
        final DosEngine engine;
        final ClassLoader loader;

        Session(DosEngine engine, ClassLoader loader) {
            this.engine = engine;
            this.loader = loader;
        }

        @Override
        public void close() throws IOException {
            if (loader instanceof URLClassLoader) {
                ((URLClassLoader) loader).close();
            }
        }
    }

    static Session open() throws ReflectiveOperationException {
        CodeSource cs = EngineLoader.class.getProtectionDomain().getCodeSource();
        if (cs == null || cs.getLocation() == null) {
            throw new ClassNotFoundException("找不到外掛檔案位置");
        }
        ChildFirstLoader loader = new ChildFirstLoader(new URL[] {cs.getLocation()}, EngineLoader.class.getClassLoader());
        Class<?> bridge = Class.forName(BRIDGE_CLASS, true, loader);
        DosEngine engine = (DosEngine) bridge.getDeclaredConstructor().newInstance();
        return new Session(engine, loader);
    }

    /** 只有 {@code jdos.*} 自己載入；外掛介面與 JDK 類別照常交給上層。 */
    static final class ChildFirstLoader extends URLClassLoader {
        static {
            ClassLoader.registerAsParallelCapable();
        }

        ChildFirstLoader(URL[] urls, ClassLoader parent) {
            super(urls, parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith(ENGINE_PACKAGE)) {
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
}
