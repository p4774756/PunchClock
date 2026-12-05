package com.example.ui;

import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1450 App 主畫面仍顯示 SysHelper，不出現對外 PunchClock 名稱。 */
public class Issue1450HomeScreenshotTest {

    @Test
    public void windowTitleStaysSysHelperAndWritesHomeShot() throws Exception {
        String title = AppBranding.windowTitle("v4.4.24", "小貓");
        assertTrue(title, title.startsWith("SysHelper"));
        assertFalse(title, title.contains("PunchClock"));
        assertFalse(AppBranding.DISPLAY_NAME, AppBranding.DISPLAY_NAME.contains("打卡"));
        assertFalse(AppBranding.DISPLAY_NAME, AppBranding.DISPLAY_NAME.contains("PunchClock"));

        Path dir = shotDir();
        Files.createDirectories(dir);
        int barH = 28;
        BufferedImage body = WindowChrome.renderHomePreview(1100, 760);
        BufferedImage img = new BufferedImage(1100, 760 + barH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            ClassicBevel.fillTitleBar(g, 1100, barH);
            g.drawImage(AppBranding.titleBarIcon(), 6, 6, 16, 16, null);
            g.setFont(UiFonts.chineseBold(13));
            g.setColor(Color.WHITE);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(title, 28, (barH + fm.getAscent() - fm.getDescent()) / 2);
            g.drawImage(body, 0, barH, null);
        } finally {
            g.dispose();
        }
        assertTrue(ImageIO.write(img, "png", dir.resolve("app-home.png").toFile()));
        assertTrue(Files.size(dir.resolve("app-home.png")) > 2000);
    }

    private static Path shotDir() {
        String ov = System.getProperty("issue1450.shots");
        if (ov != null && !ov.isEmpty()) {
            return Paths.get(ov);
        }
        Path extra = Paths.get("/workspace/batch3/shots/1450");
        return Files.isDirectory(extra.getParent()) ? extra : Paths.get("target", "shots-1450");
    }
}
