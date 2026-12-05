package com.example.plugin.formatter;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.formatter.FormatterPanel;

import javax.swing.JComponent;

/** 內建外掛：離線 JSON / SQL 格式化工具（#1288），公司資料不必貼到線上網站。 */
public final class FormatterPlugin implements SysHelperPlugin {

    public static final String ID = "json-sql-formatter";
    public static final String TITLE = "JSON/SQL 格式化";
    public static final String NAV_LABEL = "格式化";
    public static final String TOOLTIP = "離線 JSON／SQL 排版、壓縮、跳脫與語法檢查，內容不會離開這台電腦";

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
        return TabOrder.FORMATTER;
    }

    @Override
    public boolean fillsHeight() {
        return true;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        return new FormatterPanel();
    }
}
