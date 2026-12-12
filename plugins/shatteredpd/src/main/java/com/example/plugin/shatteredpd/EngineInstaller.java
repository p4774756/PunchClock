package com.example.plugin.shatteredpd;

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
 * 下載並安裝遊戲本體（#1701，#1781 改成單一 JAR）：{@code ~/.punchclock/classic-games/shatteredpd/engine/}。先放到
 * {@code engine.new}，成功才換掉舊版，下載、校驗或安裝失敗時舊版照常可用。macOS 會移除 Gatekeeper 隔離標記（失敗不擋安裝）。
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
        return install(game, progress, CancelToken.NONE);
    }

    /**
     * 同上，可取消（#1724）：查版本、下載、解壓前都檢查；取消時丟 {@link CancelToken.Cancelled}，
     * {@code .downloads/} 裡下載到一半的壓縮檔與暫存檔都會刪掉，舊引擎不受影響。
     */
    Path install(NativeGameDescriptor game, Net.Progress progress, CancelToken cancel) throws IOException {
        cancel.throwIfCancelled();
        GithubReleases.Pick pick = GithubReleases.resolve(game, platform, net, cancel);
        cancel.throwIfCancelled();
        Path downloads = gameHome(game).resolve(".downloads");
        Files.createDirectories(downloads);
        Path archive = downloads.resolve(pick.asset.name);
        try {
            net.download(pick.asset.url, archive, progress, cancel);
            cancel.throwIfCancelled();
            verify(pick.asset, archive);
            return installArchive(game, archive, pick.tag, pick.asset.name);
        } finally {
            Files.deleteIfExists(archive);
            Files.deleteIfExists(archive.resolveSibling(archive.getFileName() + ".part"));
            deleteIfEmpty(downloads);
        }
    }

    /** 查官方最新版（#1781「檢查更新」）：不下載，只回傳版本與檔案。 */
    GithubReleases.Pick latest(NativeGameDescriptor game, CancelToken cancel) throws IOException {
        return GithubReleases.resolve(game, platform, net, cancel);
    }

    /** 暫存資料夾空了就刪掉（裡面還有別的東西就留著）。 */
    private static void deleteIfEmpty(Path dir) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            if (ds.iterator().hasNext()) {
                return;
            }
        } catch (IOException e) {
            return;
        }
        try {
            Files.deleteIfExists(dir);
        } catch (IOException ignored) {
            // 刪不掉就留著，下次下載會重用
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
            extract(game, archive, staging);
            Path exe = game.findExecutable(staging, platform);
            if (exe == null) {
                throw new IOException("檔案裡找不到 " + game.engineName() + " 的 " + platform.label + " 執行檔");
            }
            if (!platform.isWindows()) {
                Archives.makeExecutable(exe);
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

    /** 解到 {@code dest}：遊戲認得的單一檔（例如 JAR）直接放進去，其他用 zip 解開。 */
    void extract(NativeGameDescriptor game, Path archive, Path dest) throws IOException {
        if (game.installRaw(archive, dest)) {
            return;
        }
        String n = archive.getFileName().toString().toLowerCase(Locale.ROOT);
        if (n.endsWith(".zip")) {
            Archives.unzip(archive, dest);
        } else {
            throw new IOException("不支援的檔案格式：" + archive.getFileName());
        }
    }

    /**
     * 下載完比對大小與官方校驗碼（#1781，GitHub Release 的 {@code digest}）：不符就丟例外、不安裝，舊版照常可用。
     * 沒有校驗碼時只比大小。
     */
    static void verify(ReleaseAsset asset, Path file) throws IOException {
        if (asset.size > 0 && Files.size(file) != asset.size) {
            throw new IOException("下載的檔案大小不符（" + Files.size(file) + "／" + asset.size + " bytes），請再試一次");
        }
        String want = asset.sha256();
        if (want != null && !want.equals(SaveBundle.sha256(file))) {
            throw new IOException("下載的檔案校驗碼不符，可能下載不完整，請再試一次");
        }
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
            p.store(out, "SysHelper shatteredpd");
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
