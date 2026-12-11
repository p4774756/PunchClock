package com.example.plugin.diablo1;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 選用外掛「暗黑破壞神 1」（#1736）：從「經典遊戲」抽離出來的 DevilutionX 獨立啟動器，遊戲開在獨立原生視窗。
 * 外掛不帶任何引擎或遊戲資料（引擎第一次使用時從官方 GitHub Release 下載，可隨時取消）；預設靜音、視窗化，
 * 不跳窗、不搶焦點、不出聲。可單獨安裝／停用／移除，不影響主程式與其他遊戲外掛。
 */
public final class Diablo1Plugin implements SysHelperPlugin {

    public static final String ID = "diablo1";
    public static final String TITLE = "暗黑破壞神 1";
    public static final String TOOLTIP = "用開源引擎 DevilutionX 啟動暗黑破壞神 1（獨立視窗，可用免費試玩版資料）";
    /** 排在 BBS（1090）、經典遊戲（1095）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1096;
    /** 底部分頁列沿用遊戲手把圖示。 */
    static final String NAV_ICON = "gamepad";

    private Diablo1Panel panel;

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
    public String navIconId() {
        return NAV_ICON;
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
        panel = new Diablo1Panel(dataDir, context.settings(), context::log, background(context),
                SaveRemote.from(context), installer, Net.SYSTEM, CommandRunner.SYSTEM, GameProcess.SYSTEM,
                GameRegistry.all());
        return panel;
    }

    static Diablo1Panel.Background background(PluginContext context) {
        return new Diablo1Panel.Background() {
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
