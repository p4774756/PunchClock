package com.example.ui.hud;

import com.example.ui.UiTheme;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 首頁對話泡泡在 BBS 深黑與經典灰底都要高對比（BBS 深黑曾是淺白底配淺白字，幾乎看不見）。 */
public class HomeBubbleThemeContrastTest {

    private static double lum(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(Color a, Color b) {
        double la = lum(a);
        double lb = lum(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    @Test
    public void bubbleTextHasHighContrastOnPanelInBothThemes() {
        for (boolean bbs : new boolean[] {true, false}) {
            Color panel = HomeBoard.panelColor(bbs);
            Color ink = HomeBoard.inkColor(bbs);
            assertTrue("bbs=" + bbs + " ratio=" + contrast(panel, ink), contrast(panel, ink) >= 10.0);
        }
    }

    @Test
    public void bbsBubbleIsDarkWithCyanEdge() {
        Color panel = HomeBoard.panelColor(true);
        assertTrue("BBS 泡泡底色要深", lum(panel) < 0.02);
        assertTrue("BBS 泡泡文字要亮", lum(HomeBoard.inkColor(true)) > 0.8);
        assertEquals(UiTheme.BBS_CYAN, HomeBoard.edgeColor(true));
        assertTrue("框線對深底要看得到", contrast(panel, HomeBoard.edgeColor(true)) >= 7.0);
        // 經典灰底維持淺底深字
        assertTrue(lum(HomeBoard.panelColor(false)) > 0.8);
        assertTrue(lum(HomeBoard.inkColor(false)) < 0.05);
    }

    @Test
    public void paintedBubbleMatchesCurrentTheme() {
        boolean bbs = UiTheme.bbs();
        Rectangle stage = new Rectangle(0, 0, 400, 220);
        BufferedImage buf = new BufferedImage(stage.width, stage.height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = buf.createGraphics();
        Rectangle box;
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            // 用跟淺色泡泡同色的淺底當背景，驗證 BBS 泡泡自己有深底，不靠背景襯托
            g.setColor(new Color(236, 236, 230));
            g.fillRect(0, 0, stage.width, stage.height);
            HomeBoard board = new HomeBoard();
            board.layout(stage);
            board.setReducedMotion(true);
            board.setIllustrationContext(HomeIllustration.DEFAULT, 800, 1067, new Rectangle());
            board.setBubble(new HomeBubbleFormat.BubbleLine("我一直都在這裡喔。", false));
            board.paint(g, 0);
            box = board.bubbleBoxForTests();
        } finally {
            g.dispose();
        }
        assertTrue(box.width > 40);
        // 泡泡內側（避開文字與邊框）取樣：與目前主題的底色相近
        Color corner = new Color(buf.getRGB(box.x + 8, box.y + 6));
        Color expect = HomeBoard.panelColor(bbs);
        assertTrue("corner=" + corner + " expect=" + expect,
                Math.abs(corner.getRed() - expect.getRed()) < 30 && Math.abs(corner.getGreen() - expect.getGreen()) < 30);
        // 泡泡裡一定有跟底色高對比的文字像素
        int strong = 0;
        for (int y = box.y + 3; y < box.y + box.height - 3; y++) {
            for (int x = box.x + 6; x < box.x + box.width - 6; x++) {
                if (contrast(new Color(buf.getRGB(x, y)), expect) >= 7.0) {
                    strong++;
                }
            }
        }
        assertTrue("text pixels=" + strong, strong > 40);
    }

    /** 截圖：BBS 深黑首頁左上角對話泡泡。只在設定 -Dpc.bubble.shot=檔名 時輸出。 */
    @Test
    public void homeBubbleShot() throws Exception {
        String out = System.getProperty("pc.bubble.shot");
        Assume.assumeTrue(out != null && !out.isBlank());
        Path seedDir = Paths.get("../server/src/main/resources/illustration-seed");
        Path dir = Files.createTempDirectory("pc-bubble-shot");
        File[] seeds = seedDir.toFile().listFiles((d, n) -> n.endsWith(".jpg"));
        Assume.assumeTrue(seeds != null && seeds.length > 0);
        java.util.Arrays.sort(seeds);
        Files.copy(seeds[0].toPath(), dir.resolve("s0-" + seeds[0].getName()));
        var lib = HomeIllustrationTestLibs.from(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                AnimeShell shell = new AnimeShell(null, new JTabbedPane());
                shell.setSize(409, 650);
                shell.showHome();
                shell.configureHomeIllustrations(lib, false);
                shell.awaitHomeAlbumForTests();
                shell.doLayout();
                shell.showHomeBubbleImmediatelyForTests("我一直都在這裡喔。");
                BufferedImage img = shell.paintHomeFrameForTests();
                assertTrue(shell.homeBubbleBoxForTests().width > 40);
                ImageIO.write(img, "png", new File(out));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
