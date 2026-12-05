package com.example.plugin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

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
}