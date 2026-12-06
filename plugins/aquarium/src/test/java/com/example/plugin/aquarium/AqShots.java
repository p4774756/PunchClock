package com.example.plugin.aquarium;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 截圖小工具：只有帶 -Daq.shots=目錄 時才寫檔（CI 不寫）。 */
final class AqShots {

    private AqShots() {
    }

    /** 回傳 {aq.shots}/{issue}；沒設定時回 null。 */
    static Path dir(String issue) {
        String base = System.getProperty("aq.shots");
        if (base == null || base.isBlank()) {
            return null;
        }
        Path d = Paths.get(base, issue);
        try {
            Files.createDirectories(d);
        } catch (Exception e) {
            return null;
        }
        return d;
    }

    static void write(Path dir, String name, BufferedImage img) {
        if (dir == null || img == null) {
            return;
        }
        try {
            ImageIO.write(img, "png", dir.resolve(name).toFile());
        } catch (Exception ignored) {
            // 截圖失敗不影響測試
        }
    }

    static BufferedImage paintPanel(AquariumPanel p) {
        int w = Math.max(1, p.getWidth());
        int h = Math.max(1, p.getHeight());
        p.validate();
        p.doLayout();
        p.fitCanvas();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        p.paint(img.getGraphics());
        return img;
    }

    static AquariumPanel panel(int w, int h, java.util.prefs.Preferences prefs) {
        AquariumPanel p = new AquariumPanel(() -> null, prefs);
        p.addNotify();
        p.setSize(w, h);
        p.validate();
        p.doLayout();
        p.fitCanvas();
        return p;
    }
}
