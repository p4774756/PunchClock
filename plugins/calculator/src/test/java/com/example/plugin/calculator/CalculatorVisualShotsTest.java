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

/** #1792 截圖：標準（展開歷史並選一列）與程式模式。只有帶 {@code -Dvisual.out=資料夾} 時才輸出，給人工檢查用。 */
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
    public void standardWithHistoryAndProgrammer() throws Exception {
        String o = System.getProperty("visual.out");
        Assume.assumeTrue(o != null && !o.isBlank());
        Path out = Paths.get(o);
        SwingUtilities.invokeAndWait(() -> {
            CalculatorPanel p = new CalculatorPanel(s -> { });
            for (String k : new String[]{"0", ".", "1", "+", "0", ".", "2", "=", "C",
                    "(", "1", "2", "+", "3", ".", "5", ")", "×", "2", "=", "C",
                    "1", "÷", "3", "=", "C", "9", "√", "=", "C", "1", "2", "3", "4", "5", "6", "×", "7", "8", "9", "=", "M+",
                    "C", "1", "2", "0", "0", "+", "1", "5", "%"}) {
                p.press(k);
            }
            p.setHistoryVisible(true);
            p.selectHistory(2);
            p.press("+");
            p.selectHistory(2);
            try {
                shot(p, 380, 680, out.resolve("standard-history.png"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        SwingUtilities.invokeAndWait(() -> {
            CalculatorPanel p = new CalculatorPanel(s -> { });
            p.setMode(CalculatorPanel.Mode.PROGRAMMER);
            for (String k : new String[]{"2", "5", "5", "XOR", "1", "7", "0", "="}) {
                p.press(k);
            }
            p.setProgrammerBase(16);
            p.press("NOT");
            try {
                shot(p, 380, 520, out.resolve("programmer.png"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
