package com.example.plugin.classicgames;

import java.nio.file.Path;

/** 一次啟動需要的全部資訊。 */
final class LaunchContext {
    final Platform platform;
    /** 引擎執行檔（macOS 為 .app 裡 Contents/MacOS 的那顆）。 */
    final Path executable;
    /** 這款遊戲的資料夾 {@code ~/.punchclock/classic-games/<引擎>/}（存檔、設定都放這）。 */
    final Path gameHome;
    /** 使用者選的資料檔或資料夾。 */
    final Path data;
    final DataCheck dataCheck;
    final boolean windowed;
    final boolean muted;
    /** 連線對戰用的 TCP 埠（#1713）；0 = 用引擎預設。 */
    final int networkPort;

    LaunchContext(Platform platform, Path executable, Path gameHome, Path data, DataCheck dataCheck,
                  boolean windowed, boolean muted) {
        this(platform, executable, gameHome, data, dataCheck, windowed, muted, 0);
    }

    LaunchContext(Platform platform, Path executable, Path gameHome, Path data, DataCheck dataCheck,
                  boolean windowed, boolean muted, int networkPort) {
        this.networkPort = networkPort;
        this.platform = platform;
        this.executable = executable;
        this.gameHome = gameHome;
        this.data = data;
        this.dataCheck = dataCheck;
        this.windowed = windowed;
        this.muted = muted;
    }
}
