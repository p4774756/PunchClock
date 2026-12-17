package com.example.plugin.schedule;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** #1929 截圖：星期勾選與跳過日期。只有帶 -Dshots.out=資料夾 時才輸出。 */
public class WeekdayShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void shots() throws Exception {
        String outProp = System.getProperty("shots.out");
        Assume.assumeTrue(outProp != null && !outProp.isBlank());
        Path out = Paths.get(outProp);
        Files.createDirectories(out);
        SlotOnceLayoutTest layout = new SlotOnceLayoutTest();
        layout.tmp = tmp;
        SlotOnceLayoutTest.Built[] holder = new SlotOnceLayoutTest.Built[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                holder[0] = layout.build(false);
                holder[0].refs.workIn.enabledCheckBox.doClick();
                holder[0].controller.refreshSlotCards();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> { });
        SlotOnceLayoutTest.Built b = holder[0];
        for (int[] size : new int[][] {{520, 1000}, {960, 1000}, {380, 1100}}) {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    for (int k = 0; k < 2; k++) {
                        b.tab.setSize(size[0], size[1]);
                        b.tab.doLayout();
                        WindowChrome.renderOffscreen(b.tab, size[0], size[1], ClassicBevel.FACE);
                    }
                    BufferedImage img = WindowChrome.renderOffscreen(b.tab, size[0], size[1], ClassicBevel.FACE);
                    ImageIO.write(img, "png", out.resolve("weekdays-" + size[0] + ".png").toFile());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < 5; i++) {
                b.controller.weekdayBoxForTests(i).doClick();
            }
            b.controller.refreshSlotCards();
        });
        for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> {
            try {
                BufferedImage img = WindowChrome.renderOffscreen(b.tab, 520, 1000, ClassicBevel.FACE);
                ImageIO.write(img, "png", out.resolve("weekdays-none-520.png").toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        b.scheduler.shutdown();
    }
}
