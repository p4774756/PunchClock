package com.example.plugin.calculator;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;

/** 獨立工具外掛：計算機（純四則運算，#1792）。完全離線。 */
public final class CalculatorPlugin implements SysHelperPlugin {

    public static final String ID = "calculator";
    public static final String TITLE = "計算機";
    public static final String NAV_LABEL = "計算機";
    public static final String TOOLTIP = "簡單的四則運算計算機：高精度十進位、鍵盤直接打、一鍵複製，完全離線";
    /** 排在內建工具（穴位查找 1050）之後、第三方外掛（2000）之前。 */
    public static final int TAB_ORDER = 1060;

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

    @Override
    public JComponent createPanel(PluginContext context) {
        return new CalculatorPanel(CalculatorPanel.systemClipboard());
    }
}
