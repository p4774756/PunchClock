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
import static org.junit.Assert.assertNull;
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
            // 「關於開發者」：不再放 App 名稱、版本與工具箱說明
            assertFalse(joined, joined.contains("辦公室工具箱"));
            assertFalse(joined, joined.contains("SysHelper"));
            assertFalse(joined, joined.matches("(?s).*v\\d+\\.\\d+\\.\\d+.*"));
            assertTrue(joined, AboutPanel.HUMOROUS_FALLBACKS.stream().anyMatch(joined::contains));
            assertTrue(joined, joined.contains("p4774756@gmail.com"));
            assertTrue(joined, joined.contains("作者：p4774756"));
            assertFalse("#1723 已移除中間說明段落", joined.contains("主程式只帶連線"));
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
    public void noDefaultPhotoUntilServerPhotoArrives() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            AboutPanel about = refs.aboutPanel;
            // 還沒讀到伺服器照片：不放預設圖，照片框收起來
            assertNull(about.photo());
            assertNull(about.photoLabel().getIcon());
            assertFalse(about.photoVisible());

            // 讀到伺服器照片才顯示照片框
            about.setPhoto(new BufferedImage(40, 50, BufferedImage.TYPE_INT_RGB));
            assertNotNull(about.photoLabel().getIcon());
            assertTrue(about.photoVisible());
            // 傳 null 不會把照片拿掉
            about.setPhoto(null);
            assertTrue(about.photoVisible());
        });
        // 內建預設照片資源已移除
        assertNull(AboutPanel.class.getResource("/about/author.jpg"));
    }

    @Test
    public void photoOnLeftTextOnRightWithoutBigEmptyArea() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AboutPanel about = new AboutPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13), s -> { });
            int w = 520;
            about.setSize(w, about.getPreferredSize().height);
            layout(about);
            JLabel author = findLabel(about, "作者：");
            assertNotNull(author);
            int beforeX = SwingUtilities.convertPoint(author.getParent(), author.getLocation(), about).x;
            int beforeH = about.getPreferredSize().height;

            about.setPhoto(new BufferedImage(300, 400, BufferedImage.TYPE_INT_RGB));
            about.setSize(w, about.getPreferredSize().height);
            layout(about);
            int afterX = SwingUtilities.convertPoint(author.getParent(), author.getLocation(), about).x;
            // 沒照片時文字靠左，不會留下空白照片框；有照片後文字在照片右側
            assertTrue("before=" + beforeX, beforeX < AboutPanel.PHOTO_W / 2);
            assertTrue("before=" + beforeX + " after=" + afterX, afterX >= beforeX + AboutPanel.PHOTO_W);
            assertTrue("有照片時上排至少要有照片高度", about.getPreferredSize().height >= beforeH);
            // 左圖右文：整塊高度就是照片高度（文字比照片矮），照片下方沒有額外的大片空白
            assertTrue("height=" + about.getPreferredSize().height,
                    about.getPreferredSize().height <= AboutPanel.PHOTO_H + 4);
            // 照片、作者、信箱、按鈕都在照片右側的同一排高度範圍內
            java.awt.Rectangle photo = SwingUtilities.convertRectangle(
                    about.photoLabel().getParent(), about.photoLabel().getBounds(), about);
            for (AbstractButton b : buttons(about, new ArrayList<>())) {
                java.awt.Rectangle r = SwingUtilities.convertRectangle(b.getParent(), b.getBounds(), about);
                assertTrue("button right of photo " + r + " vs " + photo, r.x >= photo.x + photo.width);
                assertTrue("button within photo height " + r + " vs " + photo, r.y + r.height <= photo.y + photo.height);
            }
        });
    }

    /** 還沒讀到網站資料前：預設是詼諧清單裡的一句，繁中、不含打卡字眼、夠短。 */
    @Test
    public void humorousFallbackListIsCleanShortTraditionalChinese() {
        assertTrue(AboutPanel.HUMOROUS_FALLBACKS.size() >= 5);
        assertEquals(AboutPanel.HUMOROUS_FALLBACKS.size(),
                new java.util.HashSet<>(AboutPanel.HUMOROUS_FALLBACKS).size());
        for (String line : AboutPanel.HUMOROUS_FALLBACKS) {
            assertNotNull(line);
            assertFalse(line.isBlank());
            assertTrue(line, line.matches(".*[\\u4e00-\\u9fff].*"));
            assertTrue("夠短不撐開版面：" + line, line.length() <= 30);
            assertFalse(line, line.contains("東海資工系畢業"));
            for (String banned : new String[] {"打卡", "出勤", "上班", "下班", "新光"}) {
                assertFalse(banned + " in " + line, line.contains(banned));
            }
            for (String simp : new String[] {"这", "们", "说", "还", "没"}) {
                assertFalse(simp, line.contains(simp));
            }
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < 500; i++) {
            String pick = AboutPanel.randomHumorousFallback();
            assertTrue(AboutPanel.HUMOROUS_FALLBACKS.contains(pick));
            seen.add(pick);
        }
        assertTrue("隨機挑選應會出現多句", seen.size() > 1);
    }

    @Test
    public void initialTextIsHumorousFallbackAndLiveWebsiteTextOverridesIt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < 30; i++) {
                AboutPanel about = new AboutPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13), s -> { });
                assertTrue(about.aboutText(),
                        AboutPanel.HUMOROUS_FALLBACKS.stream().anyMatch(about.aboutText()::contains));
            }
            AboutPanel about = new AboutPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13), s -> { });
            // 讀到網站資料：換成網站文字，詼諧預設不再顯示
            about.setAboutText("喜歡研究跟修復人體 (:3[___]=");
            assertTrue(about.aboutText().contains("喜歡研究跟修復人體"));
            for (String line : AboutPanel.HUMOROUS_FALLBACKS) {
                assertFalse(line, about.aboutText().contains(line));
            }
            // 網站回空白：維持目前文字
            about.setAboutText(" ");
            assertTrue(about.aboutText().contains("喜歡研究跟修復人體"));
        });
    }

    /** 截圖：設定 → 關於（左圖右文）。只在設定 -Dpc.about.shot=檔名 時輸出。 */
    @Test
    public void aboutShot() throws Exception {
        String out = System.getProperty("pc.about.shot");
        org.junit.Assume.assumeTrue(out != null && !out.isBlank());
        BufferedImage photo = ImageIO.read(Paths.get("../server/src/main/resources/public/img/oki-portrait-blue-shirt.jpg").toFile());
        SwingUtilities.invokeAndWait(() -> {
            try {
                int w = ShellDimensions.DEFAULT_WIDTH;
                Issue1368SettingsShotsTest.Shot s = Issue1368SettingsShotsTest.settings(w, 460);
                s.refs.aboutPanel.setPhoto(photo, false);
                s.refs.aboutPanel.setAboutText("喜歡研究跟修復人體 (:3[___]=");
                s.tabs.setSelectedIndex(PanelFactory.SETTINGS_ABOUT_TAB);
                // 跟 App 一樣套夜間主題（文字色、按鈕），截圖才是使用者實際看到的樣子
                NightTheme.apply(s.tabs);
                Issue1368SettingsShotsTest.settle(s.tabs);
                BufferedImage img = WindowChrome.renderOffscreen(s.tabs, w, 460, ClassicBevel.FACE);
                ImageIO.write(img, "png", new java.io.File(out));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void layout(java.awt.Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof java.awt.Container) {
                layout((java.awt.Container) k);
            }
        }
    }

    private static JLabel findLabel(Component c, String prefix) {
        if (c instanceof JLabel && ((JLabel) c).getText() != null && ((JLabel) c).getText().startsWith(prefix)) {
            return (JLabel) c;
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                JLabel f = findLabel(k, prefix);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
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
