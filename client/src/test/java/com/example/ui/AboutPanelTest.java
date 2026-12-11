package com.example.ui;

import com.example.ui.hud.ShellDimensions;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1494：設定 → 關於。 */
public class AboutPanelTest {

    private static void texts(Component c, List<String> out) {
        if (c instanceof JLabel && ((JLabel) c).getText() != null) {
            out.add(((JLabel) c).getText());
        }
        if (c instanceof AbstractButton && ((AbstractButton) c).getText() != null) {
            out.add(((AbstractButton) c).getText());
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                texts(k, out);
            }
        }
    }

    private static List<AbstractButton> buttons(Component c, List<AbstractButton> out) {
        if (c instanceof AbstractButton) {
            out.add((AbstractButton) c);
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                buttons(k, out);
            }
        }
        return out;
    }

    @Test
    public void aboutTabComesAfterVersionAndShowsToolboxTextAuthorAndLinks() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            List<String> opened = new ArrayList<>();
            refs.aboutLinkOpener = opened::add;
            JTabbedPane tabs = PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            assertEquals("關於", tabs.getTitleAt(PanelFactory.SETTINGS_ABOUT_TAB));
            assertEquals(PanelFactory.SETTINGS_VERSION_TAB + 1, PanelFactory.SETTINGS_ABOUT_TAB);

            List<String> all = new ArrayList<>();
            texts(refs.aboutPanel, all);
            String joined = String.join("\n", all);
            assertTrue(joined, joined.contains("SysHelper，辦公室工具箱：需要什麼功能就裝什麼外掛，不用就移除"));
            assertTrue(joined, joined.contains("p4774756@gmail.com"));
            assertTrue(joined, joined.contains("作者：p4774756"));
            // #1723：中間那段架構說明拿掉了
            assertFalse(joined, joined.contains("主程式只帶連線"));
            assertFalse(joined, joined.contains("移除任何外掛都不影響主程式"));
            for (String banned : new String[] {"打卡", "出勤", "新光", "小寶貝"}) {
                assertFalse(banned, joined.contains(banned));
            }

            for (AbstractButton b : buttons(refs.aboutPanel, new ArrayList<>())) {
                b.doClick();
            }
            assertEquals(List.of(AboutPanel.WEBSITE_URL, AboutPanel.GITHUB_URL), opened);
            assertEquals("https://ping-pong-server-jbot.onrender.com", AboutPanel.WEBSITE_URL);
        });
    }

    @Test
    public void showsBundledPhotoWithoutAnyNetworkOrPlugin() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            // 沒有安裝任何外掛（pluginSettingsPanel 空的）關於頁仍完整
            assertNotNull(refs.aboutPanel.photo());
            assertNotNull(refs.aboutPanel.photoLabel().getIcon());
        });
        assertNotNull(AboutPanel.loadBundledPhoto());
    }

    @Test
    public void rendersAtDefaultAndNarrowWidthWithoutClipping() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (int w : new int[] {300, ShellDimensions.DEFAULT_WIDTH}) {
                    Issue1368SettingsShotsTest.Shot s = Issue1368SettingsShotsTest.settings(w, 560);
                    s.tabs.setSelectedIndex(PanelFactory.SETTINGS_ABOUT_TAB);
                    Issue1368SettingsShotsTest.settle(s.tabs);
                    Issue1368SettingsShotsTest.assertNothingClipped(s.tabs, "about w=" + w);
                    BufferedImage img = WindowChrome.renderOffscreen(s.tabs, w, 560, ClassicBevel.FACE);
                    Path dir = Paths.get("target", "shots-1494");
                    Files.createDirectories(dir);
                    ImageIO.write(img, "png", dir.resolve("about-" + w + ".png").toFile());
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
