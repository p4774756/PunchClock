package com.example.plugin.schedule;

import com.example.plugin.host.CoreServices;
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

/** #1924 截圖：每日與單次同時啟用、窄寬度、過期提示。只有帶 -Dshots.out=資料夾 時才輸出。 */
public class DualScheduleShotsTest {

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
                SlotOnceLayoutTest.Built b = layout.build(true);
                holder[0] = b;
                b.refs.workIn.enabledCheckBox.doClick();
                OnceSchedulePanel p = b.controller.oncePanelForTests();
                p.hourCombo.setSelectedIndex(18);
                p.minuteCombo.setSelectedIndex(30);
                b.controller.dateFieldForTests().setText("2090-01-03");
                p.enabledCheckBox.doClick();
                b.controller.refreshSlotCards();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });
        SlotOnceLayoutTest.Built b = holder[0];
        for (int[] size : new int[][] {{520, 1000}, {960, 1000}, {380, 1100}}) {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    b.tab.setSize(size[0], size[1]);
                    b.tab.doLayout();
                    BufferedImage img = WindowChrome.renderOffscreen(b.tab, size[0], size[1], ClassicBevel.FACE);
                    ImageIO.write(img, "png", out.resolve("dual-enabled-" + size[0] + ".png").toFile());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
        // 過期提示
        SwingUtilities.invokeAndWait(() -> {
            OnceSchedulePanel p = b.controller.oncePanelForTests();
            p.enabledCheckBox.doClick();
            b.controller.dateFieldForTests().setText("2089-12-31");
            b.controller.refreshSlotCards();
        });
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> {
            try {
                BufferedImage img = WindowChrome.renderOffscreen(b.tab, 520, 1000, ClassicBevel.FACE);
                ImageIO.write(img, "png", out.resolve("dual-once-hint-520.png").toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        b.scheduler.shutdown();
        CoreServices.resetForTests();
    }
}
