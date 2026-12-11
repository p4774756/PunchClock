package com.example.plugin.gzdoom;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginDescriptor;
import com.example.plugin.SysHelperPlugin;
import org.junit.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1727 清單、ServiceLoader 對得上；選裝、可獨立發版；文案中性。 */
public class GzdoomPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof GzdoomPlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("gzdoom", descriptor.id());
        assertEquals(plugin.id(), descriptor.id());
        assertEquals("毀滅戰士", descriptor.name());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals("1.0.0", descriptor.version());
        assertEquals(5, descriptor.apiVersion());
        assertEquals("4.4.36", descriptor.minCoreVersion());
        assertEquals(5, plugin.apiVersion());
        assertTrue(plugin.fillsHeight());
        assertFalse("選裝外掛：失敗不拖垮主程式", plugin.essential());
        assertTrue("排在工具類外掛裡", plugin.tabOrder() > 1095 && plugin.tabOrder() < 2000);
    }

    @Test
    public void copyIsNeutral() {
        List<String> texts = new ArrayList<>(List.of(GzdoomPlugin.TITLE, GzdoomPlugin.TOOLTIP, GzdoomPanel.IDLE_TEXT,
                GzdoomPanel.TIP_CLOUD_OFF, GzdoomPanel.NO_IWAD_TEXT, GzdoomPanel.SUMMARY, GzdoomPanel.CANCEL_TEXT,
                GzdoomPanel.CANCELLED_TEXT));
        texts.addAll(Iwads.KNOWN.values());
        for (String s : texts) {
            assertFalse(s, s.contains("打卡") || s.contains("出勤") || s.contains("簽到") || s.contains("新光")
                    || s.contains("小寶貝"));
        }
    }

    @Test
    public void releaseNotesHaveThisVersion() throws Exception {
        String notes = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("RELEASE_NOTES.md")),
                java.nio.charset.StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertTrue(notes.startsWith("## 1.0.0\n\n- "));
    }
}
