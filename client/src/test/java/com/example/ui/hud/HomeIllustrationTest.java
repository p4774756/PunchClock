package com.example.ui.hud;

import org.junit.Test;

import javax.imageio.ImageIO;
import java.io.InputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class HomeIllustrationTest {

    @Test
    public void fromId_defaultsToCherryParkD() {
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId(null));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId(""));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId("unknown"));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId("b"));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId("c"));
        assertEquals(HomeIllustration.CHERRY_PARK_D, HomeIllustration.fromId("d"));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId("e"));
        assertEquals(HomeIllustration.OVERTIME_F, HomeIllustration.fromId("f"));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromId("g"));
        assertEquals(HomeIllustration.CHEER_RED_H, HomeIllustration.fromId("h"));
    }

    @Test
    public void nextCyclesInOrder() {
        assertEquals(HomeIllustration.OVERTIME_F, HomeIllustration.CHERRY_PARK_D.next());
        assertEquals(HomeIllustration.CHEER_RED_H, HomeIllustration.OVERTIME_F.next());
        assertEquals(HomeIllustration.CHERRY_PARK_D, HomeIllustration.CHEER_RED_H.next());
    }

    @Test
    public void fromLabel_mapsAllOptions() {
        assertEquals(HomeIllustration.CHERRY_PARK_D, HomeIllustration.fromLabel("櫻花公園"));
        assertEquals(HomeIllustration.OVERTIME_F, HomeIllustration.fromLabel("加班夜景"));
        assertEquals(HomeIllustration.CHEER_RED_H, HomeIllustration.fromLabel("加油女孩（紅衣）"));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromLabel("夜晚房間"));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromLabel("頂樓泳池"));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromLabel("台灣夜市"));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromLabel("加油女孩（紫衣）"));
        assertEquals(HomeIllustration.DEFAULT, HomeIllustration.fromLabel("bad"));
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
    public void sceneIllustrationsSkipTopPaddingBand() throws Exception {
        int[][] shells = {{380, 520}, {417, 644}};
        HomeIllustration[] scenes = {
                HomeIllustration.CHERRY_PARK_D,
                HomeIllustration.OVERTIME_F,
        };
        assertEquals(0, HomeBubbleAnchor.sourceTopCropPx(HomeIllustration.CHEER_RED_H, 1152));
        for (HomeIllustration illustration : scenes) {
            try (InputStream in = HomeIllustrationTest.class.getResourceAsStream(illustration.resourcePath())) {
                var img = ImageIO.read(in);
                int imgW = img.getWidth();
                int imgH = img.getHeight();
                int crop = HomeBubbleAnchor.sourceTopCropPx(illustration, imgH);
                assertEquals(illustration.id() + " crop", 288, crop);
                for (int[] shell : shells) {
                    int panelH = shell[1] - ShellDimensions.TAB_BAR_HEIGHT;
                    int panelW = shell[0];
                    java.awt.Rectangle draw = HomeBubbleAnchor.imageDrawRect(
                            panelW, panelH, imgW, imgH, crop);
                    assertTrue(draw.width >= panelW);
                    assertTrue(draw.height >= panelH);
                    double scale = draw.width / (double) imgW;
                    int visibleTopSrcY = (int) Math.round((-draw.y) / scale) + crop;
                    assertTrue(illustration.id() + " @" + shell[0] + "x" + shell[1], visibleTopSrcY >= crop);
                }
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
        shell.setHomeIllustration(HomeIllustration.CHERRY_PARK_D);
        assertEquals(HomeIllustration.CHERRY_PARK_D, shell.homeIllustrationForTests());
        assertNotNull(AnimeShell.renderShellPreview(380, 520, false));
        shell.setHomeIllustration(HomeIllustration.OVERTIME_F);
        assertEquals(HomeIllustration.OVERTIME_F, shell.homeIllustrationForTests());
        assertNotNull(AnimeShell.renderShellPreview(340, 440, false));
        shell.setHomeIllustration(HomeIllustration.CHEER_RED_H);
        assertEquals(HomeIllustration.CHEER_RED_H, shell.homeIllustrationForTests());
        assertNotNull(AnimeShell.renderShellPreview(380, 520, false));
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
