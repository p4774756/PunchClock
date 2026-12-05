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
}