package com.example.plugin.aquarium;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** 使用者看得到的文案保持中性，不再提已下線的網頁水族館。 */
public class AquariumWordingTest {

    @Test
    public void visibleCopyDoesNotMentionTheOldWebsiteTank() {
        assertFalse(PixelAquariumPlugin.TOOLTIP.contains("網頁"));
        assertFalse(AquariumPanel.OFFLINE_TEXT.contains("網頁"));
        assertEquals("低調的像素魚缸；啟用連線後與大家共養同一缸", PixelAquariumPlugin.TOOLTIP);
        assertEquals("離線展示缸（啟用連線後與大家同缸）", AquariumPanel.OFFLINE_TEXT);
    }
}
