package com.example.plugin.gzdoom;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 選用外掛「毀滅戰士」（#1727）：用 GZDoom 開源引擎玩經典 2.5D 射擊，遊戲開在獨立原生視窗。
 * 外掛不帶引擎或遊戲資料：引擎第一次使用時從官方 Release 下載；遊戲資料匯入自備的 IWAD 或一鍵下載免費 Freedoom。
 * 預設靜音、視窗化，不跳窗、不搶焦點。移除外掛不影響主程式。
 */
public final class GzdoomPlugin implements SysHelperPlugin {

    public static final String ID = "gzdoom";
    public static final String TITLE = "毀滅戰士";
    public static final String TOOLTIP = "用 GZDoom 開源引擎玩經典 2.5D 射擊（獨立視窗，可用免費 Freedoom）";
    /** 排在經典遊戲（1095）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1097;

    private GzdoomPanel panel;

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
        EngineInstaller installer = new EngineInstaller(EngineInstaller.defaultHome(dataDir), Platform.current(),
                Net.SYSTEM, CommandRunner.SYSTEM);
        panel = new GzdoomPanel(dataDir, context.settings(), context::log, background(context),
                SaveRemote.from(context), installer, Net.SYSTEM, GameProcess.SYSTEM);
        return panel;
    }

    static GzdoomPanel.Background background(PluginContext context) {
        return new GzdoomPanel.Background() {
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
