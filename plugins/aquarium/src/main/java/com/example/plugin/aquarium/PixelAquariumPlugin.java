package com.example.plugin.aquarium;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;

import javax.swing.JComponent;

/**
 * 外部外掛：像素水族箱（#1295，#1361 拆成獨立 jar）。純 Swing 2D，沒網路時是離線展示缸；
 * 啟用連線後與網頁版同一缸。分頁沒顯示時完全不繪製、不連網，也不彈窗或發聲。
 */
public final class PixelAquariumPlugin implements SysHelperPlugin {

    public static final String ID = "pixel-aquarium";
    public static final String TITLE = "像素水族箱";
    public static final String NAV_LABEL = "水族箱";
    public static final String TOOLTIP = "低調的像素魚缸；啟用連線後與網頁版共養同一缸";

    private AquariumPanel panel;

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
        return TabOrder.PIXEL_AQUARIUM;
    }

    /** 缸跟著分頁高度伸縮，下方餵食列固定貼底（#1407）。 */
    @Override
    public boolean fillsHeight() {
        return true;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        // 伺服器網址由主程式透過 PluginContext 提供；沒啟用連線時為 null。
        panel = new AquariumPanel(context::cloudServerUrl);
        return panel;
    }

    @Override
    public void onStop() {
        if (panel != null) {
            panel.dispose();
        }
    }
}
