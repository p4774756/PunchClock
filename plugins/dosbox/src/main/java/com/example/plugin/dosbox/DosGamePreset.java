package com.example.plugin.dosbox;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 內建經典 DOS 遊戲預設（做法 A：單一外掛內建多款遊戲最佳化設定與操作提示）。
 */
public enum DosGamePreset {

    DUKE3D(
            "duke3d",
            "毀滅公爵 3D",
            "max",
            16,
            true,
            Arrays.asList("DUKE3D.EXE", "DUKE3D.GRP"),
            "DUKE3D.EXE",
            "方向鍵 移動轉向 ｜ Ctrl 開火 ｜ Space 互動 ｜ Shift 跑步 ｜ A 跳躍 ｜ Z 蹲下 ｜ 1–0 武器 ｜ Esc 選單"
    ),
    SIMCITY2000(
            "simcity2000",
            "模擬城市 2000",
            "auto",
            16,
            false,
            Arrays.asList("SC2000.EXE", "SC2000X.EXE"),
            "SC2000.EXE",
            "滑鼠左鍵 操作建設 ｜ 方向鍵 捲動地圖 ｜ Esc 選單"
    ),
    HEROES2(
            "heroes2",
            "魔法門英雄無敵 2",
            "auto",
            16,
            false,
            Arrays.asList("HEROES2.EXE", "HEROES2W.EXE"),
            "HEROES2.EXE",
            "滑鼠左鍵 移動／操作 ｜ Space 重訪地點 ｜ E 結束回合 ｜ Esc 選單"
    ),
    TTDX(
            "ttdx",
            "運輸大亨豪華版",
            "auto",
            16,
            false,
            Arrays.asList("TYCOON.EXE", "TTDX.EXE"),
            "TYCOON.EXE",
            "滑鼠操作為主 ｜ 方向鍵 捲動地圖 ｜ Delete 關閉視窗"
    ),
    THEME_HOSPITAL(
            "theme-hospital",
            "杏林也瘋狂",
            "auto",
            16,
            false,
            Arrays.asList("HOSPITAL.EXE"),
            "HOSPITAL.EXE",
            "滑鼠操作為主 ｜ 方向鍵 捲動醫院畫面 ｜ F1–F10 快捷功能"
    ),
    MASTER_OF_ORION(
            "master-of-orion",
            "銀河霸主",
            "auto",
            16,
            false,
            Arrays.asList("ORION2.EXE", "ORION.EXE"),
            "ORION2.EXE",
            "滑鼠操作為主 ｜ Enter 下一回合 ｜ Esc 選單"
    ),
    XCOM(
            "xcom",
            "X-COM：未知敵人",
            "auto",
            16,
            false,
            Arrays.asList("UFO.EXE", "XCOM.EXE", "GEOSCAPE.EXE", "UFO.BAT"),
            "UFO.EXE",
            "滑鼠操作為主 ｜ 1–5 戰術樓層 ｜ Esc 選單"
    ),
    DOOM(
            "doom",
            "毀滅戰士 DOOM",
            "max",
            16,
            false,
            Arrays.asList("DOOM1.WAD", "DOOM.WAD", "DOOM2.WAD"),
            "DOOM.EXE",
            "方向鍵 移動轉向 ｜ Ctrl 開火 ｜ Space 開門／開關 ｜ Shift 跑步 ｜ 1–7 武器 ｜ Tab 地圖 ｜ Esc 選單"
    ),
    WARCRAFT2(
            "warcraft2",
            "魔獸爭霸 II",
            "auto",
            16,
            false,
            Arrays.asList("WAR2.EXE"),
            "WAR2.EXE",
            "滑鼠左鍵 選取／下令 ｜ 滑鼠右鍵 移動／攻擊 ｜ 方向鍵 捲動地圖 ｜ F10 選單"
    ),
    COMMAND_AND_CONQUER(
            "command-and-conquer",
            "終極動員令 C&C",
            "auto",
            16,
            false,
            Arrays.asList("C&C.EXE"),
            "C&C.EXE",
            "滑鼠左鍵 選取／下令 ｜ 滑鼠右鍵 取消 ｜ 方向鍵 捲動地圖 ｜ Esc 選單"
    ),
    GENERIC(
            "generic",
            "一般 DOS 遊戲",
            "auto",
            16,
            false,
            Collections.emptyList(),
            null,
            "點擊遊戲畫面啟用鍵盤操作 ｜ 方向鍵／Enter／Space／Esc 依各遊戲說明"
    );

    private final String id;
    private final String displayName;
    private final String cycles;
    private final int memSizeMb;
    private final boolean needsDuke3dAutoConfig;
    private final List<String> markerFiles;
    private final String preferredExecutable;
    private final String controlsHint;

    DosGamePreset(String id,
                  String displayName,
                  String cycles,
                  int memSizeMb,
                  boolean needsDuke3dAutoConfig,
                  List<String> markerFiles,
                  String preferredExecutable,
                  String controlsHint) {
        this.id = id;
        this.displayName = displayName;
        this.cycles = cycles;
        this.memSizeMb = memSizeMb;
        this.needsDuke3dAutoConfig = needsDuke3dAutoConfig;
        this.markerFiles = markerFiles;
        this.preferredExecutable = preferredExecutable;
        this.controlsHint = controlsHint;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public String cycles() {
        return cycles;
    }

    public int memSizeMb() {
        return memSizeMb;
    }

    public boolean needsDuke3dAutoConfig() {
        return needsDuke3dAutoConfig;
    }

    public String preferredExecutable() {
        return preferredExecutable;
    }

    public String controlsHint() {
        return controlsHint;
    }

    /**
     * 依資料夾內的檔案自動辨識最合適的遊戲預設。
     */
    public static DosGamePreset detect(Path gameDir) {
        if (gameDir == null || !Files.isDirectory(gameDir)) {
            return GENERIC;
        }
        Map<String, String> upperToActual = listTopLevelFileNames(gameDir);
        for (DosGamePreset preset : values()) {
            if (preset == GENERIC) {
                continue;
            }
            for (String marker : preset.markerFiles) {
                if (upperToActual.containsKey(marker.toUpperCase(Locale.ROOT))) {
                    return preset;
                }
            }
        }
        return GENERIC;
    }

    public String resolvePreferredExecutable(Path gameDir) {
        if (gameDir == null || !Files.isDirectory(gameDir)) {
            return null;
        }
        Map<String, String> upperToActual = listTopLevelFileNames(gameDir);
        if (preferredExecutable != null) {
            String found = upperToActual.get(preferredExecutable.toUpperCase(Locale.ROOT));
            if (found != null) {
                return found;
            }
        }
        for (String marker : markerFiles) {
            String upper = marker.toUpperCase(Locale.ROOT);
            if (upper.endsWith(".EXE") || upper.endsWith(".BAT") || upper.endsWith(".COM")) {
                String found = upperToActual.get(upper);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static Map<String, String> listTopLevelFileNames(Path dir) {
        Map<String, String> map = new HashMap<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile).forEach(p -> {
                Path fn = p.getFileName();
                if (fn != null) {
                    String name = fn.toString();
                    map.put(name.toUpperCase(Locale.ROOT), name);
                }
            });
        } catch (IOException ignored) {
            // 無法列舉時回傳空表
        }
        return map;
    }
}
