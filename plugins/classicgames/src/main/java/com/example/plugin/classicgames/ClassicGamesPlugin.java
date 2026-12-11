package com.example.plugin.classicgames;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 選用外掛「經典遊戲」（#1701）：早期經典遊戲開源原生引擎的統一啟動器，遊戲開在獨立原生視窗。
 * 外掛不帶任何引擎或遊戲資料；預設靜音、視窗化，不跳窗、不搶焦點。移除外掛不影響主程式。
 */
public final class ClassicGamesPlugin implements SysHelperPlugin {

    public static final String ID = "classicgames";
    public static final String TITLE = "經典遊戲";
    public static final String TOOLTIP = "用開源引擎啟動經典遊戲（獨立視窗，需自備遊戲資料）";
    /** 排在 DOS 模擬器（1080）、BBS（1090）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1095;

    private ClassicGamesPanel panel;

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
        EngineInstaller installer = new EngineInstaller(EngineInstaller.defaultRoot(dataDir), Platform.current(),
                Net.SYSTEM, CommandRunner.SYSTEM);
        panel = new ClassicGamesPanel(dataDir, context.settings(), context::log, background(context),
                SaveRemote.from(context), installer, Net.SYSTEM, CommandRunner.SYSTEM, GameProcess.SYSTEM,
                GameRegistry.all());
        panel.relayServer(context::cloudServerUrl);
        return panel;
    }

    static ClassicGamesPanel.Background background(PluginContext context) {
        return new ClassicGamesPanel.Background() {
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
