package com.example.plugin.schedule;

import com.example.ui.ClassicBevel;
import com.example.ui.NightTheme;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * #1917 截圖：單次模式日期旁的「今天」按鈕，以及按下後日期變成今天。
 * 只有帶 {@code -Dverify.out=資料夾} 時才輸出（離屏繪製，不開視窗、不搶焦點）。
 */
public class TodayButtonShotsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void shots() throws Exception {
        String out = System.getProperty("verify.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        Path dir = Paths.get(out);
        Files.createDirectories(dir);
        SlotOnceLayoutTest layout = new SlotOnceLayoutTest();
        layout.tmp = tmp;
        SlotOnceLayoutTest.Built[] holder = new SlotOnceLayoutTest.Built[1];
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            try {
                holder[0] = layout.build(true);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        SlotOnceLayoutTest.Built b = holder[0];
        for (int width : new int[] {960, 520}) {
            write(dir, "today-01-once-before-" + width + ".png", b, width, false);
            write(dir, "today-01-once-before-" + width + "-crop.png", b, width, true);
        }
        SwingUtilities.invokeAndWait(() -> b.controller.todayButtonForTests().doClick());
        for (int width : new int[] {960, 520}) {
            write(dir, "today-02-once-after-click-" + width + ".png", b, width, false);
            write(dir, "today-02-once-after-click-" + width + "-crop.png", b, width, true);
        }
        SwingUtilities.invokeAndWait(() -> b.scheduler.shutdown());
    }

    private static void write(Path dir, String name, SlotOnceLayoutTest.Built b, int w, boolean crop) throws Exception {
        BufferedImage[] img = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            b.tab.doLayout();
            BufferedImage full = WindowChrome.renderOffscreen(b.tab, w, 800, ClassicBevel.FACE);
            full = WindowChrome.renderOffscreen(b.tab, w, 800, ClassicBevel.FACE);
            if (crop) {
                Component mode = b.controller.oncePanelForTests().hourCombo;
                Rectangle m = SwingUtilities.convertRectangle(mode.getParent(), mode.getBounds(), b.tab);
                Component today = b.controller.todayButtonForTests();
                Rectangle t = SwingUtilities.convertRectangle(today.getParent(), today.getBounds(), b.tab);
                int x = Math.max(0, m.x - 50);
                int y = Math.max(0, m.y - 60);
                int right = Math.min(w, t.x + t.width + 30);
                int bottom = Math.min(800, t.y + t.height + 110);
                full = full.getSubimage(x, y, right - x, bottom - y);
            }
            img[0] = full;
        });
        ImageIO.write(img[0], "png", dir.resolve(name).toFile());
    }
}
