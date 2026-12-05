package com.example.ui.hud;

import org.junit.Test;

import javax.imageio.ImageIO;
import java.io.InputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class HomeIllustrationTest {

    @Test
    public void fromId_defaultsToCheerRedH() {
        assertEquals(HomeIllustration.CHEER_RED_H, HomeIllustration.DEFAULT);
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId(null));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId(""));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId("unknown"));
        // 已移除的動漫風 d（櫻花公園）、f（加班夜景）與更舊的 id 一律落到 h
        for (String removed : new String[] {"b", "c", "d", "e", "f", "g"}) {
            assertEquals(removed, HomeIllustration.DEFAULT, HomeIllustration.fromId(removed));
        }
        assertEquals(HomeIllustration.CHEER_RED_H, HomeIllustration.fromId("h"));
        assertEquals(HomeIllustration.STAGE_GREEN_R22, HomeIllustration.fromId("r2-2"));
        assertEquals(HomeIllustration.STAGE_WINE_R24, HomeIllustration.fromId("r2-4"));
        assertEquals(HomeIllustration.STAGE_MINT_R44, HomeIllustration.fromId("r4-4"));
    }

    @Test
    public void onlyFourPhotoIllustrationsRemain() {
        assertEquals(4, HomeIllustration.values().length);
        for (HomeIllustration illustration : HomeIllustration.values()) {
            assertFalse(illustration.id().equals("d") || illustration.id().equals("f"));
        }
        assertNull(HomeIllustrationTest.class.getResource("/hud/anime/home-d.jpg"));
        assertNull(HomeIllustrationTest.class.getResource("/hud/anime/home-f.jpg"));
    }

    @Test
    public void nextCyclesInOrder() {
        assertEquals(HomeIllustration.STAGE_GREEN_R22, HomeIllustration.CHEER_RED_H.next());
        assertEquals(HomeIllustration.STAGE_WINE_R24, HomeIllustration.STAGE_GREEN_R22.next());
        assertEquals(HomeIllustration.STAGE_MINT_R44, HomeIllustration.STAGE_WINE_R24.next());
        assertEquals(HomeIllustration.CHEER_RED_H, HomeIllustration.STAGE_MINT_R44.next());
    }

    @Test
    public void fromLabel_mapsAllOptions() {
        for (HomeIllustration illustration : HomeIllustration.values()) {
            assertEquals(illustration, HomeIllustration.fromLabel(illustration.label()));
        }
        assertEquals(HomeIllustration.CHEER_RED_H, HomeIllustration.fromLabel("加油女孩（紅衣）"));
        // 已移除的選項（含櫻花公園、加班夜景）落回預設
        for (String removed : new String[] {"櫻花公園", "加班夜景", "夜晚房間", "頂樓泳池", "台灣夜市", "加油女孩（紫衣）", "bad"}) {
            assertEquals(removed, HomeIllustration.DEFAULT, HomeIllustration.fromLabel(removed));
        }
    }

    @Test
    public void resourcePathsFollowId() {
        for (HomeIllustration illustration : HomeIllustration.values()) {
            assertEquals(
                    "/hud/anime/home-" + illustration.id() + ".jpg",
                    illustration.resourcePath());
        }
    }

    @Test
    public void coverFillsIllustrationPanelWithoutTopGaps() throws Exception {
        int[][] shells = {
                {ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT},
                {417, 644},
        };
        for (HomeIllustration illustration : HomeIllustration.values()) {
            try (InputStream in = HomeIllustrationTest.class.getResourceAsStream(illustration.resourcePath())) {
                assertNotNull(in);
                var img = ImageIO.read(in);
                int imgW = img.getWidth();
                int imgH = img.getHeight();
                for (int[] shell : shells) {
                    int panelH = shell[1] - ShellDimensions.TAB_BAR_HEIGHT;
                    int panelW = shell[0];
                    int crop = HomeBubbleAnchor.sourceTopCropPx(illustration, imgH);
                    java.awt.Rectangle draw = HomeBubbleAnchor.imageDrawRect(
                            panelW, panelH, imgW, imgH, crop);
                    assertTrue(draw.width >= panelW);
                    assertTrue(draw.height >= panelH);
                    assertTrue("top gap", draw.y <= 0);
                    assertTrue("bottom gap", draw.y + draw.height >= panelH);
                    assertTrue("left gap", draw.x <= 0);
                    assertTrue("right gap", draw.x + draw.width >= panelW);
                }
            }
        }
    }

    @Test
    public void photoIllustrationsAreNotCropped() throws Exception {
        for (HomeIllustration illustration : HomeIllustration.values()) {
            assertEquals(illustration.id(), 0, HomeBubbleAnchor.sourceTopCropPx(illustration, 1152));
            try (InputStream in = HomeIllustrationTest.class.getResourceAsStream(illustration.resourcePath())) {
                var img = ImageIO.read(in);
                assertEquals(illustration.id(), 864, img.getWidth());
                assertEquals(illustration.id(), 1152, img.getHeight());
            }
        }
    }

    @Test
    public void allResourceFilesLoad() throws Exception {
        for (HomeIllustration illustration : HomeIllustration.values()) {
            try (InputStream in = HomeIllustrationTest.class.getResourceAsStream(illustration.resourcePath())) {
                assertNotNull(illustration.id() + " resource missing", in);
                assertNotNull(illustration.id(), ImageIO.read(in));
            }
        }
    }

    @Test
    public void resourcesLoadForRemainingIllustrations() {
        AnimeShell shell = new AnimeShell(null, new javax.swing.JTabbedPane());
        for (HomeIllustration illustration : HomeIllustration.values()) {
            shell.setHomeIllustration(illustration);
            assertEquals(illustration, shell.homeIllustrationForTests());
            assertNotNull(AnimeShell.renderShellPreview(380, 520, false));
        }
    }

    @Test
    public void swapIllustrationButtonVisibleOnHome() {
        AnimeShell shell = new AnimeShell(null, new javax.swing.JTabbedPane());
        shell.setSize(380, 520);
        shell.showHome();
        shell.doLayout();
        assertEquals("換圖", shell.swapIllustrationButtonForTests().getText());
        assertTrue(shell.swapIllustrationButtonForTests().isVisible());
        shell.openTab(0);
        assertFalse(shell.swapIllustrationButtonForTests().isVisible());
    }

    @Test
    public void constructorDoesNotDecodeEveryIllustration() {
        AnimeShell shell = new AnimeShell(null, new javax.swing.JTabbedPane());
        assertEquals(0, shell.loadedHomeIllustrationCountForTests());
    }

}
