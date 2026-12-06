package com.example.plugin.acupoints;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;

import javax.swing.JComponent;

/** #1462 外掛：穴位查找。依講義 12 區或十四經查穴位在人形圖上的大致位置與取穴方式，完全離線。 */
public final class AcupointsPlugin implements SysHelperPlugin {

    public static final String ID = "acupoints";
    public static final String TITLE = "穴位查找";
    public static final String NAV_LABEL = "穴位";
    public static final String TOOLTIP = "依部位或經絡查穴位的大致位置與取穴方式（離線）";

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
        return TabOrder.ACUPOINTS;
    }

    @Override
    public boolean fillsHeight() {
        return true;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        return new AcupointsPanel(AcupointData.load());
    }
}
