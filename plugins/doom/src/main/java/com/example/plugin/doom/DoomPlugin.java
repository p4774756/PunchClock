package com.example.plugin.doom;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;

/**
 * 選用外掛「毀滅戰士」：內嵌純 Java 經典 Doom 引擎（Mocha Doom），
 * 讓使用者直接載入本機／GOG 正版 WAD 並在 SysHelper 視窗內遊玩，無需安裝任何外部執行檔。
 * 純選用延伸模組，不打包任何版權遊戲素材，移除不影響主程式核心。
 */
public final class DoomPlugin implements SysHelperPlugin {

    public static final String ID = "doom";
    public static final String TITLE = "毀滅戰士";
    public static final String NAV_LABEL = "毀滅戰士";
    public static final String TOOLTIP = "內嵌純 Java 經典 Doom 引擎，載入正版 GOG / 本機 WAD 即可直接遊玩";
    /** 排在 BBS（1090）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1095;

    private DoomPanel panel;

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

    /** 用到外掛 API v5（dataDir、PluginSettings、PluginTheme）與 v4 StateColors。 */
    @Override
    public int apiVersion() {
        return 5;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        panel = new DoomPanel(context.settings(), context.dataDir(), context.theme(), context::log);
        context.addThemeListener(panel::applyTheme);
        return panel;
    }

    @Override
    public void onStop() {
        if (panel != null) {
            panel.shutdown();
            panel = null;
        }
    }
}
