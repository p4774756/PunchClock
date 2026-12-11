package com.example.plugin.gzdoom;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class TestSupport {

    private TestSupport() {
    }

    static final GzdoomPanel.Background SYNC = new GzdoomPanel.Background() {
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

    /** 一個假的 WAD：檔頭（IWAD／PWAD）＋0 個 lump。 */
    static byte[] wad(String magic) {
        byte[] b = new byte[64];
        byte[] m = magic.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(m, 0, b, 0, 4);
        return b;
    }

    static Path writeWad(Path file, String magic) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.write(file, wad(magic));
        return file;
    }

    /** 名稱 → 內容 組成 zip（名稱以 / 結尾是資料夾）。 */
    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                if (e.getValue() != null) {
                    z.write(e.getValue());
                }
                z.closeEntry();
            }
        }
        return bo.toByteArray();
    }

    /** 官方 macOS zip 的樣子：GZDoom.app/Contents/MacOS/gzdoom，外加 macOS 的 ._ 資源檔。 */
    static byte[] macEngineZip() throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<>();
        m.put("GZDoom.app/", null);
        m.put("GZDoom.app/Contents/", null);
        m.put("GZDoom.app/Contents/Info.plist", "<plist/>".getBytes(StandardCharsets.UTF_8));
        m.put("GZDoom.app/Contents/MacOS/", null);
        m.put("GZDoom.app/Contents/MacOS/gzdoom", "MACHO".getBytes(StandardCharsets.UTF_8));
        m.put("GZDoom.app/Contents/MacOS/gzdoom.pk3", new byte[] {1, 2, 3});
        m.put("GZDoom.app/Contents/MacOS/._gzdoom.pk3", new byte[] {9});
        return zip(m);
    }

    /** 官方 Windows zip 的樣子：最上層就是 gzdoom.exe。 */
    static byte[] windowsEngineZip() throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<>();
        m.put("gzdoom.exe", "MZ".getBytes(StandardCharsets.UTF_8));
        m.put("gzdoom.pk3", new byte[] {1, 2, 3});
        m.put("fm_banks/", null);
        m.put("fm_banks/GENMIDI.GS.wopl", new byte[] {4});
        return zip(m);
    }

    /** 官方 Freedoom zip 的樣子。 */
    static byte[] freedoomZip() throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<>();
        m.put("freedoom-0.13.0/", null);
        m.put("freedoom-0.13.0/COPYING.txt", "BSD".getBytes(StandardCharsets.UTF_8));
        m.put("freedoom-0.13.0/freedoom1.wad", wad("IWAD"));
        m.put("freedoom-0.13.0/freedoom2.wad", wad("IWAD"));
        return zip(m);
    }

    /** 網址 → 內容。沒登記的網址丟 IOException。可設定在某個網址卡住，直到串流被關閉（模擬慢速下載）。 */
    static final class FakeNet implements Net {
        final Map<String, byte[]> files = new HashMap<>();
        final List<String> opened = new ArrayList<>();
        /** 這個網址送出前半段後就卡住，直到串流被關閉。 */
        String stallUrl;
        final CountDownLatch stalled = new CountDownLatch(1);
        volatile boolean stallClosed;

        @Override
        public synchronized Stream open(String url) throws IOException {
            opened.add(url);
            byte[] b = files.get(url);
            if (b == null) {
                throw new IOException("HTTP 404");
            }
            if (url.equals(stallUrl)) {
                return new Stream(new StallingStream(b, this), b.length);
            }
            return new Stream(new ByteArrayInputStream(b), b.length);
        }
    }

    /** 先送出一半，之後一直卡在 read，直到 close。 */
    static final class StallingStream extends InputStream {
        private final byte[] data;
        private final FakeNet owner;
        private int pos;
        private final CountDownLatch closed = new CountDownLatch(1);

        StallingStream(byte[] data, FakeNet owner) {
            this.data = data;
            this.owner = owner;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int half = data.length / 2;
            if (pos < half) {
                int n = Math.min(len, half - pos);
                System.arraycopy(data, pos, b, off, n);
                pos += n;
                return n;
            }
            owner.stalled.countDown();
            try {
                if (!closed.await(10, TimeUnit.SECONDS)) {
                    throw new IOException("測試逾時：串流一直沒被關閉");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new IOException("Stream closed");
        }

        @Override
        public void close() {
            owner.stallClosed = true;
            closed.countDown();
        }
    }

    static final class FakeRunner implements CommandRunner {
        final List<List<String>> commands = new ArrayList<>();
        int exitCode = 1;

        @Override
        public Result run(List<String> command, long timeoutSeconds) {
            commands.add(command);
            return new Result(exitCode, exitCode == 0 ? "" : "not available");
        }
    }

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
        final List<Path> workDirs = new ArrayList<>();
        FakeProcess last;

        @Override
        public Process start(List<String> command, Path workDir, Path logFile) {
            started.add(command);
            workDirs.add(workDir);
            last = new FakeProcess();
            return last;
        }
    }

    /** 記憶體裡的雲端存檔（profile/slot → zip）。 */
    static final class FakeRemote implements SaveRemote {
        final Map<String, byte[]> store = new HashMap<>();
        final Map<String, Long> times = new HashMap<>();
        final String profile;
        final FakeRemote root;
        int uploads;
        int downloads;
        boolean offline;

        FakeRemote() {
            this(null, null);
        }

        private FakeRemote(FakeRemote root, String profile) {
            this.root = root == null ? this : root;
            this.profile = profile == null ? DEFAULT_PROFILE : profile;
        }

        String k(String slot) {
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
}
