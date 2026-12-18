package com.example.plugin.openrct2;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class JsPluginManagerTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void listAndToggleJsPluginsSafely() throws Exception {
        Path pluginDir = temp.newFolder("plugin").toPath();
        Path active = pluginDir.resolve("price-manager.js");
        Path disabled = pluginDir.resolve("benchwarmer.js.disabled");
        Files.writeString(active, "registerPlugin({});", StandardCharsets.UTF_8);
        Files.writeString(disabled, "registerPlugin({});", StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("README.md"), "ignore", StandardCharsets.UTF_8);

        List<JsPluginManager.JsPluginEntry> list = JsPluginManager.listPlugins(pluginDir);
        assertEquals(2, list.size());
        assertEquals("benchwarmer.js", list.get(0).displayName());
        assertFalse(list.get(0).enabled());
        assertEquals("price-manager.js", list.get(1).displayName());
        assertTrue(list.get(1).enabled());

        // 停用啟用中的插件
        Path movedDisabled = JsPluginManager.toggle(list.get(1));
        assertEquals("price-manager.js.disabled", movedDisabled.getFileName().toString());
        assertTrue(Files.isRegularFile(movedDisabled));
        assertFalse(Files.exists(active));

        // 啟用已停用的插件
        Path movedEnabled = JsPluginManager.toggle(list.get(0));
        assertEquals("benchwarmer.js", movedEnabled.getFileName().toString());
        assertTrue(Files.isRegularFile(movedEnabled));
        assertFalse(Files.exists(disabled));
    }

    @Test
    public void setEnabledRefusesToOverwriteExistingTarget() throws Exception {
        Path pluginDir = temp.newFolder("plugin-collision").toPath();
        Path a = pluginDir.resolve("dup.js");
        Path b = pluginDir.resolve("dup.js.disabled");
        Files.writeString(a, "v1", StandardCharsets.UTF_8);
        Files.writeString(b, "v2", StandardCharsets.UTF_8);

        try {
            JsPluginManager.setEnabled(a, false);
            fail("應拒絕覆寫既有檔案");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("已存在"));
        }
        assertEquals("v1", Files.readString(a, StandardCharsets.UTF_8));
        assertEquals("v2", Files.readString(b, StandardCharsets.UTF_8));
    }
}
