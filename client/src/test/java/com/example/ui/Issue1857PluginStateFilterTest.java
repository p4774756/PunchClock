package com.example.ui;

import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginCategory;
import com.example.plugin.SysHelperPlugin;
import com.example.service.ConfigPersistenceService;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1857 「設定 → 外掛」顯示過濾（全部／已安裝／未安裝／有更新）與 Windows 缺字／選單 hover 修正。 */
public class Issue1857PluginStateFilterTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static PluginCatalog.Row installed(String id, String name, PluginCategory category) {
        SysHelperPlugin plugin = Issue1368SettingsShotsTest.plugin(id, name, name + " 說明");
        return new PluginCatalog.Row(id, name, name + " 說明", PluginCatalog.RowKind.ACTIVE, true, "v1.0.0", 100L,
                "syshelper-plugin-" + id + ".jar", plugin, category);
    }

    private static PluginCatalog.Row notInstalled(String id, String name, PluginCatalog.RowKind kind,
                                                  PluginCategory category) {
        return new PluginCatalog.Row(id, name, name + " 說明", kind, true, "v1.0.0", null, "", null, category);
    }

    static List<PluginCatalog.Row> sampleRows() {
        return List.of(
                installed("quote", "行情", PluginCategory.TOOLS),
                installed("bbs", "BBS 終端機", PluginCategory.SOCIAL),
                installed("pdf-tagger", "PDF 標籤", PluginCategory.TOOLS),
                notInstalled("calculator", "計算機", PluginCatalog.RowKind.OFFICIAL_AVAILABLE, PluginCategory.TOOLS),
                notInstalled("demo-game", "示範遊戲", PluginCatalog.RowKind.OFFICIAL_REMOVED, PluginCategory.GAMES));
    }

    static PluginSettingsPanel panel() throws Exception {
        PluginSettingsPanel[] holder = new PluginSettingsPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel p = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            p.setCatalog(sampleRows(), (id, on) -> { });
            p.setPluginUpdates(Map.of("bbs", "v1.1.0"));
            p.setSize(700, 700);
            layoutAll(p);
            holder[0] = p;
        });
        return holder[0];
    }

    private static void layoutAll(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layoutAll((Container) k);
            }
        }
    }

    private static void select(PluginSettingsPanel p, PluginStateFilter f) {
        p.stateFilterCombo().setSelectedItem(f.label());
    }

    @Test
    public void filterLogicPerRowKind() {
        assertEquals(List.of("全部", "已安裝", "未安裝", "有更新"),
                List.of(PluginStateFilter.values()).stream().map(PluginStateFilter::label).collect(Collectors.toList()));
        for (PluginCatalog.RowKind kind : PluginCatalog.RowKind.values()) {
            assertTrue(PluginStateFilter.ALL.matches(kind, false));
            boolean active = kind == PluginCatalog.RowKind.ACTIVE;
            assertEquals(active, PluginStateFilter.INSTALLED.matches(kind, false));
            assertEquals(!active, PluginStateFilter.NOT_INSTALLED.matches(kind, false));
            assertFalse(PluginStateFilter.UPDATABLE.matches(kind, false));
            assertEquals(active, PluginStateFilter.UPDATABLE.matches(kind, true));
        }
        assertEquals(PluginStateFilter.ALL, PluginStateFilter.fromId(null));
        assertEquals(PluginStateFilter.ALL, PluginStateFilter.fromId("亂寫"));
        assertEquals(PluginStateFilter.NOT_INSTALLED, PluginStateFilter.fromId("not-installed"));
        assertEquals(PluginStateFilter.UPDATABLE, PluginStateFilter.fromId("有更新"));
    }

    @Test
    public void dropdownFiltersRowsAndDefaultsToAll() throws Exception {
        PluginSettingsPanel p = panel();
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(PluginStateFilter.ALL, p.stateFilter());
            assertEquals("全部", p.stateFilterCombo().getSelectedItem());
            assertEquals(4, p.stateFilterCombo().getItemCount());
            assertEquals(List.of("quote", "bbs", "pdf-tagger", "calculator", "demo-game"), p.visibleCatalogIds());
            select(p, PluginStateFilter.INSTALLED);
            assertEquals(List.of("quote", "bbs", "pdf-tagger"), p.visibleCatalogIds());
            select(p, PluginStateFilter.NOT_INSTALLED);
            assertEquals(List.of("calculator", "demo-game"), p.visibleCatalogIds());
            select(p, PluginStateFilter.UPDATABLE);
            assertEquals(List.of("bbs"), p.visibleCatalogIds());
            select(p, PluginStateFilter.ALL);
            assertEquals(5, p.visibleCatalogIds().size());
            assertEquals("", p.filterEmptyText());
        });
    }

    @Test
    public void combinesWithCategoryFilterAndShowsNeutralEmptyText() throws Exception {
        PluginSettingsPanel p = panel();
        SwingUtilities.invokeAndWait(() -> {
            select(p, PluginStateFilter.NOT_INSTALLED);
            p.setCategoryFilter(PluginCategory.TOOLS);
            assertEquals(List.of("calculator"), p.visibleCatalogIds());
            p.setCategoryFilter(PluginCategory.SOCIAL);
            assertEquals(List.of(), p.visibleCatalogIds());
            assertEquals("目前沒有符合條件的外掛", p.filterEmptyText());
            select(p, PluginStateFilter.UPDATABLE);
            p.setCategoryFilter(PluginCategory.TOOLS);
            assertEquals(List.of(), p.visibleCatalogIds());
            assertEquals("目前沒有符合條件的外掛", p.filterEmptyText());
            p.setCategoryFilter(null);
            select(p, PluginStateFilter.ALL);
            assertEquals("", p.filterEmptyText());
        });
    }

    @Test
    public void updateFilterFollowsUpdateStateAndSurvivesRebuild() throws Exception {
        PluginSettingsPanel p = panel();
        SwingUtilities.invokeAndWait(() -> {
            select(p, PluginStateFilter.UPDATABLE);
            assertEquals(List.of("bbs"), p.visibleCatalogIds());
            p.setPluginUpdates(Map.of("quote", "v1.2.0", "bbs", "v1.1.0"));
            assertEquals(List.of("quote", "bbs"), p.visibleCatalogIds());
            p.clearPluginUpdates(List.of("quote", "bbs"));
            assertEquals(List.of(), p.visibleCatalogIds());
            assertEquals("目前沒有符合條件的外掛", p.filterEmptyText());
            // 重建清單（背景重掃）後沿用目前的過濾
            p.setCatalog(sampleRows(), (id, on) -> { });
            assertEquals(PluginStateFilter.UPDATABLE, p.stateFilter());
            assertEquals(List.of(), p.visibleCatalogIds());
            p.setPluginUpdates(Map.of("pdf-tagger", "v2.0.0"));
            assertEquals(List.of("pdf-tagger"), p.visibleCatalogIds());
        });
    }

    @Test
    public void userSelectionFiresSaveHandlerButProgrammaticApplyDoesNot() throws Exception {
        PluginSettingsPanel p = panel();
        AtomicInteger saves = new AtomicInteger();
        SwingUtilities.invokeAndWait(() -> {
            p.setStateFilterChangedHandler(saves::incrementAndGet);
            p.setStateFilter(PluginStateFilter.NOT_INSTALLED); // 啟動時套用設定檔：不存檔
            assertEquals(0, saves.get());
            assertEquals("未安裝", p.stateFilterCombo().getSelectedItem());
            assertEquals(List.of("calculator", "demo-game"), p.visibleCatalogIds());
            select(p, PluginStateFilter.INSTALLED);
            assertEquals(1, saves.get());
            select(p, PluginStateFilter.INSTALLED); // 同一個值不重複存
            assertEquals(1, saves.get());
            assertEquals(PluginStateFilter.INSTALLED, p.stateFilter());
        });
    }

    @Test
    public void choiceIsStoredInConfigAndDefaultsToAll() throws Exception {
        Path cfg = tmp.newFolder().toPath().resolve("config.json");
        ConfigPersistenceService store = new ConfigPersistenceService(cfg);
        ConfigPersistenceService.CloudConfig c = store.loadConfig(null);
        assertEquals("all", c.pluginListFilter);
        c.pluginListFilter = PluginStateFilter.UPDATABLE.id();
        store.saveConfig(c, null);
        assertEquals("updates", store.loadConfig(null).pluginListFilter);
        Files.writeString(cfg, "{\"pluginListFilter\":\"壞值\"}");
        assertEquals("壞值要退回全部", "all", store.loadConfig(null).pluginListFilter);
        Files.writeString(cfg, "{}");
        assertEquals("舊設定檔沒有這欄", "all", store.loadConfig(null).pluginListFilter);
    }

    // ---- Windows 缺字 ----

    /** 微軟正黑體（Big5 + 常用符號）一定有的字元：ASCII、CJK、全形、· … — ' " 引號、← →。 */
    private static boolean safeForWindowsCjkFont(char ch) {
        return ch < 0x80
                || (ch >= 0x4E00 && ch <= 0x9FFF)
                || (ch >= 0x3000 && ch <= 0x303F)
                || (ch >= 0xFF00 && ch <= 0xFFEF)
                || ch == 0x00B7 || ch == 0x2026 || ch == 0x2014 || ch == 0x2013
                || ch == 0x2018 || ch == 0x2019 || ch == 0x201C || ch == 0x201D
                || ch == 0x2190 || ch == 0x2192 || ch == 0x2022;
    }

    private static void collectTexts(Component c, List<String> out) {
        if (c instanceof AbstractButton) {
            out.add(((AbstractButton) c).getText());
        }
        if (c instanceof JLabel) {
            out.add(((JLabel) c).getText());
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                collectTexts(k, out);
            }
        }
    }

    private static void assertSafe(String where, String text) {
        if (text == null) {
            return;
        }
        for (char ch : text.toCharArray()) {
            assertTrue(where + " 含可能缺字的符號 U+" + Integer.toHexString(ch).toUpperCase() + "：" + text,
                    safeForWindowsCjkFont(ch));
        }
    }

    @Test
    public void pluginPageButtonsAndLabelsUseOnlyGlyphsTheCjkFontHas() throws Exception {
        PluginSettingsPanel p = panel();
        List<String> texts = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            p.setExternalVersions(Map.of("quote", "v1.0.0", "bbs", "v1.0.0", "pdf-tagger", "v1.0.0"));
            p.setRemoveHandler((id, remove) -> true);
            p.setNoteRelaunchVisible(true);
            collectTexts(p, texts);
            for (String id : List.of("quote", "bbs", "pdf-tagger")) {
                for (JMenuItem item : menuItems(p, id)) {
                    texts.add(item.getText());
                }
                p.removeButtonFor(id).doClick();
                for (JMenuItem item : menuItems(p, id)) {
                    texts.add(item.getText());
                }
            }
            assertEquals("復原", p.removeButtonFor("quote").getText());
            assertTrue(texts.contains("移除"));
            assertTrue(texts.contains("移除") || texts.contains("復原"));
        });
        for (String t : texts) {
            assertSafe("外掛頁", t);
        }
    }

    private static List<JMenuItem> menuItems(PluginSettingsPanel p, String id) {
        List<JMenuItem> items = new ArrayList<>();
        for (Component c : p.moreMenuFor(id).getComponents()) {
            if (c instanceof JMenuItem) {
                items.add((JMenuItem) c);
            }
        }
        return items;
    }

    /** 整個主程式的介面原始碼不再出現已知會在 Windows 缺字的符號（⋯ ✕ ► ♥ 等）。 */
    @Test
    public void coreSourcesHaveNoKnownMissingGlyphSymbols() throws IOException {
        Path root = Paths.get("src/main/java");
        if (!Files.isDirectory(root)) {
            root = Paths.get("client/src/main/java");
        }
        List<String> hits = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : files.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList())) {
                List<String> lines = Files.readAllLines(f);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    String t = line.trim();
                    if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) {
                        continue;
                    }
                    if (line.contains("latinPlain")) {
                        continue; // 邏輯字型（SansSerif）有系統備援字型，▾ 之類的箭頭沒問題
                    }
                    for (int k = 0; k < line.length(); k++) {
                        char ch = line.charAt(k);
                        if (isRiskySymbol(ch)) {
                            hits.add(f.getFileName() + ":" + (i + 1) + " U+" + Integer.toHexString(ch));
                        }
                    }
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\\\u([0-9a-fA-F]{4})").matcher(line);
                    while (m.find()) {
                        if (isRiskySymbol((char) Integer.parseInt(m.group(1), 16))) {
                            hits.add(f.getFileName() + ":" + (i + 1) + " \\u" + m.group(1));
                        }
                    }
                }
            }
        }
        assertTrue("這些符號在 Windows 的微軟正黑體可能缺字，請改用中文文字：" + hits, hits.isEmpty());
    }

    private static boolean isRiskySymbol(char ch) {
        return (ch >= 0x2200 && ch <= 0x22FF)      // 數學運算符號（⋯ 就在這裡）
                || (ch >= 0x2500 && ch <= 0x27BF && ch != 0x25A0 && ch != 0x25BE) // 方塊／幾何圖形／雜項符號／裝飾符號（✕ ► ▼ ♥ ★…；▾ 只用在邏輯字型的下拉箭頭，不算）
                || (ch >= 0x2B00 && ch <= 0x2BFF)
                || (ch >= 0x1F000);
    }


    @Test
    public void buttonTextContrastIsAtLeast4_5ForNormalHoverPressedAndDisabledInBothThemes() {
        // 一般／移上去／暫按都是同一個底色（移上去只是上浮，暫按只是凹下去），字色不變；停用另有明確的底色與字色。
        Color bbsFace = UiTheme.BBS_SURFACE;
        Color classicFace = new Color(192, 192, 192);
        assertTrue("BBS 一般／hover／pressed", contrast(UiTheme.BBS_TEXT, bbsFace) >= 4.5);
        assertTrue("經典 一般／hover／pressed", contrast(Color.BLACK, classicFace) >= 4.5);
        assertTrue("BBS 停用", contrast(CandyButton.disabledInk(true), CandyButton.disabledFace(true)) >= 4.5);
        assertTrue("經典 停用", contrast(CandyButton.disabledInk(false), CandyButton.disabledFace(false)) >= 4.5);
        assertTrue("BBS 釘選（凹下）", contrast(UiTheme.BBS_TEXT, new Color(0x3A, 0x33, 0x0A)) >= 4.5);
        assertTrue("經典 釘選（凹下）", contrast(Color.BLACK, new Color(0xE2, 0xE2, 0xE2)) >= 4.5);
    }

    @Test
    public void disabledButtonStillPaintsReadableText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CandyButton button = new CandyButton("下載中…", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
            button.setFont(UiFonts.chinesePlain(11));
            button.setEnabled(false);
            button.setSize(button.getPreferredSize());
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(button.getWidth(), button.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = img.createGraphics();
            button.paint(g);
            g.dispose();
            boolean bbs = UiTheme.bbs();
            Color face = CandyButton.disabledFace(bbs);
            Color ink = CandyButton.disabledInk(bbs);
            boolean sawInk = false;
            for (int x = 0; x < img.getWidth(); x++) {
                for (int y = 0; y < img.getHeight(); y++) {
                    if (new Color(img.getRGB(x, y)).equals(ink)) {
                        sawInk = true;
                    }
                }
            }
            assertTrue("停用按鈕的字用明確的字色畫出來", sawInk);
            assertEquals("停用按鈕的底色", face, new Color(img.getRGB(img.getWidth() / 2, 4)));
        });
    }

    // ---- 選單對比 ----

    static double luminance(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    @Test
    public void menuColorsHaveContrastAtLeast4_5InBothThemesAndEveryState() {
        for (boolean bbs : new boolean[] {true, false}) {
            String theme = bbs ? "BBS 深黑" : "經典灰底";
            assertTrue(theme + " 一般", contrast(PluginMenuStyle.foreground(bbs), PluginMenuStyle.background(bbs)) >= 4.5);
            assertTrue(theme + " 移上去",
                    contrast(PluginMenuStyle.hoverForeground(bbs), PluginMenuStyle.hoverBackground(bbs)) >= 4.5);
            assertTrue(theme + " 移上去的底色要跟一般底色分得出來",
                    contrast(PluginMenuStyle.hoverBackground(bbs), PluginMenuStyle.background(bbs)) >= 1.5);
        }
    }

    @Test
    public void realMenuItemUsesTheExplicitColorsForNormalAndArmedStates() throws Exception {
        PluginSettingsPanel p = panel();
        SwingUtilities.invokeAndWait(() -> {
            p.setExternalVersions(Map.of("quote", "v1.0.0"));
            JMenuItem item = menuItems(p, "quote").get(0);
            boolean bbs = UiTheme.bbs();
            assertEquals(PluginMenuStyle.foreground(bbs), item.getForeground());
            assertEquals(PluginMenuStyle.background(bbs), item.getBackground());
            assertTrue(item.getUI() instanceof javax.swing.plaf.basic.BasicMenuItemUI);
            assertNotNull(item.getToolTipText());
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(120, 28,
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            item.setSize(120, 28);
            item.setArmed(true);
            java.awt.Graphics2D g = img.createGraphics();
            item.paint(g);
            g.dispose();
            Color armedBg = new Color(img.getRGB(2, 2));
            assertEquals("移上去（armed）時用明確的底色，不是平台預設的白底", PluginMenuStyle.hoverBackground(bbs), armedBg);
        });
    }
}
