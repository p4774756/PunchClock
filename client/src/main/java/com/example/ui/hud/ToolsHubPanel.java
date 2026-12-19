package com.example.ui.hud;

import com.example.ui.CandyTheme;
import com.example.ui.CompactShellPanels;
import com.example.ui.PluginSettingsPanel;
import com.example.ui.UiFonts;

import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.BorderLayout;
import java.awt.Color;

/**
 * 底部「工具」頁：拆成「我的工具」（已安裝外掛的卡片，可直接開啟、釘選）與「外掛管理」
 * （檢查更新、篩選、下載安裝、更新、移除）兩個子分頁，樣式與「設定」的子分頁一致。
 */
final class ToolsHubPanel extends JPanel {

    static final String MY_TOOLS_TITLE = "我的工具";
    static final String MANAGE_TITLE = "外掛管理";
    static final int MY_TOOLS_TAB = 0;
    static final int MANAGE_TAB = 1;

    private final ToolsLauncherPanel tools;
    private final JTabbedPane tabs = new JTabbedPane();
    private PluginSettingsPanel management;

    ToolsHubPanel(ToolsLauncherPanel tools) {
        super(new BorderLayout());
        this.tools = tools;
        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        tabs.setFont(UiFonts.chineseBold(13));
        tabs.setTabLayoutPolicy(JTabbedPane.WRAP_TAB_LAYOUT);
        tabs.setUI(new BasicTabbedPaneUI());
        tabs.setOpaque(false);
        tabs.setBackground(new Color(0, 0, 0, 0));
        tabs.setName("toolsSubTabs");
        tabs.addTab(MY_TOOLS_TITLE, CompactShellPanels.wrap(tools, true));
        tabs.setToolTipTextAt(MY_TOOLS_TAB, "已安裝的工具：點卡片開啟，右上角小圖釘可釘選到底部列");
        tools.setOnGoManage(this::showManage);
        add(tabs, BorderLayout.CENTER);
    }

    /** 把外掛管理清單放進「外掛管理」子分頁。 */
    void setManagement(PluginSettingsPanel panel) {
        if (panel == null || management == panel) {
            return;
        }
        management = panel;
        JPanel page = new JPanel(new BorderLayout());
        page.setOpaque(true);
        page.setBackground(CandyTheme.PANEL);
        page.setBorder(new EmptyBorder(10, 10, 10, 10));
        page.add(panel, BorderLayout.NORTH);
        if (tabs.getTabCount() > MANAGE_TAB) {
            tabs.setComponentAt(MANAGE_TAB, CompactShellPanels.wrap(page, true));
        } else {
            tabs.addTab(MANAGE_TITLE, CompactShellPanels.wrap(page, true));
        }
        tabs.setToolTipTextAt(MANAGE_TAB, "檢查更新、下載安裝、更新或移除外掛");
        panel.setUnifiedChangeListener(this::refreshManageTitle);
        refreshManageTitle();
    }

    /** 有可更新的外掛時，子分頁標題顯示數量，例如「外掛管理 (1)」。 */
    void refreshManageTitle() {
        if (tabs.getTabCount() <= MANAGE_TAB) {
            return;
        }
        int n = management == null ? 0 : management.pluginUpdateIds().size();
        String title = n > 0 ? MANAGE_TITLE + " (" + n + ")" : MANAGE_TITLE;
        if (!title.equals(tabs.getTitleAt(MANAGE_TAB))) {
            tabs.setTitleAt(MANAGE_TAB, title);
        }
    }

    void showMyTools() {
        tabs.setSelectedIndex(MY_TOOLS_TAB);
    }

    void showManage() {
        if (tabs.getTabCount() > MANAGE_TAB) {
            tabs.setSelectedIndex(MANAGE_TAB);
        }
    }

    JTabbedPane tabsForTests() {
        return tabs;
    }
}
