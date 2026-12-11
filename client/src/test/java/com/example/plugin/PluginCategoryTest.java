package com.example.plugin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** #1728 外掛分類：category 解析、缺省 fallback、舊版無 category 外掛相容。 */
public class PluginCategoryTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static PluginDescriptor parse(String text) throws Exception {
        return PluginDescriptor.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void keysAndLabels() {
        assertEquals("工具", PluginCategory.TOOLS.label());
        assertEquals("社群", PluginCategory.SOCIAL.label());
        assertEquals("遊戲", PluginCategory.GAMES.label());
        assertEquals(PluginCategory.GAMES, PluginCategory.fromKey("games"));
        assertEquals(PluginCategory.SOCIAL, PluginCategory.fromKey("  Social "));
        assertNull(PluginCategory.fromKey(""));
        assertNull(PluginCategory.fromKey(null));
        assertNull(PluginCategory.fromKey("${syshelper.plugin.category}"));
        assertNull(PluginCategory.fromKey("music"));
    }

    @Test
    public void knownOldPluginIdsHaveDefaultCategoryAndEverythingElseIsTools() {
        assertEquals(PluginCategory.SOCIAL, PluginCategory.fallbackForId("friend"));
        assertEquals(PluginCategory.SOCIAL, PluginCategory.fallbackForId("peer-transfer"));
        assertEquals(PluginCategory.SOCIAL, PluginCategory.fallbackForId("bbs"));
        assertEquals(PluginCategory.GAMES, PluginCategory.fallbackForId("classicgames"));
        assertEquals(PluginCategory.GAMES, PluginCategory.fallbackForId("gzdoom"));
        for (String id : new String[] {"schedule", "pdf-tagger", "quote", "taiwan-id", "git-tools", "acupoints",
                "json-sql-formatter", "someone-else", null}) {
            assertEquals(String.valueOf(id), PluginCategory.TOOLS, PluginCategory.fallbackForId(id));
        }
    }

    @Test
    public void declaredCategoryWinsOverIdDefault() {
        assertEquals(PluginCategory.TOOLS, PluginCategory.resolve("tools", "bbs"));
        assertEquals(PluginCategory.GAMES, PluginCategory.resolve("games", "demo"));
        assertEquals("宣告不認得時退回 id 預設", PluginCategory.SOCIAL, PluginCategory.resolve("oops", "bbs"));
    }

    @Test
    public void descriptorReadsCategoryAndFallsBackWhenMissingOrInvalid() throws Exception {
        String base = "id=%s\nname=n\nversion=1.0.0\nminCoreVersion=4.0.0\napiVersion=5\n";
        PluginDescriptor declared = parse(String.format(base, "demo") + "category=games\n");
        assertEquals(PluginCategory.GAMES, declared.category());
        assertEquals("games", declared.declaredCategory());

        PluginDescriptor legacy = parse(String.format(base, "bbs"));
        assertEquals("舊 jar 沒有 category：依已知 id", PluginCategory.SOCIAL, legacy.category());
        assertEquals("", legacy.declaredCategory());

        PluginDescriptor unknownId = parse(String.format(base, "whatever"));
        assertEquals(PluginCategory.TOOLS, unknownId.category());

        // 建置沒帶到值（資源過濾沒替換）或寫錯，都不能讓外掛載入失敗
        PluginDescriptor unresolved = parse(String.format(base, "classicgames") + "category=${syshelper.plugin.category}\n");
        assertEquals(PluginCategory.GAMES, unresolved.category());
        assertEquals("", unresolved.declaredCategory());
        PluginDescriptor wrong = parse(String.format(base, "demo") + "category=zzz\n");
        assertEquals(PluginCategory.TOOLS, wrong.category());
    }

    @Test
    public void jarManifestCategoryIsReadFromJar() throws Exception {
        Path jar = tmp.getRoot().toPath().resolve("syshelper-plugin-demo.jar");
        PluginJars.write(jar, PluginJars.manifest("demo", "示範", "1.0.0", "4.0.0", PluginApi.VERSION)
                + "category=social\n", true);
        assertEquals(PluginCategory.SOCIAL, PluginDescriptor.read(jar).category());
    }

    @Test
    public void onlineCatalogCategoryIsOptional() {
        String sha = "b".repeat(64);
        PluginsManifest manifest = PluginsManifest.parse("{\"schema\":1,\"core\":{\"version\":\"4.5.0\"},\"plugins\":["
                + entry("demo-game", "games", sha) + ","
                + entry("bbs", null, sha) + ","
                + entry("pdf-tagger", "", sha) + ","
                + entry("odd", "nope", sha) + "]}");
        Map<String, PluginCategory> byId = new java.util.LinkedHashMap<>();
        for (PluginsManifest.Entry e : manifest.plugins()) {
            byId.put(e.descriptor.id(), e.descriptor.category());
        }
        assertEquals(PluginCategory.GAMES, byId.get("demo-game"));
        assertEquals("舊目錄沒有 category：bbs 仍歸社群", PluginCategory.SOCIAL, byId.get("bbs"));
        assertEquals(PluginCategory.TOOLS, byId.get("pdf-tagger"));
        assertEquals(PluginCategory.TOOLS, byId.get("odd"));
    }

    private static String entry(String id, String category, String sha) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"version\":\"1.0.0\",\"minCoreVersion\":\"4.0.0\","
                + "\"apiVersion\":2," + (category == null ? "" : "\"category\":\"" + category + "\",")
                + "\"url\":\"https://example.test/" + id + ".jar\",\"sha256\":\"" + sha + "\",\"size\":10}";
    }

    @Test
    public void generatedCatalogWritesCategoryForEveryPlugin() throws Exception {
        Path dir = tmp.getRoot().toPath();
        Path core = dir.resolve("SysHelper-core.jar");
        PluginJars.writeCoreJar(core, "4.0.0", "abcd");
        Path bbs = dir.resolve("syshelper-plugin-bbs.jar");
        PluginJars.write(bbs, "bbs", "BBS 終端機", "1.0.1", "4.0.0", PluginApi.VERSION);
        Path game = dir.resolve("syshelper-plugin-gzdoom.jar");
        PluginJars.write(game, PluginJars.manifest("gzdoom", "毀滅戰士", "1.0.0", "4.0.0", PluginApi.VERSION)
                + "category=games\n", true);
        Path tool = dir.resolve("syshelper-plugin-quote.jar");
        PluginJars.write(tool, "quote", "行情", "1.0.0", "4.0.0", PluginApi.VERSION);
        String json = PluginsManifestTool.build("https://github.com/p4774756/PunchClock/releases/download/v1/", core,
                List.of(bbs, game, tool));
        Map<String, PluginCategory> byId = new java.util.LinkedHashMap<>();
        for (PluginsManifest.Entry e : PluginsManifest.parse(json).plugins()) {
            byId.put(e.descriptor.id(), e.descriptor.category());
            assertEquals(e.descriptor.id(), e.descriptor.category().key(), e.descriptor.declaredCategory());
        }
        assertEquals(PluginCategory.SOCIAL, byId.get("bbs"));
        assertEquals(PluginCategory.GAMES, byId.get("gzdoom"));
        assertEquals(PluginCategory.TOOLS, byId.get("quote"));
    }

    @Test
    public void catalogRowsCarryCategory() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJars.write(folder.jarFor("bbs"), "bbs", "BBS 終端機", "1.0.1", "4.0.0", PluginApi.VERSION);
        PluginJars.write(folder.jarFor("demo-game"), PluginJars.manifest("demo-game", "示範遊戲", "1.0.0", "4.0.0",
                PluginApi.VERSION) + "category=games\n", true);
        PluginJars.write(folder.jarFor("plain"), "plain", "一般工具", "1.0.0", "4.0.0", PluginApi.VERSION);
        folder.ensureApprovalBaseline();
        String sha = "b".repeat(64);
        PluginsManifest manifest = PluginsManifest.parse("{\"schema\":1,\"core\":{\"version\":\"4.5.0\"},\"plugins\":["
                + entry("classicgames", null, sha) + "," + entry("gzdoom", "games", sha) + ","
                + entry("quote", "tools", sha) + "]}");
        List<PluginCatalog.Row> rows = PluginCatalog.scan(new PluginCatalog.ScanInput(manifest,
                Map.of("bbs", folder.jarFor("bbs"), "demo-game", folder.jarFor("demo-game"),
                        "plain", folder.jarFor("plain")), folder.state(), Map.of()));
        Map<String, PluginCategory> byId = new java.util.LinkedHashMap<>();
        for (PluginCatalog.Row r : rows) {
            byId.put(r.id, r.category);
        }
        assertEquals(PluginCategory.SOCIAL, byId.get("bbs"));
        assertEquals(PluginCategory.GAMES, byId.get("demo-game"));
        assertEquals(PluginCategory.TOOLS, byId.get("plain"));
        assertEquals(PluginCategory.GAMES, byId.get("classicgames"));
        assertEquals(PluginCategory.GAMES, byId.get("gzdoom"));
        assertEquals(PluginCategory.TOOLS, byId.get("quote"));
    }

    @Test
    public void managerRemembersLoadedCategoryAndFallsBack() {
        PluginManager manager = new PluginManager(s -> { });
        manager.setCategory("demo-game", PluginCategory.GAMES);
        assertEquals(PluginCategory.GAMES, manager.categoryOf("demo-game"));
        assertEquals(PluginCategory.SOCIAL, manager.categoryOf("bbs"));
        assertEquals(PluginCategory.TOOLS, manager.categoryOf("unknown"));
        assertEquals(PluginCategory.TOOLS, manager.categoryOf(null));
    }
}
