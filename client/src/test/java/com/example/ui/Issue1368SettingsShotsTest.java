package com.example.ui;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.service.HomeIllustrationLibrary;
import com.example.ui.hud.ShellDimensions;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1368 設定頁：外掛勾選框＋大小、版本卡片、首頁插圖圖庫；順便輸出截圖。 */
public class Issue1368SettingsShotsTest {

    static SysHelperPlugin plugin(String id, String name, String tip) {
        return new SysHelperPlugin() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return name;
            }

            @Override
            public String tooltip() {
                return tip;
            }

            @Override
            public int tabOrder() {
                return 1;
            }

            @Override
            public JComponent createPanel(PluginContext context) {
                return new JLabel(id);
            }
        };
    }

    static final class Shot {
        final JTabbedPane tabs;
        final PanelFactory.ServerConfigRefs refs;

        Shot(JTabbedPane tabs, PanelFactory.ServerConfigRefs refs) {
            this.tabs = tabs;
            this.refs = refs;
        }
    }

    /** 截圖用：外掛管理頁附在設定子分頁最後一頁的索引。 */
    static final int PLUGINS_SHOT_TAB = 4;

    static Shot settings(int w, int h) {
        PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
        JTabbedPane tabs = PanelFactory.createServerConfigBody(
                refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
        refs.pluginSettingsPanel.setPlugins(List.of(
                plugin("schedule", "定時工作", "定時開啟指定網址，可立即測試"),
                plugin("peers", "好友與傳檔", "查看在線裝置、傳訊息、傳檔案／資料夾與傳檔狀態"),
                plugin("pdf-tagger", "PDF 標籤", "幫 PDF 表單標 AcroForm 欄位（本機資料夾直接讀寫）"),
                plugin("taiwan-id", "身分證產生器", "產生與驗證臺灣身分證字號（僅供開發測試）"),
                plugin("demo-widget", "示範小工具", "示範用的外掛說明")), null);
        refs.pluginSettingsPanel.setExternalVersions(Map.of(
                "pdf-tagger", "v1.0.0", "taiwan-id", "v1.0.0", "demo-widget", "v1.0.1"));
        refs.pluginSettingsPanel.setExternalSizes(Map.of(
                "pdf-tagger", 3_480_000L, "taiwan-id", 18_400L, "demo-widget", 70_700L));
        // 外掛管理頁已搬到底部列「外掛」分頁；截圖測試把它附在最後一個子分頁方便切過去。
        tabs.addTab("外掛", refs.pluginSettingsPage);
        tabs.setSize(w, h);
        if (!tabs.isDisplayable()) {
            tabs.addNotify();
        }
        return new Shot(tabs, refs);
    }

    static void settle(JTabbedPane tabs) {
        // WrappingLabel 依寬度折行要兩輪排版
        for (int i = 0; i < 3; i++) {
            layoutAll(tabs);
            tabs.validate();
        }
    }

    private static void layoutAll(Component c) {
        c.invalidate();
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                layoutAll(k);
            }
        }
    }

    static void write(Shot shot, int tab, int w, int h, String name) throws Exception {
        shot.tabs.setSelectedIndex(tab);
        shot.tabs.setSize(w, h);
        settle(shot.tabs);
        BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, w, h, ClassicBevel.FACE);
        Path dir = Paths.get("target", "shots-1368");
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(name).toFile());
        Path keep = Paths.get("/workspace/batch3/shots/1368");
        if (Files.isDirectory(keep)) {
            ImageIO.write(img, "png", keep.resolve(name).toFile());
        }
    }

    /** 每個看得到的 JLabel 都要完整落在分頁裡（右邊、下面不可被切掉）。 */
    static void assertNothingClipped(JTabbedPane tabs, String where) {
        List<JLabel> labels = new ArrayList<>();
        collect(tabs, labels);
        Rectangle bounds = new Rectangle(0, 0, tabs.getWidth(), tabs.getHeight());
        for (JLabel l : labels) {
            if (!l.isShowing() || l.getText() == null || l.getText().isBlank()) {
                continue;
            }
            Rectangle r = SwingUtilities.convertRectangle(l.getParent(), l.getBounds(), tabs);
            assertTrue(where + " 被切掉：" + l.getText() + " " + r, bounds.contains(r));
            assertTrue(where + " 高度不夠（折行被截）：" + l.getText() + " " + r + " pref=" + l.getPreferredSize(),
                    l.getHeight() >= l.getPreferredSize().height - 1);
            assertTrue(where + " 寬度不夠：" + l.getText() + " " + r + " pref=" + l.getPreferredSize(),
                    l.getWidth() >= Math.min(l.getPreferredSize().width, r.width) - 1);
            Container p = l.getParent();
            Rectangle pr = SwingUtilities.convertRectangle(p, new Rectangle(0, 0, p.getWidth(), p.getHeight()), tabs);
            assertTrue(where + " 超出父層：" + l.getText() + " " + r + " parent=" + pr,
                    r.x + r.width <= pr.x + pr.width + 1);
        }
    }

    private static void collect(Component c, List<JLabel> out) {
        if (c instanceof JLabel) {
            out.add((JLabel) c);
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                collect(k, out);
            }
        }
    }

    @Test
    public void pluginsTabUsesCheckboxesWithSizesAndWraps() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (int w : new int[] {300, ShellDimensions.DEFAULT_WIDTH, 720}) {
                    Shot shot = settings(w, 760);
                    shot.tabs.setSelectedIndex(PanelFactory.SETTINGS_APPEARANCE_TAB);
                    settle(shot.tabs);
                    assertTrue(shot.refs.pluginSettingsPanel.switchFor("pdf-tagger") instanceof javax.swing.JCheckBox);
                    // 這裡用 setPlugins 建清單，沒有官方清單資訊，所以標「自製」；官方標示由 PluginSettingsPanelTest 驗證
                    assertEquals("自製 v1.0.0 · 3.3 MB · 已安裝", shot.refs.pluginSettingsPanel.versionTextFor("pdf-tagger"));
                    assertEquals("自製 v1.0.1 · 69 KB · 已安裝", shot.refs.pluginSettingsPanel.versionTextFor("demo-widget"));
                    assertEquals("", shot.refs.pluginSettingsPanel.versionTextFor("schedule"));
                    assertNothingClipped(shot.tabs, "plugins w=" + w);
                }
                write(settings(300, 760), PanelFactory.SETTINGS_APPEARANCE_TAB, 300, 760, "plugins-narrow.png");
                write(settings(ShellDimensions.DEFAULT_WIDTH, 700), PanelFactory.SETTINGS_APPEARANCE_TAB,
                        ShellDimensions.DEFAULT_WIDTH, 700, "plugins-default.png");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void versionTabShowsVersionOnceAndHidesEmptyNotes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                Shot shot = settings(ShellDimensions.DEFAULT_WIDTH, 600);
                assertEquals("版本", shot.tabs.getTitleAt(PanelFactory.SETTINGS_VERSION_TAB));
                shot.tabs.setSelectedIndex(PanelFactory.SETTINGS_VERSION_TAB);
                settle(shot.tabs);
                assertFalse("沒有說明時不顯示大白框", shot.refs.updateStatusDetailScroll.isVisible());
                List<JLabel> labels = new ArrayList<>();
                collect(shot.tabs.getComponentAt(PanelFactory.SETTINGS_VERSION_TAB), labels);
                long versionMentions = labels.stream()
                        .filter(l -> l.getText() != null && l.getText().contains("v" + com.example.AppVersion.VERSION))
                        .count();
                assertEquals("版本號只出現一次", 1, versionMentions);
                assertNothingClipped(shot.tabs, "version");
                write(shot, PanelFactory.SETTINGS_VERSION_TAB, ShellDimensions.DEFAULT_WIDTH, 420, "version-default.png");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void coreBuildLineShortensDigest() {
        assertEquals("主程式 2.8 MB · 建置 abcdef1",
                PanelFactory.coreBuildLine(2_936_013L, "abcdef1234567890abcdef"));
        assertEquals("建置 abc", PanelFactory.coreBuildLine(-1, "abc"));
        assertEquals("主程式 900 B", PanelFactory.coreBuildLine(900, ""));
        assertEquals("主程式 69 KB · 建置 abcdef1 · 2026-12-05 12:27",
                PanelFactory.coreBuildLine(70_700L, "abcdef1234", "2026-12-05 12:27"));
    }

    /** #1457 版本小字標明完整版／瘦身版，依 jar 內有沒有 seed-plugins/ 判斷，不看檔名。 */
    @Test
    public void coreBuildLineNamesFullOrSlimJar() throws Exception {
        assertEquals("完整版 6.2 MB · 建置 abcdef1",
                PanelFactory.coreBuildLine(6_476_210L, "abcdef1234", "", Boolean.TRUE));
        assertEquals("瘦身版 1.5 MB · 建置 abcdef1",
                PanelFactory.coreBuildLine(1_589_579L, "abcdef1234", "", Boolean.FALSE));
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("jar-kind");
        try {
            java.nio.file.Path full = dir.resolve("whatever-name.jar");
            writeJar(full, "seed-plugins/index.txt");
            java.nio.file.Path slim = dir.resolve("SysHelper.jar");
            writeJar(slim, "version.properties");
            assertEquals(Boolean.TRUE, PanelFactory.jarHasSeedPlugins(full));
            assertEquals(Boolean.FALSE, PanelFactory.jarHasSeedPlugins(slim));
            assertEquals(null, PanelFactory.jarHasSeedPlugins(null));
            assertEquals(null, PanelFactory.jarHasSeedPlugins(dir.resolve("missing.jar")));
        } finally {
            for (java.nio.file.Path p : new java.nio.file.Path[] {dir.resolve("whatever-name.jar"), dir.resolve("SysHelper.jar"), dir}) {
                java.nio.file.Files.deleteIfExists(p);
            }
        }
    }

    private static void writeJar(java.nio.file.Path jar, String entry) throws java.io.IOException {
        try (java.util.jar.JarOutputStream out = new java.util.jar.JarOutputStream(java.nio.file.Files.newOutputStream(jar))) {
            out.putNextEntry(new java.util.jar.JarEntry(entry));
            out.write(1);
            out.closeEntry();
        }
    }

    @Test
    public void appearanceTabShowsIllustrationGallery() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                Shot shot = settings(ShellDimensions.DEFAULT_WIDTH, 560);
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
                HomeIllustrationGalleryPanel gallery = shot.refs.homeIllustrationGallery;
                gallery.showEntries(entries, Set.of("h", "r2-4"));
                Color[] tints = {new Color(190, 60, 60), new Color(40, 110, 70), new Color(120, 30, 50), new Color(120, 200, 180)};
                for (int i = 0; i < items.length; i++) {
                    BufferedImage t = new BufferedImage(160, 100, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = t.createGraphics();
                    g.setColor(tints[i]);
                    g.fillRect(0, 0, 160, 100);
                    g.dispose();
                    gallery.setThumbnail(items[i][0], t);
                }
                gallery.setStatus("圖庫 4 張・已下載 2 張・12:50 更新");
                assertTrue(gallery.isCheckedForTests("h"));
                assertFalse(gallery.isCheckedForTests("r2-2"));
                write(shot, PanelFactory.SETTINGS_APPEARANCE_TAB, ShellDimensions.DEFAULT_WIDTH, 560, "appearance-gallery.png");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void connectionTabHasRelayInsideCloudCardAndNoLanHub() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                Shot shot = settings(ShellDimensions.DEFAULT_WIDTH, 760);
                shot.tabs.setSelectedIndex(PanelFactory.SETTINGS_CONNECTION_TAB);
                settle(shot.tabs);
                Component page = shot.tabs.getComponentAt(PanelFactory.SETTINGS_CONNECTION_TAB);
                assertTrue(SwingUtilities.isDescendingFrom(shot.refs.relayEnabledCheckBox, (Container) page));
                assertFalse("內網設定不在進階連線", SwingUtilities.isDescendingFrom(shot.refs.lanHubPanel, (Container) page));
                // 雲端卡片只有一張
                List<CandyPanel> cards = new ArrayList<>();
                collectCards(page, cards);
                assertEquals(1, cards.size());
                assertEquals("8888", ((javax.swing.JSpinner.DefaultEditor) shot.refs.relayPortSpinner.getEditor())
                        .getTextField().getText());
                // 狀態要跟勾選一致：勾了「啟用連線」才顯示已連線（App 未勾時寫「未連線 (已停用)」）
                shot.refs.enableServerCheckBox.setSelected(true);
                shot.refs.heartbeatStatusLabel.setText("[正常] 已連線・最後更新 12:42");
                assertNothingClipped(shot.tabs, "connection");
                write(shot, PanelFactory.SETTINGS_CONNECTION_TAB, ShellDimensions.DEFAULT_WIDTH, 560, "connection-default.png");
                write(settings(300, 700), PanelFactory.SETTINGS_CONNECTION_TAB, 300, 700, "connection-narrow.png");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void collectCards(Component c, List<CandyPanel> out) {
        if (c instanceof CandyPanel) {
            out.add((CandyPanel) c);
            return;
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                collectCards(k, out);
            }
        }
    }
}
