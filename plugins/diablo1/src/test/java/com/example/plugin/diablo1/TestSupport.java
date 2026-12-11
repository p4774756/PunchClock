package com.example.plugin.diablo1;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 測試共用：同步背景、假網路、假指令、假行程、假雲端。 */
final class TestSupport {

    private TestSupport() {
    }

    static final Diablo1Panel.Background SYNC = new Diablo1Panel.Background() {
        @Override
        public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
            T v;
            try {
                v = work.call();
            } catch (Throwable t) {
                if (onError != null) {
                    onError.accept(t);
                }
                return;
            }
            if (onDone != null) {
                onDone.accept(v);
            }
        }
    };

    static String fixture(String name) throws IOException {
        try (InputStream in = TestSupport.class.getResourceAsStream("/fixtures/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** 網址 → 內容；文字與檔案分開。沒登記的網址丟 IOException（模擬被擋或限流）。 */
    static final class FakeNet implements Net {
        final Map<String, String> texts = new HashMap<>();
        final Map<String, byte[]> files = new HashMap<>();
        final List<String> requested = new ArrayList<>();
        /** 下載中要做的事（例如模擬使用者按下「取消下載」）。 */
        final Map<String, Hook> hooks = new HashMap<>();

        interface Hook {
            void during(Path target, DownloadCancel cancel) throws IOException;
        }

        @Override
        public String text(String url) throws IOException {
            requested.add(url);
            String t = texts.get(url);
            if (t == null) {
                throw new IOException("HTTP 403");
            }
            return t;
        }

        @Override
        public void download(String url, Path target, Progress progress, DownloadCancel cancel) throws IOException {
            requested.add(url);
            cancel.check();
            Hook h = hooks.get(url);
            if (h != null) {
                h.during(target, cancel);
            }
            byte[] b = files.get(url);
            if (b == null) {
                throw new IOException("HTTP 404");
            }
            Files.createDirectories(target.toAbsolutePath().getParent());
            Files.write(target, b);
            progress.update(b.length, b.length);
        }
    }

    /** 記下指令；可指定每個指令要做的事（例如假裝 hdiutil 掛載出一個 .app）。 */
    static final class FakeRunner implements CommandRunner {
        interface Handler {
            Result handle(List<String> cmd) throws IOException;
        }

        final List<List<String>> commands = new ArrayList<>();
        final Map<String, Handler> handlers = new HashMap<>();

        @Override
        public Result run(List<String> command, long timeoutSeconds) throws IOException {
            commands.add(command);
            Handler h = handlers.get(command.get(0));
            return h == null ? new Result(0, "") : h.handle(command);
        }

        boolean ran(String program) {
            for (List<String> c : commands) {
                if (c.get(0).equals(program)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** 不真的執行的行程：{@link #exit} 之前都算執行中。 */
    static final class FakeProcess extends Process {
        private final CountDownLatch done = new CountDownLatch(1);
        private volatile int code;
        volatile boolean destroyed;

        void exit(int c) {
            code = c;
            done.countDown();
        }

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public InputStream getErrorStream() {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public int waitFor() throws InterruptedException {
            done.await();
            return code;
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
            return done.await(timeout, unit);
        }

        @Override
        public int exitValue() {
            if (done.getCount() > 0) {
                throw new IllegalThreadStateException();
            }
            return code;
        }

        @Override
        public void destroy() {
            destroyed = true;
            exit(143);
        }

        @Override
        public boolean isAlive() {
            return done.getCount() > 0;
        }
    }

    static final class FakeLauncher implements GameProcess.Launcher {
        final List<List<String>> started = new ArrayList<>();
        final List<Map<String, String>> envs = new ArrayList<>();
        FakeProcess last;

        @Override
        public Process start(List<String> command, Path workDir, Path logFile) {
            started.add(command);
            last = new FakeProcess();
            return last;
        }

        @Override
        public Process start(List<String> command, Path workDir, Path logFile, Map<String, String> env) {
            envs.add(env);
            return start(command, workDir, logFile);
        }
    }

    /** 記憶體裡的雲端存檔（槽位 → profile/slot）。 */
    static final class FakeRemote implements SaveRemote {
        final Map<String, byte[]> store = new HashMap<>();
        final String profile;
        final FakeRemote root;
        int uploads;
        /** 雲端槽位的更新時間（鍵同 store；沒設定時為 1）。 */
        final Map<String, Long> times = new HashMap<>();
        /** 設成 true 就模擬離線：info／download 丟 IOException。 */
        boolean offline;
        int downloads;

        FakeRemote() {
            this(null, null);
        }

        private FakeRemote(FakeRemote root, String profile) {
            this.root = root == null ? this : root;
            this.profile = profile == null ? DEFAULT_PROFILE : profile;
        }

        private String k(String slot) {
            return profile + "/" + slot;
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public Meta info(String slot) throws IOException {
            if (root.offline) {
                throw new IOException("連不上伺服器");
            }
            byte[] b = root.store.get(k(slot));
            return b == null ? null : new Meta(b.length, root.times.getOrDefault(k(slot), 1L), SaveBundle.sha256(b));
        }

        @Override
        public byte[] download(String slot) throws IOException {
            if (root.offline) {
                throw new IOException("連不上伺服器");
            }
            root.downloads++;
            return root.store.get(k(slot));
        }

        @Override
        public Meta upload(String slot, byte[] zip) {
            root.store.put(k(slot), zip);
            root.uploads++;
            long t = root.times.getOrDefault("upload", 1L);
            root.times.put(k(slot), t);
            return new Meta(zip.length, t, SaveBundle.sha256(zip));
        }

        @Override
        public SaveRemote forProfile(String name) {
            return new FakeRemote(root, name);
        }
    }

    static byte[] zip(String[] names, byte[][] contents) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            for (int i = 0; i < names.length; i++) {
                zos.putNextEntry(new ZipEntry(names[i]));
                if (contents[i] != null) {
                    zos.write(contents[i]);
                }
                zos.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    /** 假的 MPQ：開頭是 MPQ\x1A，大小 {@code size}。 */
    static Path mpq(Path file, int size) throws IOException {
        byte[] b = new byte[size];
        b[0] = 'M';
        b[1] = 'P';
        b[2] = 'Q';
        b[3] = 0x1A;
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.write(file, b);
        return file;
    }

    /** 假的 DevilutionX Windows 發行包（跟官方一樣包在 devilutionx/ 資料夾裡）。 */
    static byte[] devilutionxWindowsZip() throws IOException {
        return zip(new String[] {"devilutionx/devilutionx.exe", "devilutionx/devilutionx.mpq", "devilutionx/SDL2.dll",
                "devilutionx/LICENSE/", "devilutionx/README.txt"},
                new byte[][] {"MZexe".getBytes(), "mpq".getBytes(), "dll".getBytes(), null, "readme".getBytes()});
    }
}
