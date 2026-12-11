package com.example.plugin.classicgames;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 《暗黑破壞神 1》：開源重寫引擎 DevilutionX（https://github.com/diasurgical/DevilutionX），
 * 需要原版 DIABDAT.MPQ，或官方提供的免費試玩版 spawn.mpq。
 */
final class DevilutionXGame implements NativeGameDescriptor {

    static final String ID = "diablo1";
    static final String REPO = "diasurgical/DevilutionX";
    /**
     * macOS 一律用 Universal 版（x86_64＋arm64，macOS 10.12 以上）。官方另一個 {@code macOS-intel-x86.dmg}
     * 是 32 位元 i386＋SDL 1.2 的舊系統版本，macOS 10.15 之後根本不能執行，所以刻意不用。
     */
    static final String MAC_UNIVERSAL_ASSET = "devilutionx-macOS-universal.dmg";
    static final String WIN64_ASSET = "devilutionx-windows-x86_64.zip";
    static final String WIN32_ASSET = "devilutionx-windows-i386.zip";

    static final String FULL_DATA = "DIABDAT.MPQ";
    static final String SPAWN_DATA = "spawn.mpq";
    static final String VARIANT_FULL = "full";
    static final String VARIANT_SPAWN = "spawn";

    /** 官方 devilutionx-assets Release 的試玩版資料（25,448,219 bytes）。 */
    static final FreeData SPAWN = new FreeData("免費試玩版資料（spawn.mpq，約 25 MB）", SPAWN_DATA,
            List.of("https://github.com/diasurgical/devilutionx-assets/releases/download/v5/spawn.mpq",
                    "https://github.com/diasurgical/devilutionx-assets/releases/download/v4/spawn.mpq"),
            25448219L, "64427cd7c1ba904eaa2e0031c16a6b136d0ecef9abc888c5ff8344b459356e38");

    /** DevilutionX 音量最小值（diablo.ini 的 Sound Volume／Music Volume）。 */
    static final int VOLUME_MIN = -1600;
    static final String INI = "diablo.ini";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String title() {
        return "暗黑破壞神 1";
    }

    @Override
    public String engineName() {
        return "DevilutionX";
    }

    @Override
    public String summary() {
        return "開源重寫引擎，需要原版 DIABDAT.MPQ，或下載免費試玩版資料";
    }

    @Override
    public String homeDirName() {
        return "devilutionx";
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
                return List.of("devilutionx-macos-universal\\.dmg", "devilutionx-macos-(x86_64|x64)\\.dmg");
            case WINDOWS_X64:
                return List.of("devilutionx-windows-(x86_64|x64)\\.zip");
            case WINDOWS_X86:
                return List.of("devilutionx-windows-(i386|x86)\\.zip");
            default:
                return Collections.emptyList();
        }
    }

    @Override
    public String fallbackAssetName(Platform platform) {
        switch (platform) {
            case MAC_X64:
            case MAC_ARM64:
                return MAC_UNIVERSAL_ASSET;
            case WINDOWS_X64:
                return WIN64_ASSET;
            case WINDOWS_X86:
                return WIN32_ASSET;
            default:
                return null;
        }
    }

    @Override
    public Path findExecutable(Path engineDir, Platform platform) {
        try {
            if (platform.isMac()) {
                return Archives.appExecutable(Archives.findAppBundle(engineDir), "devilutionx");
            }
            if (platform.isWindows()) {
                return Archives.findFile(engineDir, 3, "devilutionx.exe");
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
        return "選擇 DIABDAT.MPQ…";
    }

    @Override
    public String dataEmptyText() {
        return "尚未選擇遊戲資料檔（DIABDAT.MPQ）";
    }

    @Override
    public DataCheck checkData(Path data) {
        if (data == null) {
            return DataCheck.fail(dataEmptyText());
        }
        if (!Files.isRegularFile(data)) {
            return DataCheck.fail("找不到資料檔：" + data);
        }
        String name = data.getFileName().toString();
        boolean spawn = name.equalsIgnoreCase(SPAWN_DATA);
        if (!spawn && !name.equalsIgnoreCase(FULL_DATA)) {
            return DataCheck.fail("請選擇 DIABDAT.MPQ（或試玩版 spawn.mpq），目前選的是 " + name);
        }
        try {
            long size = Files.size(data);
            if (size < 1024 * 1024) {
                return DataCheck.fail(name + " 太小（" + size + " bytes），可能沒有下載完整");
            }
            if (!isMpq(data)) {
                return DataCheck.fail(name + " 不是有效的 MPQ 資料檔");
            }
        } catch (IOException e) {
            return DataCheck.fail("讀不到資料檔：" + e.getMessage());
        }
        return spawn ? DataCheck.ok(VARIANT_SPAWN, "免費試玩版資料") : DataCheck.ok(VARIANT_FULL, "完整版資料");
    }

    /** MPQ 檔頭 {@code MPQ\x1A}：通常在開頭，也可能在 512 bytes 對齊的位置（最多看前 4 MB）。 */
    static boolean isMpq(Path file) throws IOException {
        byte[] buf = new byte[4];
        try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(file)) {
            long limit = Math.min(ch.size() - 4, 4L * 1024 * 1024);
            for (long off = 0; off <= limit; off += 512) {
                java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(buf);
                ch.read(bb, off);
                if (buf[0] == 'M' && buf[1] == 'P' && buf[2] == 'Q' && buf[3] == 0x1A) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public FreeData freeData() {
        return SPAWN;
    }

    static Path configDir(Path gameHome) {
        return gameHome.resolve("config");
    }

    /** 依視窗化／靜音改寫 diablo.ini（只動這三個鍵，其他設定保留）。 */
    @Override
    public void prepare(LaunchContext ctx) throws IOException {
        Path ini = configDir(ctx.gameHome).resolve(INI);
        Files.createDirectories(saveDir(ctx.gameHome));
        IniFile f = IniFile.load(ini);
        f.set("Graphics", "Fullscreen", ctx.windowed ? "0" : "1");
        if (ctx.muted) {
            f.set("Audio", "Sound Volume", String.valueOf(VOLUME_MIN));
            f.set("Audio", "Music Volume", String.valueOf(VOLUME_MIN));
        } else {
            // 只把之前被靜音的音量調回來；使用者在遊戲裡自己調的音量不動
            for (String k : new String[] {"Sound Volume", "Music Volume"}) {
                String v = f.get("Audio", k);
                if (v == null || v.equals(String.valueOf(VOLUME_MIN))) {
                    f.set("Audio", k, "0");
                }
            }
        }
        f.save(ini);
    }

    @Override
    public List<String> command(LaunchContext ctx) {
        List<String> cmd = new ArrayList<>();
        cmd.add(ctx.executable.toString());
        cmd.add("--data-dir");
        cmd.add(ctx.data.toAbsolutePath().getParent().toString());
        cmd.add("--save-dir");
        cmd.add(saveDir(ctx.gameHome).toString());
        cmd.add("--config-dir");
        cmd.add(configDir(ctx.gameHome).toString());
        cmd.add(VARIANT_SPAWN.equals(ctx.dataCheck.variant) ? "--spawn" : "--diablo");
        return cmd;
    }

    @Override
    public Path saveDir(Path gameHome) {
        return gameHome.resolve("saves");
    }

    /** 存檔資料夾第一層的 {@code .sv}（含 Hellfire 的 {@code .hsv}）。 */
    @Override
    public boolean isSaveFile(String relativePath) {
        if (relativePath == null || relativePath.contains("/") || relativePath.startsWith(".")) {
            return false;
        }
        String n = relativePath.toLowerCase(Locale.ROOT);
        return n.endsWith(".sv") || n.endsWith(".hsv");
    }

    @Override
    public String cloudSlot() {
        return "native-devilutionx";
    }
}
