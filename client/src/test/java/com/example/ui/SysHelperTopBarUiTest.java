package com.example.ui;

import org.junit.Test;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicButtonUI;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** 主視窗標題列貼齊外框、一般／外掛膠囊按鈕改為方角。 */
public class SysHelperTopBarUiTest {

    @Test
    public void titleBarFillReachesTheWindowFrame() throws Exception {
        assumeFalse("needs a display (xvfb)", GraphicsEnvironment.isHeadless());
        JFrame[] holder = new JFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            JFrame frame = new JFrame();
            WindowChrome.install(frame, "SysHelper · 測試 v0", null,
                    new Font(Font.SANS_SERIF, Font.BOLD, 13), new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            frame.setSize(640, 480);
            frame.addNotify();
            holder[0] = frame;
        });
        try {
            BufferedImage[] img = new BufferedImage[1];
            SwingUtilities.invokeAndWait(() -> {
                Container pane = holder[0].getContentPane();
                pane.setSize(640, 480);
                pane.doLayout();
                validate(pane);
                BufferedImage image = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
                Graphics g = image.getGraphics();
                pane.paint(g);
                g.dispose();
                img[0] = image;
            });
            BufferedImage image = img[0];
            int blue = ClassicBevel.TITLE_TOP.getRGB() & 0xFFFFFF;
            // 外框 1px 內側、標題列高度中段：上緣與左右都應是標題列底色，不再是深色空隙。
            assertEquals("top gap above title bar", blue, image.getRGB(320, 3) & 0xFFFFFF);
            assertEquals("left gap beside title bar", blue, image.getRGB(3, 16) & 0xFFFFFF);
            assertEquals("right gap beside title bar", blue, image.getRGB(636, 16) & 0xFFFFFF);
            // 標題列下方的左右內縮仍是底板色
            int face = ClassicBevel.FACE.getRGB() & 0xFFFFFF;
            assertEquals("side grip below title bar stays panel colour", face, image.getRGB(3, 200) & 0xFFFFFF);
        } finally {
            SwingUtilities.invokeAndWait(() -> holder[0].dispose());
        }
    }

    /** 模擬外掛自帶的膠囊按鈕 UI。 */
    private static final class FakePillButtonUI extends BasicButtonUI {
        @Override
        public Dimension getPreferredSize(javax.swing.JComponent c) {
            return new Dimension(177, 29);
        }
    }

    @Test
    public void foreignPillButtonsBecomeSquareAndKeepTheirSize() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            JButton button = new JButton("新增遊戲資料夾");
            button.setUI(new FakePillButtonUI());
            JPanel panel = new JPanel();
            panel.add(button);
            NightTheme.squareForeignPillButton(button);
            assertEquals("plugin UI kept", "FakePillButtonUI", button.getUI().getClass().getSimpleName());
            assertTrue(Boolean.TRUE.equals(button.getClientProperty(NightTheme.SQUARED_MARK)));
            assertEquals(new Dimension(177, 29), button.getPreferredSize());
            assertFalse("second pass leaves it alone", NightTheme.squareForeignPillButton(button));

            BufferedImage image = new BufferedImage(180, 32, BufferedImage.TYPE_INT_RGB);
            button.setSize(177, 29);
            Graphics g = image.getGraphics();
            g.setColor(Color.MAGENTA);
            g.fillRect(0, 0, 180, 32);
            button.paint(g);
            g.dispose();
            // 方角：按鈕左上角像素已被按鈕底色蓋掉，不再是圓角外側的背景色。
            assertTrue("corner should be painted (square corner)",
                    (image.getRGB(0, 0) & 0xFFFFFF) != 0xFF00FF);
        });
    }

    @Test
    public void candyButtonsAreNotRewritten() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CandyButton candy = new CandyButton("確定");
            assertFalse(NightTheme.squareForeignPillButton(candy));
            JButton plain = new JButton("一般");
            assertFalse(NightTheme.squareForeignPillButton(plain));
        });
    }

    private static void validate(Container root) {
        root.validate();
        for (Component child : root.getComponents()) {
            if (child instanceof Container) {
                validate((Container) child);
            }
        }
    }
}
