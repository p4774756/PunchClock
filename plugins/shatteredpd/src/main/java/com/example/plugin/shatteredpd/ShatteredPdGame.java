package com.example.plugin.shatteredpd;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Shattered Pixel Dungeon 官方桌面版（#1781）：官方 GitHub Release 的 {@code ShatteredPD-v*-Java.jar} 是 macOS（Intel／
 * Apple 晶片）、Windows、Linux 共用的單一 JAR，不需要使用者自備資料，用執行 SysHelper 的同一個 Java 啟動。
 *
 * <p>存檔位置（依官方 v4.0.3 原始碼 {@code desktop/DesktopLauncher.java} 確認）：設定檔 {@code settings.xml}
 * （{@code GameSettings.DEFAULT_PREFS_FILE}，Java Properties XML 格式）與存檔（{@code game1/game.dat}、
 * {@code rankings.dat}、{@code badges.dat}、{@code journal.dat} …）都放在
 * <ul>
 *   <li>macOS：{@code <user.home>/Library/Application Support/Shattered Pixel Dungeon/}</li>
 *   <li>Windows：{@code <user.home>/AppData/Roaming/.shatteredpixel/Shattered Pixel Dungeon/}</li>
 *   <li>Linux：{@code $XDG_DATA_HOME/.shatteredpixel/shattered-pixel-dungeon/}</li>
 * </ul>
 * macOS／Windows 是 libGDX 的 External 路徑（{@code System.getProperty("user.home")} 底下）。外掛啟動時帶
 * {@code -Duser.home=<遊戲資料夾>/home}（Linux 另設 {@code XDG_DATA_HOME}），存檔就統一收在外掛的遊戲資料夾，
 * 不會跟電腦上另外安裝的版本互相覆蓋，重新下載遊戲也不會動到。
 */
final class ShatteredPdGame implements NativeGameDescriptor {

    static final String REPO = "00-Evan/shattered-pixel-dungeon";
    /** 已確認的版本；GitHub API 讀不到時用這版的固定網址與官方校驗碼。 */
    static final String KNOWN_TAG = "v4.0.3";
    static final String KNOWN_SHA256 = "0976b88673e442e8ec054e00f21d77fff048db271d09a59bb247337695e883be";
    /** 安裝後統一改名成這個檔名（版本記在 .engine.properties）。 */
    static final String JAR_NAME = "ShatteredPD.jar";
    static final String ASSET_PATTERN = "ShatteredPD-v[0-9][0-9A-Za-z.\\-]*-Java\\.jar";
    /** 遊戲啟動時的 user.home（存檔與設定都在這底下）。 */
    static final String HOME_DIR = "home";
    static final String TITLE = "Shattered Pixel Dungeon";
    static final String VENDOR = "shatteredpixel";
    static final String SETTINGS_FILE = "settings.xml";
    /** 遊戲設定鍵（官方 SPDSettings）。 */
    static final String KEY_MUSIC = "music";
    static final String KEY_SOUND_FX = "soundfx";
    static final String KEY_FULLSCREEN = "fullscreen";
    static final String KEY_LANG = "language";
    /** 官方 Languages.CHI_TRAD 的代碼。 */
    static final String LANG_ZH_HANT = "zh-hant";
    static final String CLOUD_SLOT = "native-shatteredpd";

    private final Platform platform;
    /** 執行 SysHelper 的 Java（{@code java.home}），測試可換。 */
    private final Path javaHome;

    ShatteredPdGame() {
        this(Platform.current(), Paths.get(System.getProperty("java.home", "")));
    }

    ShatteredPdGame(Platform platform, Path javaHome) {
        this.platform = platform;
        this.javaHome = javaHome;
    }

    @Override
    public String id() {
        return "shatteredpd";
    }

    @Override
    public String title() {
        return "破碎的像素地牢";
    }

    @Override
    public String engineName() {
        return TITLE;
    }

    @Override
    public String summary() {
        return "開源像素風回合制地城探險，走一步怪物才動一步，隨時可停";
    }

    @Override
    public String homeDirName() {
        return "shatteredpd";
    }

    @Override
    public String releaseRepo() {
        return REPO;
    }

    @Override
    public List<String> assetPatterns(Platform p) {
        switch (p) {
            case MAC_X64:
            case MAC_ARM64:
            case WINDOWS_X64:
            case WINDOWS_X86:
            case LINUX_X64:
                return List.of(ASSET_PATTERN);
            default:
                return Collections.emptyList();
        }
    }

    @Override
    public String fallbackAssetName(Platform p) {
        if (assetPatterns(p).isEmpty()) {
            return null;
        }
        return "https://github.com/" + REPO + "/releases/download/" + KNOWN_TAG + "/ShatteredPD-" + KNOWN_TAG
                + "-Java.jar";
    }

    @Override
    public String fallbackDigest(Platform p) {
        return fallbackAssetName(p) == null ? null : "sha256:" + KNOWN_SHA256;
    }

    @Override
    public Path findExecutable(Path engineDir, Platform p) {
        if (engineDir == null) {
            return null;
        }
        Path jar = engineDir.resolve(JAR_NAME);
        return Files.isRegularFile(jar) ? jar : null;
    }

    /** 安裝：下載來的就是 JAR，確認是官方遊戲檔後原樣複製成 {@link #JAR_NAME}。 */
    @Override
    public boolean installRaw(Path file, Path staging) throws IOException {
        String n = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!n.endsWith(".jar")) {
            return false;
        }
        verifyJar(file);
        Files.copy(file, staging.resolve(JAR_NAME), StandardCopyOption.REPLACE_EXISTING);
        return true;
    }

    /** 確認是 Shattered Pixel Dungeon 的桌面版 JAR（看 Main-Class），擋掉下錯或壞掉的檔案。 */
    static void verifyJar(Path jar) throws IOException {
        String main;
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
            java.util.jar.Manifest mf = jf.getManifest();
            main = mf == null ? null : mf.getMainAttributes().getValue("Main-Class");
        } catch (IOException e) {
            throw new IOException("下載的檔案不是完整的遊戲檔（" + e.getMessage() + "）", e);
        }
        if (main == null || !main.startsWith("com.shatteredpixel.shatteredpixeldungeon.")) {
            throw new IOException("檔案不是 Shattered Pixel Dungeon 桌面版");
        }
    }

    @Override
    public DataKind dataKind() {
        return DataKind.DIRECTORY;
    }

    @Override
    public String dataButtonText() {
        return "開啟存檔資料夾";
    }

    @Override
    public String dataEmptyText() {
        return "還沒有存檔（第一次進遊戲後會建立）";
    }

    @Override
    public DataCheck checkData(Path data) {
        return DataCheck.ok("", "《" + title() + "》");
    }

    /** 遊戲啟動時的 user.home。 */
    static Path gameUserHome(Path gameHome) {
        return gameHome.resolve(HOME_DIR);
    }

    /** 這個平台上遊戲的設定與存檔資料夾（見類別說明）。 */
    static Path profileDir(Path gameHome, Platform p) {
        Path home = gameUserHome(gameHome);
        if (p.isMac()) {
            return home.resolve("Library").resolve("Application Support").resolve(TITLE);
        }
        if (p.isWindows()) {
            return home.resolve("AppData").resolve("Roaming").resolve("." + VENDOR).resolve(TITLE);
        }
        return home.resolve(".local").resolve("share").resolve("." + VENDOR)
                .resolve(TITLE.toLowerCase(Locale.ROOT).replace(" ", "-"));
    }

    static Path settingsFile(Path gameHome, Platform p) {
        return profileDir(gameHome, p).resolve(SETTINGS_FILE);
    }

    /**
     * 啟動前依「視窗化／靜音」改寫遊戲設定檔：勾靜音就把音樂與音效關掉（{@code music=false}、{@code soundfx=false}），
     * 取消勾選才打開；視窗化就 {@code fullscreen=false}（官方桌面版預設全螢幕）。第一次啟動（還沒設定檔）時順便把語言
     * 設成繁體中文，之後使用者在遊戲裡改的語言不動。
     */
    @Override
    public void prepare(LaunchContext ctx) throws IOException {
        Path file = settingsFile(ctx.gameHome, ctx.platform);
        Files.createDirectories(file.getParent());
        Properties p = readSettings(file);
        p.setProperty(KEY_MUSIC, Boolean.toString(!ctx.muted));
        p.setProperty(KEY_SOUND_FX, Boolean.toString(!ctx.muted));
        p.setProperty(KEY_FULLSCREEN, Boolean.toString(!ctx.windowed));
        if (!p.containsKey(KEY_LANG)) {
            p.setProperty(KEY_LANG, LANG_ZH_HANT);
        }
        Path tmp = file.resolveSibling(SETTINGS_FILE + ".tmp");
        try (OutputStream out = Files.newOutputStream(tmp)) {
            p.storeToXML(out, null);
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /** 讀遊戲設定檔（libGDX Lwjgl3Preferences 的 Properties XML）；沒有或壞掉回傳空的。 */
    static Properties readSettings(Path file) {
        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                p.loadFromXML(in);
            } catch (IOException | RuntimeException e) {
                p.clear();
            }
        }
        return p;
    }

    /** 執行 SysHelper 的 Java；Windows 用 javaw.exe（不開主控台視窗），找不到才用 java.exe。 */
    Path javaExecutable(Platform p) {
        Path bin = javaHome.resolve("bin");
        if (p.isWindows()) {
            Path javaw = bin.resolve("javaw.exe");
            return Files.isRegularFile(javaw) ? javaw : bin.resolve("java.exe");
        }
        return bin.resolve("java");
    }

    @Override
    public List<String> preflight(LaunchContext ctx, CommandRunner runner) {
        Path java = javaExecutable(ctx.platform);
        if (!Files.isRegularFile(java)) {
            return List.of("找不到可用的 Java（" + java + "）");
        }
        return Collections.emptyList();
    }

    /**
     * {@code <java> [-XstartOnFirstThread] -Duser.home=<遊戲資料夾>/home -jar ShatteredPD.jar}。macOS 一定要
     * {@code -XstartOnFirstThread}（LWJGL3／GLFW 必須在主執行緒開視窗；沒帶的話遊戲會自己再開一個 Java，外掛就追蹤不到）。
     */
    @Override
    public List<String> command(LaunchContext ctx) {
        List<String> cmd = new ArrayList<>();
        cmd.add(javaExecutable(ctx.platform).toString());
        if (ctx.platform.isMac()) {
            cmd.add("-XstartOnFirstThread");
        }
        cmd.add("-Duser.home=" + gameUserHome(ctx.gameHome).toAbsolutePath());
        cmd.add("-jar");
        cmd.add(ctx.executable.toAbsolutePath().toString());
        return cmd;
    }

    /** Linux 的存檔看 XDG_DATA_HOME，一併指到遊戲資料夾。 */
    @Override
    public Map<String, String> environment(LaunchContext ctx, Map<String, String> inherited) {
        if (ctx.platform.isMac() || ctx.platform.isWindows()) {
            return Collections.emptyMap();
        }
        Map<String, String> env = new HashMap<>();
        env.put("XDG_DATA_HOME", gameUserHome(ctx.gameHome).resolve(".local").resolve("share").toAbsolutePath()
                .toString());
        return env;
    }

    @Override
    public Path workingDir(LaunchContext ctx) {
        return ctx.executable.toAbsolutePath().getParent();
    }

    @Override
    public Path saveDir(Path gameHome) {
        return profileDir(gameHome, platform);
    }

    /** 進度（game1/…）、排行、徽章、圖鑑都是 .dat；設定檔 settings.xml 每台電腦各自保留，不同步。 */
    @Override
    public boolean isSaveFile(String relativePath) {
        String p = relativePath == null ? "" : relativePath.replace('\\', '/');
        return p.toLowerCase(Locale.ROOT).endsWith(".dat") && !p.contains("../") && !p.startsWith("/")
                && !p.contains(":");
    }

    @Override
    public String cloudSlot() {
        return CLOUD_SLOT;
    }
}
