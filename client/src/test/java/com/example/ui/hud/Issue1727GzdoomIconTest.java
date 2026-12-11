package com.example.ui.hud;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** #1727 毀滅戰士（GZDoom）外掛在工具頁有自己的像素圖示（骷髏頭），不跟其他外掛撞圖；沒裝外掛時主程式照常。 */
public class Issue1727GzdoomIconTest {

    @Test
    public void gzdoomPluginGetsSkullIcon() {
        String icon = TabNavIcon.iconForPlugin("gzdoom", "plugin");
        assertEquals("skull", icon);
        assertEquals("外掛自己指定圖示時照用", "id-card", TabNavIcon.iconForPlugin("gzdoom", "id-card"));
        TabNavIcon skull = TabNavIcon.load(icon);
        assertTrue(skull.ready());
        assertTrue(TabNavIcon.loadActive(icon).ready());
        for (String other : new String[] {"plugin", "fish", "git-branch", "braces", "pdf-tag", "id-card", "acupoint",
                "candlestick", "dos-prompt", "terminal", "gamepad"}) {
            assertNotEquals(other, TabNavIcon.load(other).pixelDigest(), skull.pixelDigest());
        }
    }
}
