package com.example.plugin.openra;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 選用外掛「紅色警戒」（#1759）：用 OpenRA 官方開源引擎玩《紅色警戒》、《終極動員令》、《沙丘魔堡 2000》，
 * 遊戲開在獨立原生視窗。外掛不帶引擎或遊戲素材；預設靜音、視窗化，不跳窗、不搶焦點。移除外掛不影響主程式。
 */
public final class OpenRaPlugin implements SysHelperPlugin {

    public static final String ID = "openra";
    public static final String TITLE = "紅色警戒";
    public static final String TOOLTIP = "下載 OpenRA 官方開源引擎玩《紅色警戒》《終極動員令》《沙丘魔堡 2000》，"
            + "素材官方免費提供，存檔可同步到雲端（獨立視窗）";
    /** 排在重裝武力（1095）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1096;

    private OpenRaPanel panel;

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

    /** 跟重裝武力一樣用遊戲手把圖示（主程式內建圖示，不必改核心）。 */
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
        panel = new OpenRaPanel(dataDir, context.settings(), context::log, background(context),
                SaveRemote.from(context), installer, CommandRunner.SYSTEM, GameProcess.SYSTEM, new OpenRaGame());
        return panel;
    }

    static OpenRaPanel.Background background(PluginContext context) {
        return new OpenRaPanel.Background() {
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
