package com.example.plugin.gzdoom;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * 下載並安裝 GZDoom 引擎（#1727）到 {@code ~/.punchclock/classic-games/gzdoom/engine/}。
 *
 * <p>固定用已驗證的官方 Release {@value #VERSION}：Windows x64 用 {@code gzdoom-4-14-2-windows.zip}（解開就是 gzdoom.exe），
 * macOS 用 {@code gzdoom-4-14-2-macos.zip}（Universal 二進位，Intel／Apple 晶片都能跑，最低 macOS 10.15，
 * 所以 macOS 12 Intel 沒問題）。先解到 {@code engine.new}，成功才換掉舊版，下載或解壓失敗時舊引擎照常可用；
 * macOS 會補執行權限並移除隔離標記（失敗不擋安裝）。
 */
final class EngineInstaller {

    static final String ENGINE_DIR = "engine";
    static final String DOWNLOADS_DIR = ".downloads";
    static final String MARKER = ".engine.properties";
    static final String REPO = "ZDoom/gzdoom";
    static final String VERSION = "g4.14.2";
    static final String BASE_URL = "https://github.com/" + REPO + "/releases/download/" + VERSION + "/";
    static final ReleaseAsset WINDOWS_ASSET = new ReleaseAsset("gzdoom-4-14-2-windows.zip",
            BASE_URL + "gzdoom-4-14-2-windows.zip", 21879627L);
    static final ReleaseAsset MAC_ASSET = new ReleaseAsset("gzdoom-4-14-2-macos.zip",
            BASE_URL + "gzdoom-4-14-2-macos.zip", 36442242L);

    private final Path home;
    private final Platform platform;
    private final Net net;
    private final CommandRunner runner;
    private final List<String> notes = new ArrayList<>();

    EngineInstaller(Path home, Platform platform, Net net, CommandRunner runner) {
        this.home = home;
        this.platform = platform;
        this.net = net;
        this.runner = runner;
    }

    /** {@code ~/.punchclock/classic-games/gzdoom/}；外掛資料夾在標準位置時跟它同一個 .punchclock。 */
    static Path defaultHome(Path pluginDataDir) {
        if (pluginDataDir != null) {
            Path parent = pluginDataDir.toAbsolutePath().getParent();
            if (parent != null && parent.getFileName() != null
                    && "plugins-data".equals(parent.getFileName().toString()) && parent.getParent() != null) {
                return parent.getParent().resolve("classic-games").resolve("gzdoom");
            }
        }
        return Paths.get(System.getProperty("user.home"), ".punchclock", "classic-games", "gzdoom");
    }

    /** 這個平台要下載的檔案；不支援時回傳 null。 */
    static ReleaseAsset assetFor(Platform p) {
        switch (p) {
            case WINDOWS_X64:
                return WINDOWS_ASSET;
            case MAC_X64:
            case MAC_ARM64:
                return MAC_ASSET;
            default:
                return null;
        }
    }

    Path home() {
        return home;
    }

    Platform platform() {
        return platform;
    }

    Path engineDir() {
        return home.resolve(ENGINE_DIR);
    }

    Path downloadsDir() {
        return home.resolve(DOWNLOADS_DIR);
    }

    /** 已安裝的執行檔；沒有回傳 null。 */
    Path executable() {
        return findExecutable(engineDir(), platform);
    }

    /** 已安裝的版本；沒有回傳空字串。 */
    String installedVersion() {
        Path m = engineDir().resolve(MARKER);
        if (!Files.isRegularFile(m)) {
            return "";
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(m)) {
            p.load(in);
        } catch (IOException e) {
            return "";
        }
        return p.getProperty("version", "");
    }

    /** 安裝過程中的附註（例如 macOS 去隔離沒成功），給狀態列或日誌用。 */
    List<String> notes() {
        return new ArrayList<>(notes);
    }

    /**
     * 在 {@code dir}（含往下三層）找 GZDoom 執行檔：Windows 是 {@code gzdoom.exe}，macOS 是
     * {@code GZDoom.app/Contents/MacOS/gzdoom}。找不到回傳 null。
     */
    static Path findExecutable(Path dir, Platform platform) {
        if (dir == null || !Files.isDirectory(dir)) {
            return null;
        }
        try {
            return find(dir, platform, 3);
        } catch (IOException e) {
            return null;
        }
    }

    private static Path find(Path dir, Platform platform, int depth) throws IOException {
        List<Path> subdirs = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                String n = p.getFileName().toString();
                String lower = n.toLowerCase(Locale.ROOT);
                if (platform.isWindows()) {
                    if (lower.equals("gzdoom.exe") && Files.isRegularFile(p)) {
                        return p;
                    }
                } else if (platform.isMac()) {
                    if (lower.endsWith(".app") && Files.isDirectory(p)) {
                        Path exe = p.resolve("Contents").resolve("MacOS").resolve("gzdoom");
                        if (Files.isRegularFile(exe)) {
                            return exe;
                        }
                    }
                } else if (lower.equals("gzdoom") && Files.isRegularFile(p)) {
                    return p;
                }
                if (Files.isDirectory(p) && !lower.startsWith(".") && !lower.equals("__macosx")) {
                    subdirs.add(p);
                }
            }
        }
        if (depth <= 0) {
            return null;
        }
        subdirs.sort(null);
        for (Path s : subdirs) {
            Path r = find(s, platform, depth - 1);
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    /** 從官方 Release 下載並安裝，回傳執行檔。取消時清掉下載到一半的檔案並丟出 {@link Cancel.Cancelled}。 */
    Path install(Net.Progress progress, Cancel cancel) throws IOException {
        ReleaseAsset asset = assetFor(platform);
        if (asset == null) {
            throw new IOException("GZDoom 目前沒有 " + platform.label + " 版本（支援 Windows x64 與 macOS）");
        }
        Cancel c = cancel == null ? Cancel.none() : cancel;
        Path archive = downloadsDir().resolve(asset.name);
        try {
            net.download(asset.url, archive, progress, c);
            c.check();
            return installArchive(archive, VERSION, asset.name);
        } finally {
            Files.deleteIfExists(archive);
            Files.deleteIfExists(Net.partFile(archive));
            deleteIfEmpty(downloadsDir());
        }
    }

    static void deleteIfEmpty(Path dir) {
        try {
            if (Files.isDirectory(dir)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                    if (ds.iterator().hasNext()) {
                        return;
                    }
                }
                Files.deleteIfExists(dir);
            }
        } catch (IOException ignored) {
            // 留著空資料夾不影響
        }
    }

    /** 安裝一個已經在本機的引擎壓縮檔（下載完的，或使用者自己匯入的 zip）。 */
    Path installArchive(Path archive, String version, String sourceName) throws IOException {
        notes.clear();
        String n = archive.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!n.endsWith(".zip")) {
            throw new IOException("請選 GZDoom 官方的 .zip 檔（Windows 選 windows.zip、Mac 選 macos.zip）");
        }
        Files.createDirectories(home);
        Path staging = home.resolve(ENGINE_DIR + ".new");
        Archives.deleteTree(staging);
        Files.createDirectories(staging);
        try {
            extract(archive, staging);
            Path exe = findExecutable(staging, platform);
            if (exe == null) {
                throw new IOException("檔案裡找不到 GZDoom 的 " + platform.label + " 執行檔");
            }
            if (!platform.isWindows()) {
                Archives.makeExecutable(exe);
            }
            if (platform.isMac()) {
                removeQuarantine(staging);
            }
            writeMarker(staging, version, sourceName);
            Path engine = engineDir();
            Archives.deleteTree(engine);
            Archives.moveTree(staging, engine);
            Path installed = executable();
            if (installed == null) {
                throw new IOException("安裝後找不到執行檔");
            }
            return installed;
        } finally {
            Archives.deleteTree(staging);
        }
    }

    /** macOS 先用系統 {@code ditto -x -k}（跟 Finder 解壓一樣，保留 .app 結構），失敗才用外掛內建的解壓。 */
    void extract(Path archive, Path dest) throws IOException {
        if (platform.isMac()) {
            CommandRunner.Result r;
            try {
                r = runner.run(List.of("ditto", "-x", "-k", archive.toString(), dest.toString()), 300);
            } catch (IOException e) {
                r = new CommandRunner.Result(-1, e.getMessage());
            }
            if (r.ok() && findExecutable(dest, platform) != null) {
                return;
            }
            Archives.deleteTree(dest);
            Files.createDirectories(dest);
        }
        Archives.unzip(archive, dest);
    }

    /** {@code xattr -dr com.apple.quarantine}：失敗只記附註（檔案本來就沒有隔離標記時也會回傳非 0）。 */
    void removeQuarantine(Path dir) {
        try {
            CommandRunner.Result r = runner.run(List.of("xattr", "-dr", "com.apple.quarantine", dir.toString()), 60);
            if (!r.ok() && !r.output.toLowerCase(Locale.ROOT).contains("no such xattr")) {
                notes.add("未能解除 macOS 隔離標記：" + firstLine(r.output));
            }
        } catch (IOException e) {
            notes.add("未能解除 macOS 隔離標記：" + e.getMessage());
        }
    }

    private static void writeMarker(Path dir, String version, String source) throws IOException {
        Properties p = new Properties();
        p.setProperty("version", version == null ? "" : version);
        p.setProperty("source", source == null ? "" : source);
        p.setProperty("installedAt", String.valueOf(System.currentTimeMillis()));
        try (OutputStream out = Files.newOutputStream(dir.resolve(MARKER))) {
            p.store(out, "SysHelper gzdoom");
        }
    }

    static String firstLine(String s) {
        if (s == null) {
            return "";
        }
        String t = s.trim();
        int nl = t.indexOf('\n');
        return nl < 0 ? t : t.substring(0, nl).trim();
    }
}
