package com.example.ui;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1243：拿掉「自動檢查更新」勾選與背景自動檢查，只保留手動檢查。
 * 離屏截圖寫到 ~/PunchClock-oki/oki-351/，不進版控。
 */
public class Issue1243RemoveAutoUpdateTest {

    private static final Path OUT_DIR = Paths.get(
            System.getProperty("user.home"), "PunchClock-oki", "oki-351");

    @Test
    public void settingsAboutTabHasManualCheckOnly() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            JTabbedPane tabs = PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            tabs.setSelectedIndex(PanelFactory.SETTINGS_VERSION_TAB);

            assertEquals("檢查更新", refs.checkUpdateButton.getText());
            assertNotNull(refs.applyUpdateButton);
            assertEquals("現在更新", refs.applyUpdateButton.getText());
            assertEquals("尚未檢查更新", refs.updateStatusTitle.getText());
            assertEquals("尚未檢查過", refs.updateCheckedAtLabel.getText());
            // #1368 沒東西可說時不顯示大白框（版本號只在卡片第一行出現一次）
            assertEquals("", refs.updateStatusDetail.getText());
            assertNotNull(refs.updateStatusDetailScroll);
            assertFalse(refs.updateStatusDetailScroll.isVisible());
            assertEquals(refs.updateStatusDetail, refs.updateStatusDetailScroll.getViewport().getView());
            assertEquals(javax.swing.JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                    refs.updateStatusDetailScroll.getVerticalScrollBarPolicy());

            List<String> texts = visibleTexts(tabs);
            assertFalse("不應再出現自動檢查更新勾選", texts.contains("自動檢查更新"));
            assertTrue(texts.contains("檢查更新"));
        });
    }

    @Test
    public void writeSettingsUpdatePreview() throws Exception {
        Files.createDirectories(OUT_DIR);
        Path dest = Paths.get(System.getProperty(
                "punchclock.issue1243.screenshot",
                OUT_DIR.resolve("settings-update.png").toString()));
        Files.createDirectories(dest.getParent());

        BufferedImage[] holder = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            JTabbedPane tabs = PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            tabs.setSelectedIndex(PanelFactory.SETTINGS_VERSION_TAB);
            holder[0] = WindowChrome.renderOffscreen(tabs, 860, 620, new Color(28, 20, 48));
        });

        assertTrue(ImageIO.write(holder[0], "png", dest.toFile()));
        assertTrue(Files.size(dest) > 500L);
        assertEquals(860, holder[0].getWidth());
        assertEquals(620, holder[0].getHeight());
    }

    private static List<String> visibleTexts(Component root) {
        List<String> texts = new ArrayList<>();
        collectTexts(root, texts);
        return texts;
    }

    private static void collectTexts(Component component, List<String> texts) {
        if (component == null) {
            return;
        }
        if (component instanceof AbstractButton) {
            addText(texts, ((AbstractButton) component).getText());
        } else if (component instanceof JLabel) {
            addText(texts, ((JLabel) component).getText());
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                collectTexts(child, texts);
            }
        }
    }

    private static void addText(List<String> texts, String text) {
        if (text != null && !text.isBlank()) {
            texts.add(text);
        }
    }
}
