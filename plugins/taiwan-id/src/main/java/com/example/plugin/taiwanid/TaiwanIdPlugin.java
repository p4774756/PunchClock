package com.example.plugin.taiwanid;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.taiwanid.TaiwanIdPanel;

import javax.swing.JComponent;

/** 內建外掛：臺灣身分證字號產生與驗碼（僅供開發測試）。 */
public final class TaiwanIdPlugin implements SysHelperPlugin {

    public static final String ID = "taiwan-id";
    public static final String TITLE = "身分證產生器";
    public static final String NAV_LABEL = "身分證";
    public static final String TOOLTIP = "產生與驗證臺灣身分證字號（僅供開發測試）";
    public static final String NAV_ICON = "id-card";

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
        return NAV_ICON;
    }

    @Override
    public String tooltip() {
        return TOOLTIP;
    }

    @Override
    public int tabOrder() {
        return TabOrder.TAIWAN_ID;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        return new TaiwanIdPanel();
    }
}
