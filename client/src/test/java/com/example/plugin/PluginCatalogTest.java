package com.example.plugin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PluginCatalogTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static PluginsManifest sampleManifest() {
        return PluginsManifest.parse("{\"schema\":1,\"core\":{\"version\":\"4.5.0\",\"sourceDigest\":\""
                + "a".repeat(64) + "\"},\"plugins\":[{\"id\":\"pdf-tagger\",\"name\":\"PDF 標籤\",\"version\":\"1.0.0\","
                + "\"minCoreVersion\":\"4.0.0\",\"apiVersion\":2,\"url\":\"https://github.com/p4774756/PunchClock/"
                + "releases/download/v4.5.0/syshelper-plugin-pdf-tagger.jar\",\"sha256\":"
                + "\"" + "b".repeat(64) + "\",\"size\":100}]}");
    }

    @Test
    public void scanClassifiesOfficialRemovedAndDiscoveredCustom() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginFolderState state = folder.state();
        PluginJars.write(folder.jarFor("custom-tool"), "custom-tool", "自製工具", "1.0.0", "4.0.0", PluginApi.VERSION);

        state.markOfficialRemoved("pdf-tagger");
        state.markKnown(Set.of("pdf-tagger"));

        PluginCatalog.ScanInput input = new PluginCatalog.ScanInput(sampleManifest(),
                Map.of("custom-tool", folder.jarFor("custom-tool")), state, Map.of());
        List<PluginCatalog.Row> rows = PluginCatalog.scan(input);

        PluginCatalog.Row removed = rows.stream().filter(r -> "pdf-tagger".equals(r.id)).findFirst().orElseThrow();
        assertEquals(PluginCatalog.RowKind.OFFICIAL_REMOVED, removed.kind);
        assertTrue(removed.official);

        PluginCatalog.Row custom = rows.stream().filter(r -> "custom-tool".equals(r.id)).findFirst().orElseThrow();
        assertEquals(PluginCatalog.RowKind.DISCOVERED_NEW, custom.kind);
        assertFalse(custom.official);
    }

    @Test
    public void upgradeApprovesExistingJarsAndAllowsLoad() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJars.write(folder.jarFor("pixel-aquarium"), "pixel-aquarium", "像素水族箱", "1.0.0", "4.0.0",
                PluginApi.VERSION);

        folder.ensureApprovalBaseline();
        assertTrue(folder.state().shouldLoadCustom("pixel-aquarium"));
        assertTrue(PluginCatalog.shouldLoadJar("pixel-aquarium", false, folder.state()));
    }

    @Test
    public void classifySkippedCustom() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolderState state = new PluginFolderState(dir);
        state.skip("custom-x");
        assertEquals(PluginCatalog.RowKind.DISCOVERED_SKIPPED, PluginCatalog.classifyCustom("custom-x", state));
    }

    private ClassLoader seedLoader(String... idVersion) throws Exception {
        Path root = tmp.newFolder().toPath();
        Path seedDir = root.resolve("seed-plugins");
        Files.createDirectories(seedDir);
        StringBuilder index = new StringBuilder();
        for (String pair : idVersion) {
            String[] p = pair.split("@");
            String file = PluginFolder.jarFileName(p[0]);
            PluginJars.write(seedDir.resolve(file), p[0], "外掛 " + p[0], p[1], "4.0.0", PluginApi.VERSION);
            index.append(file).append('\n');
        }
        Files.write(seedDir.resolve("index.txt"), index.toString().getBytes(StandardCharsets.UTF_8));
        return new URLClassLoader(new URL[]{root.toUri().toURL()}, null);
    }

    /** #1415：沒有快取清單時，內建種子 id 仍視為官方；舊版移除的官方外掛仍列為已移除。 */
    @Test
    public void withoutCachedManifestBundledJarIsOfficialAndLegacyRemovedListed() throws Exception {
        ClassLoader seeds = seedLoader("pixel-aquarium@1.0.0", "pdf-tagger@2.0.0");
        Map<String, PluginDescriptor> bundled = PluginFolder.bundledSeedDescriptors(seeds);

        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginFolderState state = folder.state();
        PluginJars.write(folder.jarFor("pixel-aquarium"), "pixel-aquarium", "像素水族箱", "1.0.0", "4.0.0",
                PluginApi.VERSION);
        state.markKnown(Set.of("pdf-tagger"));

        PluginCatalog.ScanInput input = new PluginCatalog.ScanInput(null,
                Map.of("pixel-aquarium", folder.jarFor("pixel-aquarium")), state, Map.of(),
                bundled.keySet(), bundled);
        List<PluginCatalog.Row> rows = PluginCatalog.scan(input);

        PluginCatalog.Row aquarium = rows.stream().filter(r -> "pixel-aquarium".equals(r.id)).findFirst()
                .orElseThrow();
        assertTrue(aquarium.official);

        PluginCatalog.Row removed = rows.stream().filter(r -> "pdf-tagger".equals(r.id)).findFirst().orElseThrow();
        assertEquals(PluginCatalog.RowKind.OFFICIAL_REMOVED, removed.kind);
        assertTrue(removed.official);
    }

    /** 精簡版／舊版升級上來：資料夾是空的，清單裡的官方外掛要列成「可安裝」，使用者才找得到。 */
    @Test
    public void neverInstalledOfficialPluginsAreListedAsAvailable() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        List<PluginCatalog.Row> rows = PluginCatalog.scan(new PluginCatalog.ScanInput(sampleManifest(), Map.of(),
                folder.state(), Map.of()));
        assertEquals(1, rows.size());
        assertEquals(PluginCatalog.RowKind.OFFICIAL_AVAILABLE, rows.get(0).kind);
        assertEquals("pdf-tagger", rows.get(0).id);
        assertTrue(rows.get(0).official);
        assertEquals("v1.0.0", rows.get(0).version);
    }

    @Test
    public void installedOrRemovedOfficialPluginsAreNotListedAsAvailable() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJars.write(folder.jarFor("pdf-tagger"), "pdf-tagger", "PDF 標籤", "1.0.0", "4.0.0", PluginApi.VERSION);
        List<PluginCatalog.Row> installed = PluginCatalog.scan(new PluginCatalog.ScanInput(sampleManifest(),
                Map.of("pdf-tagger", folder.jarFor("pdf-tagger")), folder.state(), Map.of()));
        assertEquals(PluginCatalog.RowKind.ACTIVE, installed.get(0).kind);

        PluginFolder other = new PluginFolder(tmp.getRoot().toPath().resolve("plugins2"), s -> { });
        other.state().markOfficialRemoved("pdf-tagger");
        List<PluginCatalog.Row> removed = PluginCatalog.scan(new PluginCatalog.ScanInput(sampleManifest(), Map.of(),
                other.state(), Map.of()));
        assertEquals(PluginCatalog.RowKind.OFFICIAL_REMOVED, removed.get(0).kind);
    }

    @Test
    public void setManifestWritesCachedJsonForRestart() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginManager manager = new PluginManager(s -> { });
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, manager, null);
        String raw = sampleManifestJson();
        coordinator.setManifest(PluginsManifest.parse(raw), raw);
        assertFalse(folder.state().cachedManifestJson().isEmpty());
    }

    private static String sampleManifestJson() {
        return "{\"schema\":1,\"core\":{\"version\":\"4.5.0\",\"sourceDigest\":\""
                + "a".repeat(64) + "\"},\"plugins\":[{\"id\":\"pdf-tagger\",\"name\":\"PDF 標籤\",\"version\":\"1.0.0\","
                + "\"minCoreVersion\":\"4.0.0\",\"apiVersion\":2,\"url\":\"https://github.com/p4774756/PunchClock/"
                + "releases/download/v4.5.0/syshelper-plugin-pdf-tagger.jar\",\"sha256\":"
                + "\"" + "b".repeat(64) + "\",\"size\":100}]}";
    }

    /** #1418：無快取、無網路清單時，種子官方 id 的已移除外掛仍為 OFFICIAL_REMOVED。 */
    @Test
    public void removedOfficialWithoutManifestOrCacheUsesSeedList() throws Exception {
        ClassLoader seeds = seedLoader("pdf-tagger@1.0.0");
        Map<String, PluginDescriptor> bundled = PluginFolder.bundledSeedDescriptors(seeds);

        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginFolderState state = folder.state();
        state.markOfficialRemoved("pdf-tagger");
        state.markKnown(Set.of("pdf-tagger"));
        assertTrue(state.cachedManifestJson().isEmpty());

        PluginCatalog.ScanInput input = new PluginCatalog.ScanInput(null, Map.of(), state, Map.of(),
                bundled.keySet(), bundled);
        PluginCatalog.Row removed = PluginCatalog.scan(input).stream().filter(r -> "pdf-tagger".equals(r.id))
                .findFirst().orElseThrow();
        assertEquals(PluginCatalog.RowKind.OFFICIAL_REMOVED, removed.kind);
        assertEquals("v1.0.0", removed.version);
    }

    @Test
    public void obsoleteWebActionIdNotShownAsRemovedOfficial() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginFolderState state = folder.state();
        state.markOfficialRemoved(PluginJarNames.LEGACY_WEB_ACTION_ID);
        state.markKnown(Set.of(PluginJarNames.LEGACY_WEB_ACTION_ID));
        PluginCatalog.ScanInput input = new PluginCatalog.ScanInput(sampleManifest(), Map.of(), state, Map.of());
        assertFalse(PluginCatalog.scan(input).stream().anyMatch(r -> PluginJarNames.LEGACY_WEB_ACTION_ID.equals(r.id)));
    }

    private static PluginsManifest manifestWith(String id, String name, String version) {
        return PluginsManifest.parse("{\"schema\":1,\"core\":{\"version\":\"4.5.0\",\"sourceDigest\":\""
                + "a".repeat(64) + "\"},\"plugins\":[{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"version\":\""
                + version + "\",\"minCoreVersion\":\"4.0.0\",\"apiVersion\":2,\"url\":\"https://github.com/p4774756/"
                + "PunchClock/releases/download/v4.5.0/syshelper-plugin-" + id + ".jar\",\"sha256\":\"" + "b".repeat(64)
                + "\",\"size\":100}]}");
    }

    /** #1559：已安裝的舊版 jar 顯示自己的版本，不是清單上的最新版。 */
    @Test
    public void installedRowShowsJarVersionNotManifestVersion() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJars.write(folder.jarFor("pixel-aquarium"), "pixel-aquarium", "像素水族箱", "1.7.0", "4.0.0",
                PluginApi.VERSION);
        folder.ensureApprovalBaseline();

        PluginCatalog.ScanInput input = new PluginCatalog.ScanInput(manifestWith("pixel-aquarium", "像素水族箱", "1.8.0"),
                Map.of("pixel-aquarium", folder.jarFor("pixel-aquarium")), folder.state(), Map.of());
        PluginCatalog.Row row = PluginCatalog.scan(input).stream()
                .filter(r -> "pixel-aquarium".equals(r.id)).findFirst().orElseThrow();

        assertEquals("v1.7.0", row.version);
        assertTrue(row.official);
    }

    /** #1559：已載入的外掛列同樣用 jar 自己的版本。 */
    @Test
    public void loadedRowShowsJarVersionNotManifestVersion() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJars.write(folder.jarFor("pixel-aquarium"), "pixel-aquarium", "像素水族箱", "1.7.0", "4.0.0",
                PluginApi.VERSION);
        SysHelperPlugin loaded = new SysHelperPlugin() {
            @Override
            public String id() {
                return "pixel-aquarium";
            }

            @Override
            public String displayName() {
                return "像素水族箱";
            }

            @Override
            public int tabOrder() {
                return 100;
            }

            @Override
            public javax.swing.JComponent createPanel(PluginContext context) {
                return new javax.swing.JPanel();
            }
        };

        PluginCatalog.ScanInput input = new PluginCatalog.ScanInput(manifestWith("pixel-aquarium", "像素水族箱", "1.8.0"),
                Map.of("pixel-aquarium", folder.jarFor("pixel-aquarium")), folder.state(),
                Map.of("pixel-aquarium", loaded));
        PluginCatalog.Row row = PluginCatalog.scan(input).stream()
                .filter(r -> "pixel-aquarium".equals(r.id)).findFirst().orElseThrow();

        assertEquals(PluginCatalog.RowKind.ACTIVE, row.kind);
        assertEquals("v1.7.0", row.version);
    }
}
