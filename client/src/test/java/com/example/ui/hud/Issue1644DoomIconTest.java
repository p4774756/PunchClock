package com.example.ui.hud;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1644 Doom 外掛在工具頁有自己的像素圖示（遊戲手把），不跟其他外掛撞圖。 */
public class Issue1644DoomIconTest {

    @Test
    public void doomPluginGetsGamepadIcon() {
        assertEquals("gamepad", TabNavIcon.iconForPlugin("doom", "plugin"));
        assertTrue(TabNavIcon.load("gamepad").ready());
        assertTrue(TabNavIcon.loadActive("gamepad").ready());
        Set<Integer> digests = new HashSet<>();
        for (String id : new String[] {"gamepad", "fish", "git-branch", "braces", "pdf-tag", "id-card", "acupoint", "candlestick", "plugin"}) {
            digests.add(TabNavIcon.load(id).pixelDigest());
        }
        assertEquals(9, digests.size());
    }
}
