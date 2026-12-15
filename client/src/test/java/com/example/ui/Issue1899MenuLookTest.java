package com.example.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.example.plugin.ui.StateColors;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;
import org.junit.Test;

/**
 * #1899：Windows 的 Look and Feel 會用系統淺色畫選單項目，跟主題白字撞在一起。
 * 全域選單預設值要用 Basic UI，且一般、滑過、停用三種狀態都要有足夠對比。
 */
public class Issue1899MenuLookTest {

    private static final double MIN_CONTRAST = 4.5;

    private static BufferedImage paint(JMenuItem item, boolean armed, boolean enabled) {
        item.setEnabled(enabled);
        item.getModel().setArmed(armed);
        item.setSize(item.getPreferredSize());
        BufferedImage image = new BufferedImage(
                Math.max(1, item.getWidth()), Math.max(1, item.getHeight()), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        item.paint(g);
        g.dispose();
        return image;
    }

    /** 實際畫出來：左上角是底色，反差最大的像素就是字。 */
    private static double paintedContrast(String name, BufferedImage image, Color expectedBackground) {
        Color bg = new Color(image.getRGB(1, 1));
        assertEquals(name + " 底色", expectedBackground.getRGB() & 0xFFFFFF, bg.getRGB() & 0xFFFFFF);
        double best = 1.0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                best = Math.max(best, StateColors.contrast(new Color(image.getRGB(x, y)), bg));
            }
        }
        return best;
    }

    private static void assertReadable(JMenuItem item, String name) {
        assertTrue(name + " 要用 Basic UI", item.getUI() instanceof BasicMenuItemUI);
        assertTrue(name + " 一般", paintedContrast(name + "/一般", paint(item, false, true), NightTheme.FIELD) >= MIN_CONTRAST);
        assertTrue(name + " 滑過", paintedContrast(name + "/滑過", paint(item, true, true), NightTheme.SELECT) >= MIN_CONTRAST);
        assertTrue(name + " 停用", paintedContrast(name + "/停用", paint(item, false, false), NightTheme.FIELD) >= MIN_CONTRAST);
    }

    @Test
    public void everyMenuItemKindIsReadableInEveryState() {
        NightTheme.installLook();
        JPopupMenu menu = new JPopupMenu();
        assertTrue(menu.getUI() instanceof BasicPopupMenuUI);
        JMenuItem plain = new JMenuItem("複製選取文字");
        JCheckBoxMenuItem check = new JCheckBoxMenuItem("同時刪除遠端", true);
        JRadioButtonMenuItem radio = new JRadioButtonMenuItem("選項");
        JMenu sub = new JMenu("更多");
        menu.add(plain);
        menu.add(check);
        menu.add(radio);
        menu.add(sub);
        assertReadable(plain, "MenuItem");
        assertReadable(check, "CheckBoxMenuItem");
        assertReadable(radio, "RadioButtonMenuItem");
        // 子選單（JMenu）的顏色在 menuColorsInUiManagerHaveContrast 檢查
        assertTrue(sub.getUI() instanceof javax.swing.plaf.basic.BasicMenuUI);
    }

    @Test
    public void menuColorsInUiManagerHaveContrast() {
        NightTheme.installLook();
        for (String key : new String[] {"MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem", "Menu"}) {
            Color bg = UIManager.getColor(key + ".background");
            Color fg = UIManager.getColor(key + ".foreground");
            Color selBg = UIManager.getColor(key + ".selectionBackground");
            Color selFg = UIManager.getColor(key + ".selectionForeground");
            Color off = UIManager.getColor(key + ".disabledForeground");
            assertTrue(key + " 一般", StateColors.contrast(fg, bg) >= MIN_CONTRAST);
            assertTrue(key + " 滑過", StateColors.contrast(selFg, selBg) >= MIN_CONTRAST);
            assertTrue(key + " 停用", StateColors.contrast(off, bg) >= MIN_CONTRAST);
        }
    }
}
