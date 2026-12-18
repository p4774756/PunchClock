package com.example.ui;

import org.junit.Test;

import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.metal.MetalFileChooserUI;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1973：macOS 上選檔面板下拉選單與分頁列選中分頁的對比修正。headless 執行。
 */
public class Issue1973MacContrastTest {

    private static final Color BBS_LIGHT_TEXT = new Color(0xE2, 0xE8, 0xF0);

    @Test
    public void lightTextOnLightBackgroundIsReplacedByDarkText() {
        Color aquaLight = new Color(232, 232, 232);
        assertTrue(MacSwingContrast.contrast(BBS_LIGHT_TEXT, aquaLight) < MacSwingContrast.MIN_CONTRAST);
        Color fixed = MacSwingContrast.readableOn(BBS_LIGHT_TEXT, aquaLight);
        assertEquals(MacSwingContrast.TAB_DARK_INK, fixed);
        assertTrue(MacSwingContrast.contrast(fixed, aquaLight) >= 4.5);
        Color onWhite = MacSwingContrast.readableOn(Color.WHITE, Color.WHITE);
        assertTrue(MacSwingContrast.contrast(onWhite, Color.WHITE) >= 4.5);
    }

    @Test
    public void readableForegroundIsKept() {
        assertEquals(Color.BLACK, MacSwingContrast.readableOn(Color.BLACK, Color.WHITE));
        assertEquals(BBS_LIGHT_TEXT, MacSwingContrast.readableOn(BBS_LIGHT_TEXT, new Color(0x0B, 0x0F, 0x14)));
        Color onDark = MacSwingContrast.readableOn(new Color(30, 30, 30), new Color(10, 10, 10));
        assertEquals(MacSwingContrast.TAB_LIGHT_INK, onDark);
    }

    @Test
    public void selectedTabTextIsDarkAndUnselectedFollowsTheme() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            JTabbedPane tabs = new JTabbedPane();
            tabs.addTab("樂園存檔", new javax.swing.JPanel());
            tabs.addTab("JS 插件", new javax.swing.JPanel());
            tabs.addTab("環境與路徑", new javax.swing.JPanel());
            tabs.setForeground(BBS_LIGHT_TEXT);
            tabs.setBackground(new Color(0x0B, 0x0F, 0x14));
            tabs.setUI(new MacSwingContrast.ContrastTabbedPaneUI());
            tabs.setSelectedIndex(2);
            assertTrue(tabs.getUI() instanceof MacSwingContrast.ContrastTabbedPaneUI);
            MacSwingContrast.ContrastTabbedPaneUI ui = (MacSwingContrast.ContrastTabbedPaneUI) tabs.getUI();
            Color selectedBg = ui.selectedTabColor();
            Color selectedFg = MacSwingContrast.readableOn(tabs.getForegroundAt(2), selectedBg);
            assertTrue("選中分頁文字需與淺色膠囊有足夠對比",
                    MacSwingContrast.contrast(selectedFg, selectedBg) >= 4.5);

            tabs.setSize(480, 240);
            tabs.doLayout();
            BufferedImage img = new BufferedImage(480, 240, BufferedImage.TYPE_INT_RGB);
            tabs.paint(img.getGraphics());
            java.awt.Rectangle r = tabs.getBoundsAt(2);
            assertNotNull(r);
            // 選中分頁中央附近應有深色文字像素
            boolean darkPixel = false;
            boolean lightBg = false;
            for (int x = r.x + 2; x < r.x + r.width - 2; x++) {
                for (int y = r.y + 2; y < r.y + r.height - 2; y++) {
                    Color c = new Color(img.getRGB(x, y));
                    if (MacSwingContrast.luminance(c) < 0.1) {
                        darkPixel = true;
                    }
                    if (MacSwingContrast.contrast(c, selectedBg) < 1.2) {
                        lightBg = true;
                    }
                }
            }
            assertTrue("選中分頁應畫出淺色底", lightBg);
            assertTrue("選中分頁應畫出深色文字", darkPixel);
        });
    }

    @Test
    public void pluginCreatedFileChooserGetsReadableCombos() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            // 模擬外掛直接 new JFileChooser()，並套上 BBS 主題的淺色下拉前景
            UIManager.put("ComboBox.foreground", BBS_LIGHT_TEXT);
            JFileChooser chooser = new JFileChooser();
            MacSwingContrast.restyleFileChooser(chooser);
            assertTrue("應換成 Metal 淺色面板", chooser.getUI() instanceof MetalFileChooserUI);
            List<JComboBox<?>> combos = new ArrayList<>();
            collect(chooser, combos);
            assertFalse("選檔面板應有下拉選單", combos.isEmpty());
            for (JComboBox<?> combo : combos) {
                assertTrue("下拉前景需與底色有足夠對比：" + combo.getForeground() + "/" + combo.getBackground(),
                        MacSwingContrast.contrast(combo.getForeground(), combo.getBackground()) >= 4.5);
            }
        });
    }

    @Test
    public void coreFileChooserStaysMetalAndReadable() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            JFileChooser chooser = UiFonts.fileChooser();
            boolean switched = MacSwingContrast.restyleFileChooser(chooser);
            assertFalse("主程式自己的選檔面板已是 Metal，不需再換", switched);
            List<JComboBox<?>> combos = new ArrayList<>();
            collect(chooser, combos);
            for (JComboBox<?> combo : combos) {
                assertTrue(MacSwingContrast.contrast(combo.getForeground(), combo.getBackground()) >= 4.5);
            }
        });
    }

    private static void collect(Component c, List<JComboBox<?>> out) {
        if (c instanceof JComboBox) {
            out.add((JComboBox<?>) c);
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                collect(child, out);
            }
        }
    }
}
