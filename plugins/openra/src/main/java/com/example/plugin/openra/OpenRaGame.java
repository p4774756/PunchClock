package com.example.plugin.openra;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * OpenRA 官方版（#1759）：一個引擎、三款遊戲（mod）。版本選單就是「玩哪一款」：紅色警戒（ra）、終極動員令（cnc）、
 * 沙丘魔堡 2000（d2k）。不需要使用者自備資料：第一次進遊戲時 OpenRA 會提示從官方免費來源下載原版素材。
 *
 * <p>啟動時帶 {@code Engine.SupportDir} 指到 {@code <遊戲資料夾>/support/}：設定、下載的素材、存檔都放這，重新下載引擎
 * 也不會動到。存檔在 {@code support/Saves/<mod>/<引擎版本>/*.orasav}。
 */
final class OpenRaGame implements NativeGameDescriptor {

    static final String REPO = "OpenRA/OpenRA";
    /** 已實測 macOS 12 Intel／Windows x64 都能跑的版本；GitHub API 讀不到時用這版的固定網址。 */
    static final String KNOWN_TAG = "release-20250330";
    static final String SUPPORT_DIR = "support";

    static final String RA = "ra";
    static final String CNC = "cnc";
    static final String D2K = "d2k";

    /** {代號, 選單文字, macOS .app 名稱, Windows 執行檔}。 */
    static final String[][] MODS = {
            {RA, "紅色警戒", "OpenRA - Red Alert.app", "RedAlert.exe"},
            {CNC, "終極動員令", "OpenRA - Tiberian Dawn.app", "TiberianDawn.exe"},
            {D2K, "沙丘魔堡 2000", "OpenRA - Dune 2000.app", "Dune2000.exe"},
    };

    @Override
    public String id() {
        return "openra";
    }

    @Override
    public String title() {
        return "紅色警戒";
    }

    @Override
    public String engineName() {
        return "OpenRA";
    }

    @Override
    public String summary() {
        return "官方開源版《紅色警戒》《終極動員令》《沙丘魔堡 2000》，戰役與遭遇戰完整可玩";
    }

    @Override
    public String homeDirName() {
        return "openra";
    }

    @Override
    public String releaseRepo() {
        return REPO;
    }

    @Override
    public List<String> assetPatterns(Platform platform) {
        switch (platform) {
            case MAC_X64:
            case MAC_ARM64:
                return List.of("OpenRA-release-[0-9]+\\.dmg");
            case WINDOWS_X64:
                return List.of("OpenRA-release-[0-9]+-x64-winportable\\.zip");
            case WINDOWS_X86:
                return List.of("OpenRA-release-[0-9]+-x86-winportable\\.zip");
            default:
                return Collections.emptyList();
        }
    }

    @Override
    public String fallbackAssetName(Platform platform) {
        String base = "https://github.com/" + REPO + "/releases/download/" + KNOWN_TAG + "/OpenRA-" + KNOWN_TAG;
        switch (platform) {
            case MAC_X64:
            case MAC_ARM64:
                return base + ".dmg";
            case WINDOWS_X64:
                return base + "-x64-winportable.zip";
            case WINDOWS_X86:
                return base + "-x86-winportable.zip";
            default:
                return null;
        }
    }

    static String[] mod(String variant) {
        for (String[] m : MODS) {
            if (m[0].equals(variant)) {
                return m;
            }
        }
        return MODS[0];
    }

    /** 某一款遊戲的執行檔（macOS 是 .app 裡的 Launcher）；沒裝回傳 null。 */
    static Path executable(Path engineDir, Platform platform, String variant) {
        if (engineDir == null) {
            return null;
        }
        String[] m = mod(variant);
        Path exe = platform.isMac()
                ? engineDir.resolve(m[2]).resolve("Contents").resolve("MacOS").resolve("Launcher")
                : engineDir.resolve(m[3]);
        return Files.isRegularFile(exe) ? exe : null;
    }

    /** 三款都在才算裝好。回傳紅色警戒的執行檔。 */
    @Override
    public Path findExecutable(Path engineDir, Platform platform) {
        for (String[] m : MODS) {
            if (executable(engineDir, platform, m[0]) == null) {
                return null;
            }
        }
        return executable(engineDir, platform, RA);
    }

    @Override
    public DataKind dataKind() {
        return DataKind.DIRECTORY;
    }

    @Override
    public String dataButtonText() {
        return "選擇遊戲";
    }

    @Override
    public String dataEmptyText() {
        return CONTENT_TEXT;
    }

    static final String CONTENT_TEXT = "不用另外購買：第一次進遊戲時，OpenRA 會提示直接下載官方免費釋出的原版素材";

    @Override
    public DataCheck checkData(Path data) {
        return checkData(data, RA);
    }

    /** 不需要使用者資料：選了哪一款就玩哪一款。 */
    @Override
    public DataCheck checkData(Path data, String preferredVariant) {
        String[] m = mod(preferredVariant);
        return DataCheck.ok(m[0], "《" + m[1] + "》");
    }

    @Override
    public List<String[]> variantChoices() {
        List<String[]> out = new ArrayList<>();
        for (String[] m : MODS) {
            out.add(new String[] {m[0], m[1]});
        }
        return out;
    }

    @Override
    public void prepare(LaunchContext ctx) throws IOException {
        // Engine.SupportDir 必須是已經存在的資料夾，OpenRA 才會採用
        Files.createDirectories(supportDir(ctx.gameHome));
    }

    static Path supportDir(Path gameHome) {
        return gameHome.resolve(SUPPORT_DIR);
    }

    @Override
    public List<String> command(LaunchContext ctx) {
        String variant = ctx.dataCheck.variant;
        Path engine = ctx.gameHome.resolve(EngineInstaller.ENGINE_DIR);
        Path exe = executable(engine, ctx.platform, variant);
        if (exe == null) {
            exe = ctx.executable;
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(exe.toString());
        if (ctx.platform.isWindows()) {
            // 帶 Engine.LaunchPath 時 RedAlert.exe 等直接在同一個行程跑遊戲；不帶的話官方啟動器會用空白把參數拼起來
            // 再開一次自己，路徑有空白就會斷掉，也追蹤不到遊戲什麼時候結束。
            cmd.add("Engine.LaunchPath=" + exe);
            cmd.add("Game.Mod=" + mod(variant)[0]);
        }
        cmd.add("Engine.SupportDir=" + supportDir(ctx.gameHome).toAbsolutePath());
        cmd.add("Graphics.Mode=" + (ctx.windowed ? "Windowed" : "PseudoFullscreen"));
        cmd.add("Sound.Mute=" + (ctx.muted ? "True" : "False"));
        return cmd;
    }

    @Override
    public Path saveDir(Path gameHome) {
        return saveDir(gameHome, RA);
    }

    /** {@code support/Saves/<mod>/}：底下依引擎版本分資料夾，整個一起同步。 */
    @Override
    public Path saveDir(Path gameHome, String variant) {
        return supportDir(gameHome).resolve("Saves").resolve(mod(variant)[0]);
    }

    @Override
    public boolean isSaveFile(String relativePath) {
        String p = relativePath == null ? "" : relativePath.replace('\\', '/');
        return p.toLowerCase(Locale.ROOT).endsWith(".orasav") && !p.contains("../") && !p.startsWith("/");
    }

    @Override
    public String cloudSlot() {
        return cloudSlot(RA);
    }

    @Override
    public String cloudSlot(String variant) {
        return "native-openra-" + mod(variant)[0];
    }

    /** OpenRA 的 macOS 版（.NET 執行環境）需要 macOS 10.15 以上。 */
    @Override
    public String platformNote(Platform platform, String osVersion) {
        if (!platform.isMac() || osVersion == null || osVersion.isEmpty()) {
            return null;
        }
        String[] parts = osVersion.split("\\.");
        try {
            int major = Integer.parseInt(parts[0].trim());
            int minor = parts.length > 1 ? Integer.parseInt(parts[1].replaceAll("[^0-9].*", "")) : 0;
            if (major < 10 || major == 10 && minor < 15) {
                return "需要 macOS 10.15 以上";
            }
        } catch (NumberFormatException ignored) {
            return null;
        }
        return null;
    }
}
