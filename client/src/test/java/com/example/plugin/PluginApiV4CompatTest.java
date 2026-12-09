package com.example.plugin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1557／#1581 外掛 API 升到 v5（新方法都有預設實作）：舊版 API（1 到 4）的外掛照樣載入，比 v5 新的才略過。 */
public class PluginApiV4CompatTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void olderApiPluginsStillLoadOnCurrentHost() throws Exception {
        assertEquals(5, PluginApi.VERSION);
        Path dir = tmp.newFolder("plugins").toPath();
        PluginJars.write(dir.resolve("1.jar"), "api-two", "二", "1.0.0", "4.0.0", 2);
        PluginJars.write(dir.resolve("2.jar"), "api-three", "三", "1.0.0", "4.0.0", 3);
        PluginJars.write(dir.resolve("3.jar"), "api-four", "四", "1.0.0", "4.0.0", 4);
        PluginJars.write(dir.resolve("4.jar"), "api-five", "五", "1.0.0", "4.0.0", 5);
        PluginJars.write(dir.resolve("5.jar"), "api-six", "六", "1.0.0", "4.0.0", 6);
        List<String> logs = new ArrayList<>();
        PluginManager manager = new PluginManager(logs::add);
        ExternalPluginLoader.Result result = new ExternalPluginLoader(dir, "4.5.0", PluginApi.VERSION,
                PluginJars.hidingParent(), logs::add, false).loadAll(manager);
        assertEquals(4, result.loaded().size());
        assertEquals(1, result.skipped().size());
        assertTrue(result.skipped().get(0), result.skipped().get(0).contains("5.jar"));
    }
}
