package com.example.plugin.schedule;

import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * #1752 定時工作：槽位卡與紀錄（固定時鐘 2090-01-01 09:00、固定網址）。
 * 只有帶 {@code -Dvisual.out=資料夾} 時才輸出，跟 client/src/test/resources/visual-baseline/ 逐像素比對。
 */
public class ScheduleVisualShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void slots() throws Exception {
        Path out = outDir();
        SlotOnceLayoutTest layout = new SlotOnceLayoutTest();
        layout.tmp = tmp;
        edt(() -> {
            SlotOnceLayoutTest.Built b = layout.build(false);
            write(out, "schedule-slots.png", b.tab, 520, 800);
        });
    }

    static Path outDir() {
        String out = System.getProperty("visual.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        return Paths.get(out);
    }

    /** 固定在 target 底下（不用亂數暫存資料夾），畫面上若出現路徑也穩定。 */
    static Path freshDir(String name) throws Exception {
        Path dir = Paths.get("target", "visual-data", name).toAbsolutePath();
        if (Files.exists(dir)) {
            try (Stream<Path> walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        Files.createDirectories(dir);
        return dir;
    }

    static void write(Path out, String name, JComponent c, int w, int h) throws Exception {
        c.setSize(w, h);
        c.doLayout();
        BufferedImage img = WindowChrome.renderOffscreen(c, w, h, ClassicBevel.FACE);
        Files.createDirectories(out);
        ImageIO.write(img, "png", out.resolve(name).toFile());
    }

    interface EdtJob {
        void run() throws Exception;
    }

    static void edt(EdtJob job) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                job.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
