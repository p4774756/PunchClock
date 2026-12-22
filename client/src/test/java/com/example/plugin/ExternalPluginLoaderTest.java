package com.example.plugin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1361 外部外掛載入：相容的載入、壞掉或不相容的安靜略過。 */
public class ExternalPluginLoaderTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<String> logs = new ArrayList<>();

    private ExternalPluginLoader.Result load(Path dir, PluginManager manager) {
        return new ExternalPluginLoader(dir, "4.5.0", PluginApi.VERSION, PluginJars.hidingParent(),
                logs::add, false).loadAll(manager);
    }

    @Test
    public void loadsCompatiblePluginJar() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        PluginJars.write(dir.resolve("a.jar"), "demo-a", "示範 A", "1.2.3", "4.0.0", PluginApi.VERSION);
        PluginManager manager = new PluginManager(logs::add);

        ExternalPluginLoader.Result result = load(dir, manager);

        assertEquals(1, result.loaded().size());
        assertTrue(result.skipped().isEmpty());
        SysHelperPlugin plugin = manager.find("demo-a");
        assertNotNull(plugin);
        assertEquals("示範 A", plugin.displayName());
        assertEquals("1.2.3", result.loaded().get(0).descriptor().version());
        // 外掛類別來自 jar 自己的載入器，不是主程式
        assertFalse(plugin.getClass().getClassLoader() == getClass().getClassLoader());
    }

    @Test
    public void skipsIncompatibleAndBrokenJarsQuietly() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        PluginJars.write(dir.resolve("1-ok.jar"), "ok", "OK", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(dir.resolve("2-api.jar"), "too-new-api", "API", "1.0.0", "4.0.0", PluginApi.VERSION + 1);
        PluginJars.write(dir.resolve("3-core.jar"), "needs-core", "Core", "1.0.0", "9.0.0", PluginApi.VERSION);
        Files.write(dir.resolve("4-corrupt.jar"), "not a zip".getBytes(StandardCharsets.UTF_8));
        PluginJars.write(dir.resolve("5-nomanifest.jar"), null, true);
        PluginJars.write(dir.resolve("6-noclass.jar"), PluginJars.manifest("no-class", "N", "1.0.0", "", 2), false);
        PluginJars.write(dir.resolve("7-dup.jar"), "ok", "OK again", "1.0.1", "4.0.0", PluginApi.VERSION);
        PluginJars.write(dir.resolve("8-boom.jar"), "boom", "boom", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(dir.resolve("9-badid.jar"), PluginJars.manifest("Bad ID", "x", "1.0.0", "", 2), true);
        Files.write(dir.resolve("notes.txt"), "ignored".getBytes(StandardCharsets.UTF_8));
        PluginManager manager = new PluginManager(logs::add);

        ExternalPluginLoader.Result result = load(dir, manager);

        assertEquals(1, result.loaded().size());
        assertEquals("ok", result.loaded().get(0).descriptor().id());
        assertEquals("1.0.1", result.loaded().get(0).descriptor().version());
        assertEquals(8, result.skipped().size());
        String all = String.join("\n", result.skipped());
        assertTrue(all, all.contains("1-ok.jar：已有較新版 jar（7-dup.jar），略過舊檔"));
        assertTrue(all, all.contains("2-api.jar：需要外掛 API"));
        assertTrue(all, all.contains("3-core.jar：需要主程式 v9.0.0 以上"));
        assertTrue(all, all.contains("4-corrupt.jar：jar 檔損壞"));
        assertTrue(all, all.contains("5-nomanifest.jar：缺少外掛清單"));
        assertTrue(all, all.contains("6-noclass.jar：jar 內沒有登記外掛類別"));
        assertTrue(all, all.contains("8-boom.jar：外掛類別無法建立"));
        assertTrue(all, all.contains("9-badid.jar：外掛清單的 id 不合法"));
        assertEquals(1, manager.plugins().size());
    }

    @Test
    public void missingFolderLoadsNothing() {
        PluginManager manager = new PluginManager(logs::add);
        ExternalPluginLoader.Result result = load(tmp.getRoot().toPath().resolve("nope"), manager);
        assertTrue(result.loaded().isEmpty());
        assertTrue(result.skipped().isEmpty());
    }

    @Test
    public void loadJarSkipsDuplicateId() throws Exception {
        Path dir = tmp.newFolder("dup").toPath();
        PluginJars.write(dir.resolve("first.jar"), "dup-id", "One", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(dir.resolve("second.jar"), "dup-id", "Two", "1.0.1", "4.0.0", PluginApi.VERSION);
        PluginManager manager = new PluginManager(logs::add);
        ExternalPluginLoader loader = new ExternalPluginLoader(dir, "4.5.0", PluginApi.VERSION, PluginJars.hidingParent(),
                logs::add, false);

        assertTrue(loader.loadJar(dir.resolve("first.jar"), manager, null).success());
        ExternalPluginLoader.SingleLoadResult again = loader.loadJar(dir.resolve("second.jar"), manager, null);
        assertFalse(again.success());
        assertEquals(1, manager.plugins().size());
    }

    @Test
    public void loadJarClosesClassLoaderOnFailure() throws Exception {
        Path dir = tmp.newFolder("fail").toPath();
        PluginJars.write(dir.resolve("boom.jar"), "boom", "boom", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginManager manager = new PluginManager(logs::add);
        ExternalPluginLoader loader = new ExternalPluginLoader(dir, "4.5.0", PluginApi.VERSION, PluginJars.hidingParent(),
                logs::add, false);

        ExternalPluginLoader.SingleLoadResult result = loader.loadJar(dir.resolve("boom.jar"), manager, null);
        assertFalse(result.success());
        assertTrue(manager.find("boom") == null);
    }

    @Test
    public void devCoreVersionDoesNotBlockMinCore() {
        assertTrue(ExternalPluginLoader.isCoreNewEnough("dev", "9.0.0", false));
        assertTrue(ExternalPluginLoader.isCoreNewEnough("4.0.0", "9.0.0", true));
        assertFalse(ExternalPluginLoader.isCoreNewEnough("4.4.18", "4.4.19", false));
        assertTrue(ExternalPluginLoader.isCoreNewEnough("4.4.19", "4.4.19", false));
        assertTrue(ExternalPluginLoader.isCoreNewEnough("4.4.19", "", false));
    }
}
