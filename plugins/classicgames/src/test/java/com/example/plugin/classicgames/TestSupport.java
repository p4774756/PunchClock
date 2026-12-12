package com.example.plugin.classicgames;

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

    static final ClassicGamesPanel.Background SYNC = new ClassicGamesPanel.Background() {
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
    static class FakeNet implements Net {
        final Map<String, String> texts = new HashMap<>();
        final Map<String, byte[]> files = new HashMap<>();
        final List<String> requested = new ArrayList<>();

        @Override
        public String text(String url) throws IOException {
            requested.add(url);
            String t = texts.get(url);
            if (t == null) {
                throw new IOException("HTTP 403");
            }
            return t;
        }

        /** 下載寫到一半時呼叫（模擬使用者在下載中途按「取消下載」，#1724）。 */
        Runnable duringDownload;
        /** 下載中途時暫存檔在不在（確認取消後有刪掉）。 */
        final List<Path> partials = new ArrayList<>();

        @Override
        public void download(String url, Path target, Progress progress, CancelToken cancel) throws IOException {
            requested.add(url);
            cancel.throwIfCancelled();
            byte[] b = files.get(url);
            if (b == null) {
                throw new IOException("HTTP 404");
            }
            Files.createDirectories(target.toAbsolutePath().getParent());
            Path part = target.resolveSibling(target.getFileName() + ".part");
            try {
                Files.write(part, java.util.Arrays.copyOf(b, b.length / 2));
                partials.add(part);
                progress.update(b.length / 2, b.length);
                if (duringDownload != null) {
                    duringDownload.run();
                }
                cancel.throwIfCancelled();
                Files.write(part, b);
                Files.move(part, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                progress.update(b.length, b.length);
            } finally {
                Files.deleteIfExists(part);
            }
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

    /** 假的遊戲資料檔（{@link TestGame} 用）。 */
    static Path dataFile(Path file, int size) throws IOException {
        byte[] b = new byte[size];
        b[0] = 'D';
        b[1] = 'A';
        b[2] = 'T';
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.write(file, b);
        return file;
    }

    /** 假的 {@link TestGame} Windows 發行包（包在 testgame/ 資料夾裡，安裝時要拿掉這層）。 */
    static byte[] testGameWindowsZip() throws IOException {
        return zip(new String[] {"testgame/testgame.exe", "testgame/engine.dat", "testgame/SDL2.dll",
                "testgame/LICENSE/", "testgame/README.txt"},
                new byte[][] {"MZexe".getBytes(), "dat".getBytes(), "dll".getBytes(), null, "readme".getBytes()});
    }

    /** {@link TestGame} 的 GitHub「最新 Release」回應。 */
    static String testGameRelease() {
        return "{\"tag_name\":\"1.0.0\",\"assets\":["
                + "{\"name\":\"testgame-windows-x64.zip\",\"size\":10,\"browser_download_url\":\""
                + TestGame.BASE + "testgame-windows-x64.zip\"},"
                + "{\"name\":\"testgame-mac.tar.xz\",\"size\":10,\"browser_download_url\":\""
                + TestGame.BASE + "testgame-mac.tar.xz\"}]}";
    }

    /**
     * 測試用的單一檔案遊戲：面板共用流程（引擎下載／取消、啟動、雲端存檔槽）不綁《重裝武力》的版本與資料夾規則，
     * 測起來比較單純。資料是一個 {@code GAME.DAT}，存檔是 {@code saves/*.sv}。
     */
    static final class TestGame implements NativeGameDescriptor {
        static final String ID = "testgame";
        static final String REPO = "example/testgame";
        static final String BASE = "https://github.com/" + REPO + "/releases/download/1.0.0/";
        static final String SLOT = "native-testgame";

        @Override
        public String id() {
            return ID;
        }

        @Override
        public String title() {
            return "測試遊戲";
        }

        @Override
        public String engineName() {
            return "TestEngine";
        }

        @Override
        public String summary() {
            return "測試用引擎";
        }

        @Override
        public String homeDirName() {
            return "testgame";
        }

        @Override
        public String releaseRepo() {
            return REPO;
        }

        @Override
        public List<String> assetPatterns(Platform platform) {
            switch (platform) {
                case MAC_X64:
                    return List.of("testgame-mac\\.tar\\.xz");
                case WINDOWS_X64:
                    return List.of("testgame-windows-x64\\.zip");
                default:
                    return List.of();
            }
        }

        @Override
        public String fallbackAssetName(Platform platform) {
            return platform == Platform.WINDOWS_X64 ? "testgame-windows-x64.zip"
                    : platform == Platform.MAC_X64 ? "testgame-mac.tar.xz" : null;
        }

        @Override
        public Path findExecutable(Path engineDir, Platform platform) {
            Path exe = engineDir.resolve(platform.isWindows() ? "testgame.exe" : "testgame.app/Contents/MacOS/testgame");
            return Files.isRegularFile(exe) ? exe : null;
        }

        @Override
        public DataKind dataKind() {
            return DataKind.FILE;
        }

        @Override
        public String dataButtonText() {
            return "選擇 GAME.DAT…";
        }

        @Override
        public String dataEmptyText() {
            return "尚未選擇遊戲資料";
        }

        @Override
        public DataCheck checkData(Path data) {
            if (data == null) {
                return DataCheck.fail("請先選擇遊戲資料");
            }
            if (!Files.isRegularFile(data) || !data.getFileName().toString().equalsIgnoreCase("GAME.DAT")) {
                return DataCheck.fail("請選擇 GAME.DAT");
            }
            return DataCheck.ok("full", "完整版資料");
        }

        @Override
        public List<String> command(LaunchContext ctx) {
            return List.of(ctx.executable.toString(), "--data", ctx.data.toString());
        }

        @Override
        public Path saveDir(Path gameHome) {
            return gameHome.resolve("saves");
        }

        @Override
        public boolean isSaveFile(String relativePath) {
            return relativePath != null && !relativePath.contains("/") && relativePath.endsWith(".sv");
        }

        @Override
        public String cloudSlot() {
            return SLOT;
        }
    }

    /** 假的 .gro（其實是 ZIP，開頭 PK）。 */
    static Path gro(Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.write(file, zip(new String[] {"Levels/x.wld"}, new byte[][] {"w".getBytes()}));
        return file;
    }

    /** 假的原版資料夾：{@code tfe}／{@code tse} 的必要與選用 .gro。 */
    /** 遞迴刪掉資料夾（測試用）。 */
    static void deleteTree(Path dir) throws IOException {
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) walk.sorted(java.util.Comparator.reverseOrder())::iterator) {
                Files.delete(p);
            }
        }
    }

    static Path samData(Path dir, String variant) throws IOException {
        List<String> names = new ArrayList<>(SeriousSamGame.TSE.equals(variant) ? SeriousSamGame.TSE_REQUIRED
                : SeriousSamGame.TFE_REQUIRED);
        names.addAll(SeriousSamGame.TSE.equals(variant) ? SeriousSamGame.TSE_OPTIONAL : SeriousSamGame.TFE_OPTIONAL);
        for (String n : names) {
            gro(dir.resolve(n));
        }
        // 引擎進關卡時讀的散裝關卡檔（GOG 安裝檔解壓出來的 Levels/）
        Path levels = dir.resolve("Levels");
        Files.createDirectories(levels);
        Files.write(levels.resolve(SeriousSamGame.TSE.equals(variant) ? "01_BelialGate.wld" : "01_Hatshepsut.wld"),
                new byte[] {'W', 'L', 'D'});
        return dir;
    }

    /** 跟官方 7z 一樣的結構：{@code x64/SamTFE}、{@code x64/SamTSE}（Bin 執行檔、SE1_10b.gro、預設 SaveGame）。 */
    static Path samEngine7z(Path file, String exe) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (org.apache.commons.compress.archivers.sevenz.SevenZOutputFile out =
                     new org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(file.toFile())) {
            for (String root : new String[] {"x64/SamTFE/", "x64/SamTSE/"}) {
                put7z(out, root + "Bin/" + exe, "exe");
                put7z(out, root + "Bin/" + (exe.endsWith(".exe") ? "Engine.dll" : "libEngine.dylib"), "lib");
                put7z(out, root + "SE1_10b.gro", "PK\003\004");
                put7z(out, root + "Players/Player0.plr", "default");
                put7z(out, root + "Controls/Controls0.ctl", "default");
                org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry d =
                        new org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry();
                d.setName(root + "SaveGame/Player0");
                d.setDirectory(true);
                out.putArchiveEntry(d);
                out.closeArchiveEntry();
            }
        }
        return file;
    }

    private static void put7z(org.apache.commons.compress.archivers.sevenz.SevenZOutputFile out, String name,
                              String content) throws IOException {
        org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry e =
                new org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry();
        e.setName(name);
        out.putArchiveEntry(e);
        out.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        out.closeArchiveEntry();
    }

    /** 直接在資料夾裡做出已安裝的引擎（{@code x64/SamTFE}、{@code x64/SamTSE}）。 */
    static Path samEngineDir(Path engineDir, String exe) throws IOException {
        for (String root : new String[] {"SamTFE", "SamTSE"}) {
            Path r = engineDir.resolve("x64").resolve(root);
            Files.createDirectories(r.resolve("Bin"));
            Files.write(r.resolve("Bin").resolve(exe), "exe".getBytes());
            Files.write(r.resolve("Bin").resolve(exe.endsWith(".exe") ? "Engine.dll" : "libEngine.dylib"),
                    "lib".getBytes());
            Files.createDirectories(r.resolve("SaveGame").resolve("Player0"));
        }
        return engineDir;
    }
}
