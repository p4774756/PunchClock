package com.example.ui;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * #1245：設定「外觀」拿掉「桌面寵物」與「養成」，「Dock 圖示」清爽在上方。
 * 離屏 {@link BufferedImage}，不彈出 GUI 視窗。截圖寫到 target／tmp，不進 git。
 */
public class Issue1245RemoveDesktopPetTest {

    private static final Path OUT_DIR = Paths.get("target", "issue-1245-verify");

    @Test
    public void appearanceTabHasNoDesktopPetAndDockComesFirst() throws Exception {
        Files.createDirectories(OUT_DIR);
        Path[] written = new Path[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
                JTabbedPane tabs = PanelFactory.createServerConfigBody(
                        refs,
                        UiFonts.chinesePlain(13),
                        UiFonts.chineseBold(13),
                        UiFonts.latinPlain(13));
                tabs.setSelectedIndex(PanelFactory.SETTINGS_APPEARANCE_TAB);

                List<CandyPanel> sections = appearanceSections(tabs);
                assertEquals(3, sections.size());
            assertTrue("#1809 外觀主題在最上方", containsDescendant(sections.get(0), refs.uiThemeCombo));
                assertFalse("進階區不再有泳裝角色 Dock 圖示開關（#1715）", hasCandySwitch(sections.get(2)));
                assertTrue(containsDescendant(sections.get(2), refs.closeActionCombo));
                assertTrue(containsDescendant(sections.get(1), refs.homeIllustrationGallery));
                assertEquals("首頁插圖與進階選項", tabs.getToolTipTextAt(PanelFactory.SETTINGS_APPEARANCE_TAB));

                List<String> labels = new ArrayList<>();
                collectTexts(tabs, labels);
                for (String text : labels) {
                    assertFalse("外觀頁不應再出現：" + text, text.contains("桌面寵物") || "養成".equals(text));
                }

                int w = 860;
                int h = 700;
                tabs.setSize(w, h);
                BufferedImage shot = WindowChrome.renderOffscreen(tabs, w, h, ClassicBevel.FACE);
                Path path = OUT_DIR.resolve("settings-appearance.png");
                assertTrue(ImageIO.write(shot, "png", path.toFile()));
                assertTrue(Files.size(path) > 400L);
                Path tmp = Paths.get(System.getProperty("java.io.tmpdir"), "oki-1245-settings-appearance.png");
                Files.copy(path, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                written[0] = tmp;
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
        assertTrue(written[0] != null && Files.size(written[0]) > 400L);
    }

    private static List<CandyPanel> appearanceSections(JTabbedPane tabs) {
        javax.swing.JPanel page = (javax.swing.JPanel) tabs.getSelectedComponent();
        javax.swing.JPanel stack = (javax.swing.JPanel) page.getComponent(0);
        List<CandyPanel> out = new ArrayList<>();
        for (Component child : stack.getComponents()) {
            if (child instanceof CandyPanel) {
                out.add((CandyPanel) child);
            }
        }
        return out;
    }

    private static boolean hasCandySwitch(Container root) {
        for (Component child : root.getComponents()) {
            if (child instanceof CandySwitch) {
                return true;
            }
            if (child instanceof Container && hasCandySwitch((Container) child)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsDescendant(Container root, Component target) {
        if (root == null || target == null) {
            return false;
        }
        for (Component child : root.getComponents()) {
            if (child == target) {
                return true;
            }
            if (child instanceof Container && containsDescendant((Container) child, target)) {
                return true;
            }
        }
        return false;
    }

    private static void collectTexts(Component root, List<String> out) {
        if (root instanceof JLabel) {
            String text = ((JLabel) root).getText();
            if (text != null && !text.isBlank()) {
                out.add(text.trim());
            }
        }
        if (root instanceof JToggleButton) {
            String name = root.getAccessibleContext().getAccessibleName();
            if (name != null && !name.isBlank()) {
                out.add(name.trim());
            }
        }
        if (root instanceof JComponent) {
            String tip = ((JComponent) root).getToolTipText();
            if (tip != null && !tip.isBlank()) {
                out.add(tip.trim());
            }
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                collectTexts(child, out);
            }
        }
    }
}
