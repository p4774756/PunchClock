package com.example.plugin.peers;

import com.example.ui.AppIconImages;
import com.example.ui.CandySwitch;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #720：Dock 預設圖示與未讀疊圖離屏預覽。#1715 移除「泳裝角色 Dock 圖示」開關後，改確認進階區不再有該開關。 */
public class Issue720DockIconTest {

    private static final Path OUT_DIR = Paths.get("target", "issue-720-verify");

    @Test
    public void advancedSection_hasNoDockSwimsuitSwitch() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            JTabbedPane tabs = PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            tabs.setSelectedIndex(PanelFactory.SETTINGS_APPEARANCE_TAB);
            assertNotNull(refs.closeActionCombo);
            java.util.List<String> texts = new java.util.ArrayList<>();
            collectTexts(tabs, texts);
            for (String text : texts) {
                assertFalse("進階區不應再出現泳裝 Dock 圖示開關：" + text, text.contains("泳裝"));
            }
            assertFalse(hasCandySwitch(tabs));
        });
    }

    private static void collectTexts(java.awt.Container root, java.util.List<String> out) {
        for (java.awt.Component c : root.getComponents()) {
            if (c instanceof javax.swing.JLabel && ((javax.swing.JLabel) c).getText() != null) {
                out.add(((javax.swing.JLabel) c).getText());
            } else if (c instanceof javax.swing.AbstractButton && ((javax.swing.AbstractButton) c).getText() != null) {
                out.add(((javax.swing.AbstractButton) c).getText());
            }
            if (c instanceof javax.swing.JComponent && ((javax.swing.JComponent) c).getToolTipText() != null) {
                out.add(((javax.swing.JComponent) c).getToolTipText());
            }
            if (c instanceof java.awt.Container) {
                collectTexts((java.awt.Container) c, out);
            }
        }
    }

    private static boolean hasCandySwitch(java.awt.Container root) {
        for (java.awt.Component c : root.getComponents()) {
            if (c instanceof CandySwitch) {
                return true;
            }
            if (c instanceof java.awt.Container && hasCandySwitch((java.awt.Container) c)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void writeAppearanceAndIconPreviews() throws Exception {
        Files.createDirectories(OUT_DIR);
        SwingUtilities.invokeAndWait(() -> {
            try {
                PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
                JTabbedPane tabs = PanelFactory.createServerConfigBody(
                        refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
                tabs.setSelectedIndex(PanelFactory.SETTINGS_APPEARANCE_TAB);
                int w = 860;
                int h = 700;
                tabs.addNotify();
                BufferedImage appearance = com.example.ui.WindowChrome.renderOffscreen(
                        tabs, w, h, com.example.ui.ClassicBevel.FACE);
                Path appearancePath = OUT_DIR.resolve("settings-appearance-dock-switch.png");
                assertTrue(ImageIO.write(appearance, "png", appearancePath.toFile()));
                assertTrue(Files.size(appearancePath) > 500L);

                writeIconSheet(OUT_DIR.resolve("dock-icon-default-128.png"),
                        AppIconImages.primary(), 0);
                writeIconSheet(OUT_DIR.resolve("dock-icon-default-unread-128.png"),
                        AppIconImages.primary(), 3);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    private static void writeIconSheet(Path path, Image base, int unread) throws Exception {
        List<Image> icons = TaskbarPeerUnreadIcons.composeTaskbarIcons(
                List.of(base), unread);
        Image icon = icons.isEmpty() ? base : icons.get(0);
        BufferedImage canvas = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.drawImage(icon, 0, 0, 128, 128, null);
        } finally {
            g.dispose();
        }
        assertTrue(ImageIO.write(canvas, "png", path.toFile()));
        assertTrue(Files.size(path) > 200L);
        if (unread > 0) {
            assertTrue(hasUnreadTint(canvas));
        }
    }

    private static boolean hasUnreadTint(BufferedImage img) {
        int w = img.getWidth();
        for (int y = 0; y < Math.min(48, img.getHeight()); y++) {
            for (int x = Math.max(0, w * 2 / 3); x < w; x++) {
                Color c = new Color(img.getRGB(x, y), true);
                if (c.getRed() >= 150 && c.getGreen() <= 80 && c.getBlue() <= 80 && c.getAlpha() > 0) {
                    return true;
                }
            }
        }
        return false;
    }
}