package com.example.plugin.gittools;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.gittools.GitPanel;

import javax.swing.JComponent;

/** 內建外掛：Git 快捷與 Patch 工具（#1279、#1432），只呼叫本機 git CLI。 */
public final class GitToolsPlugin implements SysHelperPlugin {

    public static final String ID = "git-tools";
    public static final String TITLE = "Git 快捷與 Patch";
    public static final String NAV_LABEL = "Git";
    public static final String TOOLTIP = "查看多個本機 Git 專案的分支、變更差異與歷史線圖，勾選檔案 commit、push，切換分支、fetch／pull，patch 匯出套用，以及執行 Maven 指令";

    private GitPanel panel;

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
        return TabOrder.GIT_TOOLS;
    }

    @Override
    public boolean fillsHeight() {
        return true;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        panel = new GitPanel();
        return panel;
    }

    @Override
    public void onStop() {
        if (panel != null) {
            panel.stop();
        }
    }
}
