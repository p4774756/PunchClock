package com.example.plugin.calculator;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 截圖：純四則運算計算機。只有帶 {@code -Dvisual.out=資料夾} 時才輸出，給人工檢查用。 */
public class CalculatorVisualShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static void shot(CalculatorPanel panel, int w, int h, Path file) throws Exception {
        panel.setSize(w, h);
        BufferedImage img = WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
        Files.createDirectories(file.getParent());
        ImageIO.write(img, "png", file.toFile());
    }

    @Test
    public void simpleCalculator() throws Exception {
        String o = System.getProperty("visual.out");
        Assume.assumeTrue(o != null && !o.isBlank());
        Path out = Paths.get(o);
        SwingUtilities.invokeAndWait(() -> {
            CalculatorPanel p = new CalculatorPanel(s -> { });
            for (String k : new String[]{"1", "2", "3", "4", "5", "6", ".", "7", "8", "+", "9", "8", "7", "6", "="}) {
                p.press(k);
            }
            try {
                shot(p, 720, 560, out.resolve("calculator-simple.png"));
                shot(p, 360, 520, out.resolve("calculator-simple-narrow.png"));
                CalculatorPanel e = new CalculatorPanel(s -> { });
                for (String k : new String[]{"5", "÷", "0", "="}) {
                    e.press(k);
                }
                shot(e, 360, 520, out.resolve("calculator-simple-error.png"));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }
}
