package com.example.plugin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1420 官方清單只列合併後的定時工作 jar。 */
public class PluginsManifestToolTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void manifestListsSingleScheduleJar() throws Exception {
        Path dir = tmp.getRoot().toPath();
        Path core = dir.resolve("SysHelper-core.jar");
        PluginJars.writeCoreJar(core, "4.0.0", "abcd");
        Path schedule = dir.resolve("syshelper-plugin-timer.jar");
        PluginJars.write(schedule, "schedule", "定時工作", "1.1.0", "4.0.0", PluginApi.VERSION);
        String json = PluginsManifestTool.build(
                "https://github.com/p4774756/PunchClock/releases/download/v0.0.0-test/",
                core,
                List.of(schedule));
        assertTrue(json.contains("\"id\": \"schedule\""));
        assertFalse(json.contains("punch-in"));
        assertFalse(json.contains("web-action"));
        PluginsManifest manifest = PluginsManifest.parse(json);
        assertEquals(1, manifest.plugins().size());
        assertEquals("schedule", manifest.plugins().get(0).descriptor.id());
    }

    private static final String FIXED_BASE = "https://github.com/p4774756/PunchClock/releases/download/plugins/";
    private static final String CORE_JSON = "{\"schema\":1,\"core\":{\"version\":\"4.4.32\",\"sourceDigest\":\""
            + "d".repeat(64) + "\",\"file\":\"SysHelper-core.jar\",\"sha256\":\"" + "e".repeat(64)
            + "\",\"size\":10},\"plugins\":[]}";

    private static String baseWith(String... entries) {
        return "{\"schema\":1,\"core\":{\"version\":\"4.4.30\"},\"plugins\":[" + String.join(",", entries) + "]}";
    }

    private static String entry(String id, String version, String sha) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"version\":\"" + version
                + "\",\"minCoreVersion\":\"4.0.0\",\"apiVersion\":2,\"file\":\"syshelper-plugin-" + id
                + ".jar\",\"url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.4.30/syshelper-plugin-"
                + id + ".jar\",\"sha256\":\"" + sha + "\",\"size\":5}";
    }

    @Test
    public void mergeKeepsOtherPluginsAndReplacesNewerOne() throws Exception {
        Path jar = tmp.getRoot().toPath().resolve("syshelper-plugin-pdf-tagger-1.2.0.jar");
        PluginJars.write(jar, "pdf-tagger", "PDF 標籤", "1.2.0", "4.4.0", PluginApi.VERSION);
        String base = baseWith(entry("taiwan-id", "1.0.0", "a".repeat(64)), entry("pdf-tagger", "1.1.0", "b".repeat(64)));
        String json = PluginsManifestTool.merge(base, CORE_JSON, FIXED_BASE, true, List.of(jar));
        PluginsManifest m = PluginsManifest.parse(json);
        assertEquals("core 照抄最新主程式清單", "4.4.32", m.coreVersion());
        assertEquals("d".repeat(64), m.coreSourceDigest());
        assertEquals(2, m.plugins().size());
        assertEquals("taiwan-id", m.plugins().get(0).descriptor.id());
        assertTrue(m.plugins().get(0).url.contains("/v4.4.30/"));
        PluginsManifest.Entry pdf = m.plugins().get(1);
        assertEquals("1.2.0", pdf.descriptor.version());
        assertEquals("4.4.0", pdf.descriptor.minCoreVersion());
        assertEquals(FIXED_BASE + "syshelper-plugin-pdf-tagger-1.2.0.jar", pdf.url);
    }

    @Test
    public void mergeAddsNewPluginAndWorksWithoutBase() throws Exception {
        Path jar = tmp.getRoot().toPath().resolve("syshelper-plugin-taiwan-id-1.0.0.jar");
        PluginJars.write(jar, "taiwan-id", "身分證", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginsManifest m = PluginsManifest.parse(
                PluginsManifestTool.merge("", CORE_JSON, FIXED_BASE, true, List.of(jar)));
        assertEquals(1, m.plugins().size());
        assertEquals("4.4.32", m.coreVersion());
    }

    @Test
    public void strictRejectsOlderOrSameVersionWithDifferentContent() throws Exception {
        Path jar = tmp.getRoot().toPath().resolve("syshelper-plugin-pdf-tagger-1.1.0.jar");
        PluginJars.write(jar, "pdf-tagger", "PDF 標籤", "1.1.0", "4.0.0", PluginApi.VERSION);
        for (String existing : List.of("1.1.0", "1.3.0")) {
            try {
                PluginsManifestTool.merge(baseWith(entry("pdf-tagger", existing, "b".repeat(64))), CORE_JSON,
                        FIXED_BASE, true, List.of(jar));
                fail("清單上是 " + existing + " 應該失敗");
            } catch (java.io.IOException expected) {
                assertTrue(expected.getMessage().contains("pdf-tagger"));
            }
        }
    }

    @Test
    public void strictAllowsSameVersionSameContent() throws Exception {
        Path jar = tmp.getRoot().toPath().resolve("syshelper-plugin-pdf-tagger-1.1.0.jar");
        PluginJars.write(jar, "pdf-tagger", "PDF 標籤", "1.1.0", "4.0.0", PluginApi.VERSION);
        String sha = com.example.ClientUpdatePolicy.sha256(jar);
        PluginsManifest m = PluginsManifest.parse(PluginsManifestTool.merge(
                baseWith(entry("pdf-tagger", "1.1.0", sha)), CORE_JSON, FIXED_BASE, true, List.of(jar)));
        assertEquals(1, m.plugins().size());
    }

    @Test
    public void keepModeLeavesExistingEntryWhenNotNewer() throws Exception {
        Path jar = tmp.getRoot().toPath().resolve("syshelper-plugin-pdf-tagger.jar");
        PluginJars.write(jar, "pdf-tagger", "PDF 標籤", "1.2.0", "4.0.0", PluginApi.VERSION);
        String coreBase = "https://github.com/p4774756/PunchClock/releases/download/v4.4.32/";
        PluginsManifest same = PluginsManifest.parse(PluginsManifestTool.merge(
                baseWith(entry("pdf-tagger", "1.2.0", "b".repeat(64))), CORE_JSON, coreBase, false, List.of(jar)));
        assertEquals("b".repeat(64), same.plugins().get(0).sha256);
        PluginsManifest newer = PluginsManifest.parse(PluginsManifestTool.merge(
                baseWith(entry("pdf-tagger", "1.3.0", "b".repeat(64))), CORE_JSON, coreBase, false, List.of(jar)));
        assertEquals("1.3.0", newer.plugins().get(0).descriptor.version());
        PluginsManifest older = PluginsManifest.parse(PluginsManifestTool.merge(
                baseWith(entry("pdf-tagger", "1.1.0", "b".repeat(64))), CORE_JSON, coreBase, false, List.of(jar)));
        assertEquals("1.2.0", older.plugins().get(0).descriptor.version());
        assertEquals(coreBase + "syshelper-plugin-pdf-tagger.jar", older.plugins().get(0).url);
    }

    @Test
    public void mergeRejectsNonGithubBaseAndMissingCore() throws Exception {
        try {
            PluginsManifestTool.merge("", CORE_JSON, "https://evil.example/", true, List.of());
            fail();
        } catch (java.io.IOException expected) {
            // ok
        }
        try {
            PluginsManifestTool.merge("", "{\"plugins\":[]}", FIXED_BASE, true, List.of());
            fail();
        } catch (java.io.IOException expected) {
            // ok
        }
    }

    // ===== #1602 每個外掛各自保留最新版的說明 =====

    private static String entryWithNotes(String id, String version, String notes) {
        String e = entry(id, version, "a".repeat(64));
        return e.substring(0, e.length() - 1) + ",\"notes\":" + new com.google.gson.Gson().toJson(notes) + "}";
    }

    private Path notesDirWith(String... idVersionNotes) throws Exception {
        Path dir = Files.createTempDirectory(tmp.getRoot().toPath(), "notes");
        for (int i = 0; i < idVersionNotes.length; i += 2) {
            Files.writeString(dir.resolve(idVersionNotes[i] + ".md"), idVersionNotes[i + 1]);
        }
        return dir;
    }

    private Path jar(String id, String name, String version) throws Exception {
        Path jar = tmp.getRoot().toPath().resolve("syshelper-plugin-" + id + "-" + version + ".jar");
        PluginJars.write(jar, id, name, version, "4.0.0", PluginApi.VERSION);
        return jar;
    }

    @Test
    public void consecutivePluginReleasesEachKeepOwnNotes() throws Exception {
        String first = PluginsManifestTool.merge("", CORE_JSON, FIXED_BASE, true, List.of(jar("quote", "行情", "1.2.0")),
                notesDirWith("quote@1.2.0", "- 行情：選取列看得清楚\n- 行情：修正漲跌色\n"));
        String second = PluginsManifestTool.merge(first, CORE_JSON, FIXED_BASE, true,
                List.of(jar("pdf-tagger", "PDF 標籤", "1.3.0")), notesDirWith("pdf-tagger@1.3.0", "- PDF：新增標籤匯出"));
        PluginsManifest m = PluginsManifest.parse(second);
        assertEquals(2, m.plugins().size());
        assertEquals("後發版的外掛不蓋掉前一個", "- 行情：選取列看得清楚\n- 行情：修正漲跌色", m.plugins().get(0).notes);
        assertEquals("- PDF：新增標籤匯出", m.plugins().get(1).notes);
    }

    @Test
    public void pluginUpgradeReplacesNotesAndDoesNotCarryOldOnes() throws Exception {
        String base = baseWith(entryWithNotes("quote", "1.1.0", "- 舊版說明"));
        String noNotes = PluginsManifestTool.merge(base, CORE_JSON, FIXED_BASE, true, List.of(jar("quote", "行情", "1.2.0")),
                notesDirWith());
        assertEquals("升版但沒有說明檔：不沿用舊版說明", "", PluginsManifest.parse(noNotes).plugins().get(0).notes);
        assertFalse(noNotes.contains("舊版說明"));
        String withNotes = PluginsManifestTool.merge(base, CORE_JSON, FIXED_BASE, true,
                List.of(jar("quote", "行情", "1.2.0")), notesDirWith("quote@1.2.0", "- 新版說明"));
        assertEquals("- 新版說明", PluginsManifest.parse(withNotes).plugins().get(0).notes);
    }

    @Test
    public void coreSyncKeepsEveryPluginNotes() throws Exception {
        String base = baseWith(entryWithNotes("quote", "1.2.0", "- 行情說明"), entryWithNotes("taiwan-id", "1.0.0", "- 身分證說明"));
        String coreBase = "https://github.com/p4774756/PunchClock/releases/download/v4.4.32/";
        // 主程式發版（keep）帶一顆版號較舊的 quote：保留清單原本的項目與說明
        String json = PluginsManifestTool.merge(base, CORE_JSON, coreBase, false, List.of(jar("quote", "行情", "1.1.0")), null);
        PluginsManifest m = PluginsManifest.parse(json);
        assertEquals("- 行情說明", m.plugins().get(0).notes);
        assertEquals("- 身分證說明", m.plugins().get(1).notes);
        assertEquals("4.4.32", m.coreVersion());
    }

    @Test
    public void legacyManifestWithoutNotesGetsNotesBackfilledFromTags() throws Exception {
        String base = baseWith(entry("quote", "1.2.0", "b".repeat(64)), entry("taiwan-id", "1.0.0", "a".repeat(64)));
        String json = PluginsManifestTool.merge(base, CORE_JSON, FIXED_BASE, false, List.of(),
                notesDirWith("quote@1.2.0", "- 從 tag 補上的說明", "quote@1.0.0", "- 舊版本不會套用"));
        PluginsManifest m = PluginsManifest.parse(json);
        assertEquals("- 從 tag 補上的說明", m.plugins().get(0).notes);
        assertEquals("沒有對應 tag 的項目維持沒有說明", "", m.plugins().get(1).notes);
    }

    @Test
    public void notesAreClippedAndOldClientsStillParseManifest() throws Exception {
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            many.append("- 第 ").append(i).append(" 條很長很長很長很長很長很長的說明文字\n\n");
        }
        String json = PluginsManifestTool.merge("", CORE_JSON, FIXED_BASE, true, List.of(jar("quote", "行情", "1.2.0")),
                notesDirWith("quote@1.2.0", many.toString()));
        String notes = PluginsManifest.parse(json).plugins().get(0).notes;
        assertTrue(notes.length() <= PluginsManifestTool.MAX_NOTES_CHARS);
        assertFalse("不留空行", notes.contains("\n\n"));
        assertTrue(notes.startsWith("- 第 0 條"));
        // 舊核心只讀已知欄位：把 notes 拿掉後其餘欄位完全相同
        com.google.gson.JsonObject withNotes = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        com.google.gson.JsonObject plugin = withNotes.getAsJsonArray("plugins").get(0).getAsJsonObject();
        assertTrue(plugin.has("notes"));
        assertTrue(plugin.has("sha256") && plugin.has("url") && plugin.has("version"));
        assertEquals("", PluginsManifest.parse(baseWith(entry("quote", "1.0.0", "b".repeat(64)))).plugins().get(0).notes);
    }

    @Test
    public void retiredPluginsAreDroppedFromListAndNotReAddedByLaterReleases() throws Exception {
        Path jar = tmp.getRoot().toPath().resolve("syshelper-plugin-pdf-tagger-1.2.0.jar");
        PluginJars.write(jar, "pdf-tagger", "PDF 標籤", "1.2.0", "4.4.0", PluginApi.VERSION);
        String base = baseWith(entry("acupoints", "1.3.2", "c".repeat(64)), entry("taiwan-id", "1.0.0", "a".repeat(64)));
        java.util.Set<String> retired = PluginsManifestTool.parseRetired("# 說明\n\nacupoints  # 桌面穴位外掛\r\n");
        assertEquals(java.util.Set.of("acupoints"), retired);
        // 外掛發版（strict）與主程式發版（keep）都一樣：下架的不在清單裡，其他外掛保留
        for (boolean strict : new boolean[] {true, false}) {
            String json = PluginsManifestTool.merge(base, CORE_JSON, FIXED_BASE, strict, List.of(jar), null, retired);
            assertFalse(json.contains("acupoints"));
            PluginsManifest m = PluginsManifest.parse(json);
            assertEquals(2, m.plugins().size());
            assertEquals("taiwan-id", m.plugins().get(0).descriptor.id());
            assertEquals("pdf-tagger", m.plugins().get(1).descriptor.id());
            // 已經乾淨的清單再合併一次：維持不含
            assertFalse(PluginsManifestTool.merge(json, CORE_JSON, FIXED_BASE, strict, List.of(), null, retired)
                    .contains("acupoints"));
        }
        // 沒給下架清單時照舊保留（舊行為不變）
        assertTrue(PluginsManifestTool.merge(base, CORE_JSON, FIXED_BASE, true, List.of(jar)).contains("acupoints"));
    }

    @Test
    public void repoRetiredFileListsAcupointsAndNoLiveModule() throws Exception {
        Path file = java.nio.file.Paths.get("..", "scripts", "plugins-retired.txt");
        if (!Files.isRegularFile(file)) {
            file = java.nio.file.Paths.get("scripts", "plugins-retired.txt");
        }
        java.util.Set<String> retired = PluginsManifestTool.parseRetired(Files.readString(file));
        assertTrue(retired.contains("acupoints"));
        assertTrue(retired.contains("calculator"));
        assertTrue(retired.contains("json-sql-formatter"));
        // 下架的外掛可以留著模組（原始碼保留），但不能再被打進預設種子，否則新安裝還是會帶著它。
        Path dist = file.getParent().getParent().resolve("client-dist").resolve("pom.xml");
        String pom = Files.readString(dist);
        int copy = pom.indexOf("<copy todir=" + (char) 34 + "$" + "{seed.dir}" + (char) 34);
        assertTrue("找不到種子複製設定", copy >= 0);
        String seedCopy = pom.substring(copy, pom.indexOf("</copy>", copy));
        Path pluginsDir = dist.getParent().getParent().resolve("plugins");
        for (String id : retired) {
            String dir = id.equals("json-sql-formatter") ? "formatter" : id;
            assertTrue("下架的外掛 " + id + " 不該再打進預設種子",
                    seedCopy.contains(dir + "/target/**") || !java.nio.file.Files.isDirectory(pluginsDir.resolve(dir)));
        }
    }
}
