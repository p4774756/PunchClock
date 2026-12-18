package com.example.plugin.openrct2;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 選用外掛「OpenRCT2 管理器」：管理本機 OpenRCT2 執行環境、RCT2 素材路徑、
 * 樂園存檔（{@code .park}／{@code .sv6}）與 JS 插件（{@code .js}）。
 * 純選用延伸模組，不打包任何版權素材或執行檔，移除不影響主程式核心。
 */
public final class OpenRct2Plugin implements SysHelperPlugin {

    public static final String ID = "openrct2";
    public static final String TITLE = "OpenRCT2 管理器";
    public static final String NAV_LABEL = "OpenRCT2";
    public static final String TOOLTIP = "管理本機 OpenRCT2 執行檔、RCT2 素材路徑、樂園存檔與 JS 插件";
    /** 排在 BBS（1090）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1095;

    private OpenRct2Panel panel;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return TITLE;
    }

    @Override
    public String navLabel() {
        return NAV_LABEL;
    }

    @Override
    public String navIconId() {
        return "gamepad";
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

    /** 用到外掛 API v5（外掛設定、背景工作、主題色彩）。 */
    @Override
    public int apiVersion() {
        return 5;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        OpenRct2Panel.Background bg = new OpenRct2Panel.Background() {
            @Override
            public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
                context.runInBackground(work, onDone, onError);
            }
        };
        panel = new OpenRct2Panel(context.settings(), context.theme(), context::log, bg);
        context.addThemeListener(panel::applyTheme);
        return panel;
    }

    @Override
    public void onStop() {
        panel = null;
    }
}
