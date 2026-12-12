package com.example.plugin.shatteredpd;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 選用外掛「破碎的像素地牢」（#1781）：玩開源回合制地城探險 Shattered Pixel Dungeon，遊戲開在獨立原生視窗。
 * 外掛不帶遊戲本體或素材，第一次使用時才從官方 GitHub Release 下載；預設靜音、視窗化，不跳窗、不搶焦點。
 * 移除外掛不影響主程式。
 */
public final class ShatteredPdPlugin implements SysHelperPlugin {

    public static final String ID = "shatteredpd";
    public static final String TITLE = "破碎的像素地牢";
    public static final String TOOLTIP = "開源像素風回合制地城探險 Shattered Pixel Dungeon，"
            + "官方遊戲檔自動下載，存檔可同步到雲端（獨立視窗）";
    /** 排在紅色警戒（1096）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1097;

    private ShatteredPdPanel panel;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return TITLE;
    }

    @Override
    public String tooltip() {
        return TOOLTIP;
    }

    @Override
    public int tabOrder() {
        return TAB_ORDER;
    }

    /** 跟其他遊戲外掛一樣用遊戲手把圖示（主程式內建圖示，不必改核心）。 */
    @Override
    public String navIconId() {
        return "gamepad";
    }

    @Override
    public boolean fillsHeight() {
        return true;
    }

    /** 用到外掛 API v5（外掛資料夾、設定、背景工作、雲端存檔）。 */
    @Override
    public int apiVersion() {
        return 5;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        Path dataDir = context.dataDir();
        EngineInstaller installer = new EngineInstaller(EngineInstaller.defaultRoot(dataDir), Platform.current(),
                Net.SYSTEM, CommandRunner.SYSTEM);
        panel = new ShatteredPdPanel(dataDir, context.settings(), context::log, background(context),
                SaveRemote.from(context), installer, CommandRunner.SYSTEM, GameProcess.SYSTEM, new ShatteredPdGame());
        return panel;
    }

    static ShatteredPdPanel.Background background(PluginContext context) {
        return new ShatteredPdPanel.Background() {
            @Override
            public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
                context.runInBackground(work, onDone, onError);
            }
        };
    }

    @Override
    public void onStop() {
        if (panel != null) {
            panel.dispose();
        }
    }
}
