package com.example.ui.hud;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1368 首頁插圖改由伺服器圖庫提供；主程式只保留 id／名稱與手調的泡泡位置。 */
public class HomeIllustrationTest {

    @Test
    public void builtInIdsKeepHandTunedBubbleAnchors() {
        assertEquals(4, HomeIllustration.builtIns().size());
        for (HomeIllustration ill : HomeIllustration.builtIns()) {
            assertTrue(ill.id(), HomeBubbleAnchor.hasSpecForId(ill.id()));
        }
    }

    @Test
    public void fromIdFallsBackToDefaultForRemovedOrUnknown() {
        assertSame(HomeIllustration.STAGE_WINE_R24, HomeIllustration.fromId("r2-4"));
        for (String removed : new String[] {"b", "d", "f", "day", "", null}) {
            assertSame(HomeIllustration.DEFAULT, HomeIllustration.fromId(removed));
        }
    }

    @Test
    public void ofReusesKnownAndCreatesServerOnes() {
        assertSame(HomeIllustration.CHEER_RED_H, HomeIllustration.of("h", null));
        HomeIllustration fresh = HomeIllustration.of("new-1", "新插圖");
        assertEquals("new-1", fresh.id());
        assertEquals("新插圖", fresh.label());
        assertEquals(HomeIllustration.of("new-1", "x"), fresh);
    }

    @Test
    public void coreJarNoLongerBundlesIllustrations() {
        for (String path : new String[] {
                "/hud/anime/home-h.jpg", "/hud/anime/home-r2-2.jpg", "/hud/anime/hero-sheet.png",
                "/hud/baby/seated.png", "/hud/home/home-body.png"}) {
            assertNull(path, HomeIllustrationTest.class.getResource(path));
        }
    }
}
