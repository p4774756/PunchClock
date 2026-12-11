package com.example.plugin.classicgames;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 《小朋友齊打交 2》（Little Fighter 2 v2.0a）：開源重寫引擎 OpenLF2（https://github.com/OpenLF2/OpenLF2，MIT）（#1713）。
 *
 * <p>OpenLF2 直接讀原版免費安裝檔 {@code LF2_v2.0a.exe} 或 {@code lf2_v20a_Setup.exe}（引擎自己比對大小與 SHA-256，
 * 不用解壓縮），啟動參數 {@code --installer 檔案 --config-dir 資料夾}：{@code config.json} 與錄影 {@code recording/*.lfr}
 * 都放在 config-dir。連線對戰是 TCP，預設埠 12345（{@code --port N} 可改），只能跟 OpenLF2 玩家連線。
 *
 * <p>v1.2.0 發行檔：Windows 是 Inno Setup 安裝程式（{@code OpenLF2-Windows-x64.exe}，外掛用靜默模式裝進自己的資料夾），
 * macOS 是 {@code OpenLF2-macos-x64.app.zip}／{@code -arm64.app.zip}（裡面的 dylib 有符號連結），Linux 是 AppImage。
 * 官方 macOS 版的執行檔與 dylib 都標 {@code LC_BUILD_VERSION minos 13.0}，macOS 12 以下不能執行。
 */
final class OpenLF2Game implements NativeGameDescriptor {

    static final String ID = "lf2";
    static final String REPO = "OpenLF2/OpenLF2";
    /** OpenLF2 連線對戰預設 TCP 埠（application.cpp {@code network_port = 12345}）。 */
    static final int DEFAULT_PORT = 12345;
    /** 官方 macOS 版最低需求（Mach-O minos 13.0）。 */
    static final int MAC_MIN_MAJOR = 13;

    static final String MAC_X64_ASSET = "OpenLF2-macos-x64.app.zip";
    static final String MAC_ARM64_ASSET = "OpenLF2-macos-arm64.app.zip";
    static final String WIN64_ASSET = "OpenLF2-Windows-x64.exe";
    static final String WIN32_ASSET = "OpenLF2-Windows-x86.exe";
    static final String LINUX_ASSET = "OpenLF2-x86_64.AppImage";

    static final String INSTALLER = "LF2_v2.0a.exe";
    static final long INSTALLER_SIZE = 29_586_263L;
    static final String INSTALLER_SHA256 = "540c485547e234b0d09595f54d067aafd7176092c308aca61868f3cbc03030e1";
    static final String ALT_INSTALLER = "lf2_v20a_Setup.exe";
    static final long ALT_INSTALLER_SIZE = 31_904_750L;
    static final String VARIANT_ORIGINAL = "original";

    /** 原作官方免費發行的安裝檔（OpenLF2 自己也是從這幾個來源抓）。 */
    static final FreeData INSTALLER_DATA = new FreeData("免費原版安裝檔（LF2_v2.0a.exe，約 30 MB）", INSTALLER,
            List.of("https://lf2.net/LF2_v2.0a.exe",
                    "https://web.archive.org/web/20260921121026id_/https://lf2.net/LF2_v2.0a.exe"),
            INSTALLER_SIZE, INSTALLER_SHA256, "下載免費原版安裝檔");

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String title() {
        return "小朋友齊打交 2";
    }

    @Override
    public String engineName() {
        return "OpenLF2";
    }

    @Override
    public String summary() {
        return "開源重寫引擎，直接讀原版免費安裝檔（不用解壓縮），可跟好友連線對戰";
    }

    @Override
    public String homeDirName() {
        return "openlf2";
    }

    @Override
    public String releaseRepo() {
        return REPO;
    }

    @Override
    public List<String> assetPatterns(Platform platform) {
        switch (platform) {
            case MAC_X64:
                return List.of("OpenLF2-macos-x64\\.app\\.zip");
            case MAC_ARM64:
                return List.of("OpenLF2-macos-arm64\\.app\\.zip");
            case WINDOWS_X64:
                return List.of("OpenLF2-Windows-x64\\.exe");
            case WINDOWS_X86:
                return List.of("OpenLF2-Windows-x86\\.exe");
            case LINUX_X64:
                return List.of("OpenLF2-x86_64\\.AppImage");
            default:
                return Collections.emptyList();
        }
    }

    @Override
    public String fallbackAssetName(Platform platform) {
        switch (platform) {
            case MAC_X64:
                return MAC_X64_ASSET;
            case MAC_ARM64:
                return MAC_ARM64_ASSET;
            case WINDOWS_X64:
                return WIN64_ASSET;
            case WINDOWS_X86:
                return WIN32_ASSET;
            case LINUX_X64:
                return LINUX_ASSET;
            default:
                return null;
        }
    }

    @Override
    public Path findExecutable(Path engineDir, Platform platform) {
        try {
            if (platform.isMac()) {
                return Archives.appExecutable(Archives.findAppBundle(engineDir), "openlf2");
            }
            if (platform.isWindows()) {
                return Archives.findFile(engineDir, 3, "openlf2.exe");
            }
            if (platform == Platform.LINUX_X64 && Files.isDirectory(engineDir)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(engineDir)) {
                    for (Path p : ds) {
                        if (Files.isRegularFile(p)
                                && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".appimage")) {
                            return p;
                        }
                    }
                }
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    @Override
    public DataKind dataKind() {
        return DataKind.FILE;
    }

    @Override
    public String dataButtonText() {
        return "選擇 LF2_v2.0a.exe…";
    }

    @Override
    public String dataEmptyText() {
        return "尚未選擇原版安裝檔（LF2_v2.0a.exe 或 lf2_v20a_Setup.exe）";
    }

    /** 名稱與大小都要是 OpenLF2 支援的兩個安裝檔之一（SHA-256 由引擎啟動時檢查）。 */
    @Override
    public DataCheck checkData(Path data) {
        if (data == null) {
            return DataCheck.fail(dataEmptyText());
        }
        if (!Files.isRegularFile(data)) {
            return DataCheck.fail("找不到安裝檔：" + data);
        }
        String name = data.getFileName().toString();
        boolean main = name.equalsIgnoreCase(INSTALLER);
        if (!main && !name.equalsIgnoreCase(ALT_INSTALLER)) {
            return DataCheck.fail("請選擇原版安裝檔 LF2_v2.0a.exe 或 lf2_v20a_Setup.exe（不用解壓縮），目前選的是 " + name);
        }
        long want = main ? INSTALLER_SIZE : ALT_INSTALLER_SIZE;
        try {
            long size = Files.size(data);
            if (size != want) {
                return DataCheck.fail(name + " 大小不對（" + size + " bytes，應為 " + want
                        + " bytes），可能沒下載完整，或不是 v2.0a 版");
            }
        } catch (IOException e) {
            return DataCheck.fail("讀不到安裝檔：" + e.getMessage());
        }
        return DataCheck.ok(VARIANT_ORIGINAL, "原版安裝檔 v2.0a");
    }

    /** 在資料夾裡找現成的原版安裝檔（優先 LF2_v2.0a.exe）；沒有回傳 null。 */
    static Path findInstaller(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return null;
        }
        OpenLF2Game g = new OpenLF2Game();
        for (String n : new String[] {INSTALLER, ALT_INSTALLER}) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path p : ds) {
                    if (p.getFileName().toString().equalsIgnoreCase(n) && g.checkData(p).ok) {
                        return p;
                    }
                }
            } catch (IOException e) {
                return null;
            }
        }
        return null;
    }

    @Override
    public FreeData freeData() {
        return INSTALLER_DATA;
    }

    @Override
    public boolean hasWindowOptions() {
        return false;
    }

    @Override
    public int networkPort() {
        return DEFAULT_PORT;
    }

    @Override
    public String platformNote(Platform platform, String osVersion) {
        if (!platform.isMac()) {
            return null;
        }
        int major = majorVersion(osVersion);
        if (major > 0 && major < MAC_MIN_MAJOR) {
            return "需要 macOS " + MAC_MIN_MAJOR + " 以上（這台是 " + osVersion.trim() + "）";
        }
        return null;
    }

    /** {@code 12.7.6} → 12；看不懂回傳 0（不擋）。macOS 11 之前 Java 可能回報 10.16，一樣當成太舊。 */
    static int majorVersion(String v) {
        if (v == null) {
            return 0;
        }
        String s = v.trim();
        int dot = s.indexOf('.');
        try {
            return Integer.parseInt(dot < 0 ? s : s.substring(0, dot));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @Override
    public List<String> preflight(LaunchContext ctx, CommandRunner runner) {
        if (!ctx.platform.isMac()) {
            return Collections.emptyList();
        }
        String ver = System.getProperty("os.version", "");
        try {
            CommandRunner.Result r = runner.run(List.of("sw_vers", "-productVersion"), 10);
            if (r.ok() && !r.output.trim().isEmpty()) {
                ver = r.output.trim();
            }
        } catch (IOException ignored) {
            // 用 Java 回報的版本
        }
        String note = platformNote(ctx.platform, ver);
        return note == null ? Collections.emptyList()
                : List.of("OpenLF2 官方 macOS 版" + note + "，請改在 Windows 或 macOS " + MAC_MIN_MAJOR + " 以上的電腦玩");
    }

    static Path configDir(Path gameHome) {
        return gameHome.resolve("config");
    }

    @Override
    public void prepare(LaunchContext ctx) throws IOException {
        Files.createDirectories(configDir(ctx.gameHome).resolve("recording"));
    }

    @Override
    public List<String> command(LaunchContext ctx) {
        List<String> cmd = new ArrayList<>();
        cmd.add(ctx.executable.toString());
        cmd.add("--config-dir");
        cmd.add(configDir(ctx.gameHome).toString());
        cmd.add("--installer");
        cmd.add(ctx.data.toAbsolutePath().toString());
        if (ctx.networkPort > 0 && ctx.networkPort != DEFAULT_PORT) {
            cmd.add("--port");
            cmd.add(String.valueOf(ctx.networkPort));
        }
        return cmd;
    }

    /** 雲端存檔同步 config-dir 裡的設定（按鍵、名字）與錄影。 */
    @Override
    public Path saveDir(Path gameHome) {
        return configDir(gameHome);
    }

    @Override
    public boolean isSaveFile(String relativePath) {
        if (relativePath == null) {
            return false;
        }
        String n = relativePath.toLowerCase(Locale.ROOT);
        if (n.equals("config.json")) {
            return true;
        }
        if (!n.startsWith("recording/")) {
            return false;
        }
        String f = n.substring("recording/".length());
        return !f.isEmpty() && !f.contains("/") && !f.startsWith(".") && f.endsWith(".lfr");
    }

    @Override
    public String cloudSlot() {
        return "native-openlf2";
    }
}
