package com.example.plugin.dosbox;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;

/**
 * 選用外掛「經典 DOS」：內嵌純 Java jDOSBox 0.74.31 模擬器，
 * 讓使用者載入 GOG／本機正版 DOS 遊戲資料夾並在 SysHelper 分頁內直接遊玩，免裝任何外部模擬器。
 * 純選用延伸模組，不打包任何版權遊戲素材，移除不影響主程式核心。
 */
public final class DosboxPlugin implements SysHelperPlugin {

    public static final String ID = "dosbox";
    public static final String TITLE = "經典 DOS";
    public static final String NAV_LABEL = "經典 DOS";
    public static final String TOOLTIP = "內嵌純 Java DOS 模擬器，載入正版 GOG / 本機 DOS 遊戲資料夾即可直接遊玩";
    /** 排在毀滅戰士（1095）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1096;

    private DosboxPanel panel;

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

    @Override
    public int apiVersion() {
        return 5;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        panel = new DosboxPanel(context.settings(), context.dataDir(), context.theme(), context::log);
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
