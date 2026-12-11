package com.example.plugin.gzdoom;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * GZDoom 的啟動參數（#1727）。存檔與設定都放在外掛自己的資料夾，雲端存檔只打包存檔、不含大型 WAD；
 * 一律帶 {@code -iwad}，GZDoom 不會跳出選遊戲視窗（{@code +queryiwad 0} 再保險一次）。
 */
final class Launch {

    /** 存檔副檔名（GZDoom 存檔是 {@code .zds}）。 */
    static final String SAVE_EXT = ".zds";

    private Launch() {
    }

    static List<String> command(Path exe, Path iwad, Path saveDir, Path config, boolean windowed, boolean muted) {
        List<String> cmd = new ArrayList<>();
        cmd.add(exe.toAbsolutePath().toString());
        cmd.add("-iwad");
        cmd.add(iwad.toAbsolutePath().toString());
        cmd.add("-savedir");
        cmd.add(saveDir.toAbsolutePath().toString());
        cmd.add("-config");
        cmd.add(config.toAbsolutePath().toString());
        // GZDoom 沒有 -windowed 參數：+指令在建立視窗前就會執行，直接設定 vid_fullscreen
        cmd.add("+vid_fullscreen");
        cmd.add(windowed ? "0" : "1");
        if (muted) {
            cmd.add("-nosound");
            cmd.add("-nomusic");
        }
        cmd.add("-nostartup"); // 不顯示啟動畫面
        cmd.add("+showendoom");
        cmd.add("0"); // 結束時不另外跳出 ENDOOM 文字視窗
        cmd.add("+queryiwad");
        cmd.add("0"); // 不跳出選遊戲視窗（已經用 -iwad 指定）
        return cmd;
    }

    /**
     * 第一次啟動前先寫一份外掛專用設定檔：一開始就照「視窗化」設定開視窗，關閉 ENDOOM 與選遊戲視窗。
     * 已經有設定檔（玩家改過按鍵、畫面）時不動它。
     */
    static void prepareConfig(Path config, boolean windowed) throws java.io.IOException {
        if (java.nio.file.Files.exists(config)) {
            return;
        }
        java.nio.file.Files.createDirectories(config.toAbsolutePath().getParent());
        String ini = "[GlobalSettings]\n"
                + "vid_fullscreen=" + (windowed ? "false" : "true") + "\n"
                + "showendoom=0\n"
                + "queryiwad=false\n";
        java.nio.file.Files.write(config, ini.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** 這個 IWAD 的存檔資料夾：{@code <home>/saves/<短名>/}（各遊戲分開，雲端也分開）。 */
    static Path saveDir(Path home, Path iwad) {
        return home.resolve("saves").resolve(Iwads.key(iwad));
    }

    /** 外掛專用設定檔（按鍵、畫面設定），不動使用者自己裝的 GZDoom 設定。 */
    static Path config(Path home) {
        return home.resolve("gzdoom-syshelper.ini");
    }

    /** 雲端存檔代號：每個 IWAD 一個（{@code gzdoom-doom2}）。 */
    static String cloudSlot(Path iwad) {
        return "gzdoom-" + Iwads.key(iwad);
    }

    static boolean isSaveFile(String relativeName) {
        String n = relativeName.replace('\\', '/');
        return !n.contains("/") && n.toLowerCase(java.util.Locale.ROOT).endsWith(SAVE_EXT);
    }
}
