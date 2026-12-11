package com.example.plugin.classicgames;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * 下載並安裝引擎（#1701）：{@code ~/.punchclock/classic-games/<遊戲>/engine/}。先解到 {@code engine.new}，成功才換掉舊版，
 * 下載或解壓失敗時舊引擎照常可用。macOS 會補執行權限並移除 Gatekeeper 隔離標記（失敗不擋安裝）。
 */
final class EngineInstaller {

    static final String ENGINE_DIR = "engine";
    static final String MARKER = ".engine.properties";

    private final Path root;
    private final Platform platform;
    private final Net net;
    private final CommandRunner runner;
    private final List<String> notes = new ArrayList<>();

    EngineInstaller(Path root, Platform platform, Net net, CommandRunner runner) {
        this.root = root;
        this.platform = platform;
        this.net = net;
        this.runner = runner;
    }

    /** {@code ~/.punchclock/classic-games/}；外掛資料夾在標準位置時跟它同一個 .punchclock。 */
    static Path defaultRoot(Path pluginDataDir) {
        if (pluginDataDir != null) {
            Path parent = pluginDataDir.toAbsolutePath().getParent();
            if (parent != null && parent.getFileName() != null
                    && "plugins-data".equals(parent.getFileName().toString()) && parent.getParent() != null) {
                return parent.getParent().resolve("classic-games");
            }
        }
        return Paths.get(System.getProperty("user.home"), ".punchclock", "classic-games");
    }

    Path root() {
        return root;
    }

    Platform platform() {
        return platform;
    }

    Path gameHome(NativeGameDescriptor game) {
        return root.resolve(game.homeDirName());
    }

    Path engineDir(NativeGameDescriptor game) {
        return gameHome(game).resolve(ENGINE_DIR);
    }

    /** 已安裝的執行檔；沒有回傳 null。 */
    Path executable(NativeGameDescriptor game) {
        return game.findExecutable(engineDir(game), platform);
    }

    /** 已安裝的版本（tag）；沒有回傳空字串。 */
    String installedVersion(NativeGameDescriptor game) {
        Path m = engineDir(game).resolve(MARKER);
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

    /** 從官方 Release 下載並安裝，回傳執行檔。 */
    Path install(NativeGameDescriptor game, Net.Progress progress) throws IOException {
        GithubReleases.Pick pick = GithubReleases.resolve(game, platform, net);
        Path downloads = gameHome(game).resolve(".downloads");
        Files.createDirectories(downloads);
        Path archive = downloads.resolve(pick.asset.name);
        try {
            net.download(pick.asset.url, archive, progress);
            return installArchive(game, archive, pick.tag, pick.asset.name);
        } finally {
            Files.deleteIfExists(archive);
        }
    }

    /** 安裝一個已經在本機的引擎壓縮檔（下載完的，或使用者自己匯入的）。 */
    Path installArchive(NativeGameDescriptor game, Path archive, String version, String sourceName) throws IOException {
        notes.clear();
        Path home = gameHome(game);
        Files.createDirectories(home);
        Path staging = home.resolve(ENGINE_DIR + ".new");
        Archives.deleteTree(staging);
        Files.createDirectories(staging);
        try {
            extract(archive, staging);
            Path exe = game.findExecutable(staging, platform);
            if (exe == null) {
                throw new IOException("檔案裡找不到 " + game.engineName() + " 的 " + platform.label + " 執行檔");
            }
            if (!platform.isWindows()) {
                Archives.makeExecutable(exe);
                makeBundleExecutable(staging);
            }
            if (platform.isMac()) {
                removeQuarantine(staging);
            }
            writeMarker(staging, version, sourceName);
            Path engine = engineDir(game);
            carryOver(game, engine, staging);
            Archives.deleteTree(engine);
            Archives.moveTree(staging, engine);
            Path installed = game.findExecutable(engine, platform);
            if (installed == null) {
                throw new IOException("安裝後找不到執行檔");
            }
            return installed;
        } finally {
            Archives.deleteTree(staging);
        }
    }

    void extract(Path archive, Path dest) throws IOException {
        String n = archive.getFileName().toString().toLowerCase(Locale.ROOT);
        if (n.endsWith(".app.zip") && platform.isMac()) {
            unzipApp(archive, dest);
        } else if (n.endsWith(".zip")) {
            Archives.unzip(archive, dest);
        } else if (n.endsWith(".exe")) {
            if (!platform.isWindows()) {
                throw new IOException("Windows 安裝程式只能在 Windows 上安裝");
            }
            installInno(archive, dest);
        } else if (n.endsWith(".appimage")) {
            Path out = dest.resolve(archive.getFileName().toString());
            Files.copy(archive, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Archives.makeExecutable(out);
        } else if (n.endsWith(".7z")) {
            Archives.un7z(archive, dest);
        } else if (n.endsWith(".dmg")) {
            if (!platform.isMac()) {
                throw new IOException("DMG 只能在 macOS 上安裝");
            }
            installDmg(archive, dest);
        } else if (n.endsWith(".tar.xz") || n.endsWith(".txz") || n.endsWith(".tar.gz") || n.endsWith(".tgz")
                || n.endsWith(".tar")) {
            CommandRunner.Result r;
            try {
                r = runner.run(List.of("tar", "-xf", archive.toString(), "-C", dest.toString()), 300);
            } catch (IOException e) {
                r = new CommandRunner.Result(-1, e.getMessage());
            }
            if (!r.ok()) {
                // 系統 tar 不在或不支援 xz（#1700）：改用外掛內建的解壓，先清掉解到一半的檔案
                Archives.deleteTree(dest);
                Files.createDirectories(dest);
                try {
                    Archives.untar(archive, dest);
                } catch (IOException e) {
                    throw new IOException("解壓失敗：" + firstLine(r.output) + "；" + e.getMessage(), e);
                }
            }
        } else {
            throw new IOException("不支援的檔案格式：" + archive.getFileName());
        }
    }

    /**
     * 解開 macOS 的 {@code *.app.zip}（#1713，OpenLF2）：保留最上層的 .app 與裡面 dylib 的符號連結。
     * 先用系統的 {@code ditto -x -k}（跟 Finder 解壓一樣），失敗才用外掛內建的解壓。
     */
    void unzipApp(Path archive, Path dest) throws IOException {
        CommandRunner.Result r;
        try {
            r = runner.run(List.of("ditto", "-x", "-k", archive.toString(), dest.toString()), 300);
        } catch (IOException e) {
            r = new CommandRunner.Result(-1, e.getMessage());
        }
        if (r.ok() && Archives.findAppBundle(dest) != null) {
            return;
        }
        Archives.deleteTree(dest);
        Files.createDirectories(dest);
        Archives.unzipKeepLinks(archive, dest);
    }

    /**
     * Windows 版 OpenLF2 只提供 Inno Setup 安裝程式（#1713）：用靜默模式裝進 {@code dest}，只裝給目前使用者
     * （不需要系統管理員），不建桌面捷徑、不改 .lfr 檔案關聯、不另外下載遊戲資料，也不在裝完後自動開遊戲。
     */
    void installInno(Path exe, Path dest) throws IOException {
        Files.createDirectories(dest);
        CommandRunner.Result r = runner.run(innoCommand(exe, dest), 600);
        if (!r.ok()) {
            String why = firstLine(r.output);
            throw new IOException("安裝程式執行失敗（結束碼 " + r.exitCode + "）" + (why.isEmpty() ? "" : "：" + why));
        }
    }

    static List<String> innoCommand(Path exe, Path dest) {
        return List.of(exe.toString(), "/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/SP-", "/CURRENTUSER",
                "/NOICONS", "/MERGETASKS=!desktopicon,!associate,!downloadlf2", "/DIR=" + dest.toAbsolutePath());
    }

    /** 把舊引擎裡要保留的東西（例如存檔）搬進新引擎，新檔案裡同名的預設內容會被取代（#1700）。 */
    static void carryOver(NativeGameDescriptor game, Path oldEngine, Path staging) throws IOException {
        if (!Files.isDirectory(oldEngine)) {
            return;
        }
        for (String rel : game.preservedPaths(oldEngine)) {
            Path from = Archives.safeResolve(oldEngine, rel);
            if (!Files.exists(from, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            Path to = Archives.safeResolve(staging, rel);
            Archives.deleteTree(to);
            Files.createDirectories(to.getParent());
            Archives.moveTree(from, to);
        }
    }

    /** 掛載 DMG（不開 Finder 視窗、唯讀）→ 用 ditto 複製裡面的 .app → 卸載。 */
    void installDmg(Path dmg, Path dest) throws IOException {
        Path mount = Files.createTempDirectory("classicgames-dmg");
        boolean attached = false;
        try {
            CommandRunner.Result r = runner.run(List.of("hdiutil", "attach", "-nobrowse", "-readonly", "-noautoopen",
                    "-mountpoint", mount.toString(), dmg.toString()), 180);
            if (!r.ok()) {
                throw new IOException("無法開啟 DMG：" + firstLine(r.output));
            }
            attached = true;
            List<Path> apps = new ArrayList<>();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(mount)) {
                for (Path p : ds) {
                    if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)
                            && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".app")) {
                        apps.add(p);
                    }
                }
            }
            if (apps.isEmpty()) {
                throw new IOException("DMG 裡找不到應用程式");
            }
            for (Path app : apps) {
                CommandRunner.Result c = runner.run(List.of("ditto", app.toString(),
                        dest.resolve(app.getFileName().toString()).toString()), 300);
                if (!c.ok()) {
                    throw new IOException("複製應用程式失敗：" + firstLine(c.output));
                }
            }
        } finally {
            if (attached) {
                CommandRunner.Result d = runner.run(List.of("hdiutil", "detach", mount.toString(), "-quiet"), 60);
                if (!d.ok()) {
                    runner.run(List.of("hdiutil", "detach", mount.toString(), "-force", "-quiet"), 60);
                }
            }
            try {
                Files.deleteIfExists(mount);
            } catch (IOException ignored) {
                // 卸載失敗時資料夾還被佔用；暫存資料夾系統會清
            }
        }
    }

    /** .app 的 Contents/MacOS 底下全部加上執行權限（ZIP 解開或 ditto 失去權限時補回）。 */
    private static void makeBundleExecutable(Path dir) throws IOException {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                Path macos = p.resolve("Contents").resolve("MacOS");
                if (Files.isDirectory(macos)) {
                    try (DirectoryStream<Path> bins = Files.newDirectoryStream(macos)) {
                        for (Path b : bins) {
                            Archives.makeExecutable(b);
                        }
                    }
                }
            }
        }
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
            p.store(out, "SysHelper classicgames");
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
