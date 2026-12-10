package com.example.ui.hud;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** #1668 GB 模擬器外掛在工具頁有自己的像素圖示（掌上遊戲機），不跟其他外掛撞圖。 */
public class Issue1668GbIconTest {

    @Test
    public void gbPluginGetsHandheldIcon() {
        String icon = TabNavIcon.iconForPlugin("gb", "plugin");
        assertEquals("handheld", icon);
        assertEquals("外掛自己指定圖示時照用", "id-card", TabNavIcon.iconForPlugin("gb", "id-card"));
        TabNavIcon handheld = TabNavIcon.load(icon);
        assertTrue(handheld.ready());
        assertTrue(TabNavIcon.loadActive(icon).ready());
        for (String other : new String[] {"plugin", "fish", "git-branch", "braces", "pdf-tag", "id-card", "acupoint",
                "candlestick", "dos-prompt", "terminal"}) {
            assertNotEquals(other, TabNavIcon.load(other).pixelDigest(), handheld.pixelDigest());
        }
    }
}
