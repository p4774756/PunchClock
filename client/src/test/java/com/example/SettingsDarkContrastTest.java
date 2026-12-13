package com.example;

import com.example.ui.*;

import com.example.AppClientUpdateUi;
import com.example.service.HomeIllustrationLibrary;
import com.example.ui.hud.ShellDimensions;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * v4.4.51 「設定 → 版本」狀態文字與「設定 → 外觀 → 首頁插圖」卡片在 BBS 深黑、經典灰底下都要 ≥ 4.5:1。
 * 截圖：-Dpc.settings.shot.version=檔名、-Dpc.settings.shot.appearance=檔名 時輸出目前主題的畫面。
 */
public class SettingsDarkContrastTest {

    private static double lum(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(Color a, Color b) {
        double la = lum(a);
        double lb = lum(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /** 設定頁底色：BBS 深黑是 surface，經典灰底是 192 灰。 */
    static Color pageBackground(boolean bbs) {
        return bbs ? UiTheme.BBS_SURFACE : new Color(192, 192, 192);
    }

    static Color muted(boolean bbs) {
        return bbs ? UiTheme.BBS_MUTED : new Color(64, 64, 64);
    }

    @Test
    public void versionStatusTextHasContrastInBothThemes() {
        for (boolean bbs : new boolean[] {true, false}) {
            Color bg = pageBackground(bbs);
            Color[] fg = {
                    AppClientUpdateUi.updateAvailableColor(bbs),
                    AppClientUpdateUi.updateOkColor(bbs),
                    AppClientUpdateUi.updateErrorColor(bbs),
                    muted(bbs)};
            String[] names = {"有可用的更新", "已是最新版本", "檢查失敗", "尚未檢查／檢查中"};
            for (int i = 0; i < fg.length; i++) {
                double ratio = contrast(fg[i], bg);
                assertTrue("bbs=" + bbs + " " + names[i] + " ratio=" + ratio, ratio >= 4.5);
            }
        }
        assertEquals(UiTheme.BBS_CYAN, AppClientUpdateUi.updateAvailableColor(true));
        assertEquals(new Color(0, 0, 128), AppClientUpdateUi.updateAvailableColor(false));
    }

    @Test
    public void illustrationCardTextHasContrastInBothThemes() {
        for (boolean bbs : new boolean[] {true, false}) {
            Color card = HomeIllustrationGalleryPanel.cardBackground(bbs);
            double text = contrast(HomeIllustrationGalleryPanel.cardTextColor(bbs), card);
            assertTrue("bbs=" + bbs + " card text ratio=" + text, text >= 4.5);
            double thumb = contrast(muted(bbs), HomeIllustrationGalleryPanel.thumbBackground(bbs));
            assertTrue("bbs=" + bbs + " thumb placeholder ratio=" + thumb, thumb >= 4.5);
        }
        assertTrue("BBS 卡片要深底", lum(HomeIllustrationGalleryPanel.cardBackground(true)) < 0.02);
        assertTrue("經典卡片維持淺底", lum(HomeIllustrationGalleryPanel.cardBackground(false)) > 0.8);
    }

    static List<HomeIllustrationLibrary.Entry> entries() {
        List<HomeIllustrationLibrary.Entry> entries = new ArrayList<>();
        String[][] items = {{"h", "加油女孩（紅衣）"}, {"r2-2", "墨綠舞衣（回眸）"},
                {"r2-4", "酒紅舞衣（旋轉）"}, {"r4-4", "薄荷上衣（舞台）"}};
        for (String[] it : items) {
            HomeIllustrationLibrary.Entry e = new HomeIllustrationLibrary.Entry();
            e.id = it[0];
            e.title = it[1];
            e.size = 120_000;
            entries.add(e);
        }
        return entries;
    }

    static void fillThumbs(HomeIllustrationGalleryPanel gallery) {
        Color[] tints = {new Color(190, 60, 60), new Color(40, 110, 70), new Color(120, 30, 50), new Color(120, 200, 180)};
        String[] ids = {"h", "r2-2", "r2-4", "r4-4"};
        for (int i = 0; i < ids.length; i++) {
            BufferedImage t = new BufferedImage(160, 100, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = t.createGraphics();
            g.setColor(tints[i]);
            g.fillRect(0, 0, 160, 100);
            g.dispose();
            gallery.setThumbnail(ids[i], t);
        }
    }

    /** 畫出來的勾選框名稱像素，要有跟卡片底色高對比的文字。 */
    @Test
    public void paintedCardCheckboxTextIsReadable() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            HomeIllustrationGalleryPanel gallery = new HomeIllustrationGalleryPanel(
                    UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            gallery.showEntries(entries(), Set.of("h"));
            fillThumbs(gallery);
            gallery.setSize(380, 260);
            gallery.addNotify();
            gallery.doLayout();
            layoutAll(gallery);
            gallery.doLayout();
            layoutAll(gallery);
            for (java.awt.Component c : gallery.getComponents()) {
                if (c instanceof javax.swing.JPanel) {
                    c.doLayout();
                }
            }
            JCheckBox box = findBox(gallery, "下載首頁插圖 墨綠舞衣（回眸）");
            org.junit.Assert.assertNotNull(box);
            box.setSize(box.getPreferredSize());
            BufferedImage img = new BufferedImage(box.getWidth(), box.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(HomeIllustrationGalleryPanel.cardBackground());
            g.fillRect(0, 0, img.getWidth(), img.getHeight());
            box.paint(g);
            g.dispose();
            Color card = HomeIllustrationGalleryPanel.cardBackground();
            int strong = 0;
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 22; x < img.getWidth(); x++) {
                    if (contrast(new Color(img.getRGB(x, y)), card) >= 4.5) {
                        strong++;
                    }
                }
            }
            assertTrue("checkbox text pixels=" + strong + " size=" + img.getWidth() + "x" + img.getHeight(), strong > 30);
            assertEquals(HomeIllustrationGalleryPanel.cardBackground(UiTheme.bbs()), card);
        });
    }

    @Test
    public void versionShot() throws Exception {
        String out = System.getProperty("pc.settings.shot.version");
        Assume.assumeTrue(out != null && !out.isBlank());
        SwingUtilities.invokeAndWait(() -> {
            try {
                Shot shot = settings(ShellDimensions.DEFAULT_WIDTH, 600);
                JLabel title = shot.refs.updateStatusTitle;
                title.setText("有可用的更新");
                title.setForeground(AppClientUpdateUi.updateAvailableColor());
                shot.refs.updateCheckedAtLabel.setText("上次檢查 2026-12-13 20:30 · 透過 GitHub");
                shot.refs.updateStatusDetail.setText("新版 v4.4.52\n大小 12.3 MB\n\n這次修改：\n- 範例說明文字");
                shot.refs.updateStatusDetailScroll.setVisible(true);
                shot.refs.applyUpdateButton.setVisible(true);
                shot.refs.applyUpdateButton.setEnabled(true);
                shot.tabs.setSelectedIndex(PanelFactory.SETTINGS_VERSION_TAB);
                shot.tabs.setSize(ShellDimensions.DEFAULT_WIDTH, 600);
                settle(shot.tabs);
                BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, ShellDimensions.DEFAULT_WIDTH, 600,
                        ClassicBevel.FACE);
                ImageIO.write(img, "png", new File(out));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void appearanceShot() throws Exception {
        String out = System.getProperty("pc.settings.shot.appearance");
        Assume.assumeTrue(out != null && !out.isBlank());
        SwingUtilities.invokeAndWait(() -> {
            try {
                Shot shot = settings(ShellDimensions.DEFAULT_WIDTH, 560);
                HomeIllustrationGalleryPanel gallery = shot.refs.homeIllustrationGallery;
                gallery.showEntries(entries(), Set.of("h", "r2-4"));
                fillThumbs(gallery);
                gallery.setStatus("圖庫 4 張・已下載 2 張");
                shot.tabs.setSelectedIndex(PanelFactory.SETTINGS_APPEARANCE_TAB);
                shot.tabs.setSize(ShellDimensions.DEFAULT_WIDTH, 560);
                settle(shot.tabs);
                BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, ShellDimensions.DEFAULT_WIDTH, 560,
                        ClassicBevel.FACE);
                ImageIO.write(img, "png", new File(out));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    static JCheckBox findBox(java.awt.Container root, String accessibleName) {
        for (java.awt.Component c : root.getComponents()) {
            if (c instanceof JCheckBox && c.getAccessibleContext() != null
                    && accessibleName.equals(c.getAccessibleContext().getAccessibleName())) {
                return (JCheckBox) c;
            }
            if (c instanceof java.awt.Container) {
                JCheckBox found = findBox((java.awt.Container) c, accessibleName);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static final class Shot {
        final javax.swing.JTabbedPane tabs;
        final PanelFactory.ServerConfigRefs refs;

        Shot(javax.swing.JTabbedPane tabs, PanelFactory.ServerConfigRefs refs) {
            this.tabs = tabs;
            this.refs = refs;
        }
    }

    static Shot settings(int w, int h) {
        PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
        javax.swing.JTabbedPane tabs = PanelFactory.createServerConfigBody(
                refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
        tabs.setSize(w, h);
        if (!tabs.isDisplayable()) {
            tabs.addNotify();
        }
        return new Shot(tabs, refs);
    }

    static void settle(javax.swing.JTabbedPane tabs) {
        for (int i = 0; i < 3; i++) {
            layoutAll(tabs);
            tabs.validate();
        }
    }

    private static void layoutAll(java.awt.Component c) {
        c.invalidate();
        if (c instanceof java.awt.Container) {
            for (java.awt.Component k : ((java.awt.Container) c).getComponents()) {
                layoutAll(k);
            }
        }
    }
}
