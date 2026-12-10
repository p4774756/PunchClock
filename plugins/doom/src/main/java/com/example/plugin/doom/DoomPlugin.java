package com.example.plugin.doom;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;

/**
 * 選用外掛「Doom」（#1644）：純 Java 的 Mocha Doom 引擎畫在分頁裡。
 * 不附遊戲素材（自選本機 WAD 或下載 Freedoom），預設靜音，不跳窗、不搶焦點；
 * 切到別的分頁或視窗失焦就暫停，結束時釋放引擎與所有執行緒。
 */
public final class DoomPlugin implements SysHelperPlugin {

    public static final String ID = "doom";
    public static final String TITLE = "Doom";
    public static final String NAV_LABEL = "Doom";
    public static final String TOOLTIP = "純 Java 版 Doom（預設靜音，可用 Freedoom 或自己的 WAD）";
    /** 排在行情（1060）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1070;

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

    /** 用到外掛 API v5（外掛資料夾與設定，#1581）。 */
    @Override
    public int apiVersion() {
        return 5;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        panel = new DoomPanel(context.dataDir(), context.settings(), context::log, SaveRemote.from(context), null);
        return panel;
    }

    @Override
    public void onStop() {
        if (panel != null) {
            panel.shutdown();
        }
    }
}
