package com.example.plugin.builtin;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.aquarium.AquariumPanel;

import javax.swing.JComponent;
import java.util.function.Supplier;

/**
 * 內建外掛：像素水族箱（#1295）。純 Swing 2D，沒網路時是離線展示缸；
 * 啟用連線後與網頁版同一缸。分頁沒顯示時完全不繪製、不連網，也不彈窗或發聲。
 */
public final class PixelAquariumPlugin implements SysHelperPlugin {

    public static final String ID = "pixel-aquarium";
    public static final String TITLE = "像素水族箱";
    public static final String NAV_LABEL = "水族箱";
    public static final String TOOLTIP = "低調的像素魚缸；啟用連線後與網頁版共養同一缸";

    private final Supplier<String> serverUrl;
    private AquariumPanel panel;

    /** @param serverUrl 目前要連的伺服器網址；沒啟用連線時回傳 null。 */
    public PixelAquariumPlugin(Supplier<String> serverUrl) {
        this.serverUrl = serverUrl;
    }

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

    @Override
    public JComponent createPanel(PluginContext context) {
        panel = new AquariumPanel(serverUrl);
        return panel;
    }

    @Override
    public void onStop() {
        if (panel != null) {
            panel.dispose();
        }
    }
}
