package com.example.plugin.doom;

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

/** #1644 外掛清單、ServiceLoader 登記與授權檔都要對得上。 */
public class DoomPluginPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof DoomPlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("doom", plugin.id());
        assertEquals(plugin.id(), descriptor.id());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals(5, descriptor.apiVersion());
        assertEquals(descriptor.apiVersion(), plugin.apiVersion());
        assertTrue(PluginDescriptor.isValidVersion(descriptor.version()));
        assertTrue(PluginDescriptor.isValidVersion(descriptor.minCoreVersion()));
        assertTrue(plugin.fillsHeight());
        assertEquals("工具頁用核心的遊戲手把圖示（舊主程式退回通用圖示）", "plugin", plugin.navIconId());
    }

    @Test
    public void licenseAndNoticeShipInsideTheJar() throws Exception {
        for (String name : new String[] {"META-INF/LICENSE-mochadoom.txt", "META-INF/NOTICE-doom.txt"}) {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(name)) {
                assertNotNull("缺少 " + name, in);
            }
        }
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("META-INF/LICENSE-mochadoom.txt")) {
            String text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(text.contains("GNU GENERAL PUBLIC LICENSE"));
        }
    }

    @Test
    public void copyStaysCompanyNeutral() {
        for (String s : new String[] {DoomPlugin.TITLE, DoomPlugin.NAV_LABEL, DoomPlugin.TOOLTIP, KeyMapper.LEGEND,
                DoomPanel.HINT_IDLE, DoomPanel.HINT_PAUSED}) {
            assertFalse(s, s.contains("打卡"));
            assertFalse(s, s.contains("出勤"));
        }
    }
}
