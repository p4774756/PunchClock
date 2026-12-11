package com.example.plugin.quote;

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

/** 外掛 jar 的清單與 ServiceLoader 登記要對得上；可見文字保持中性。 */
public class QuotePluginPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof QuotePlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("quote", descriptor.id());
        assertEquals(plugin.id(), descriptor.id());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals("1.3.0", descriptor.version());
        assertEquals(5, descriptor.apiVersion());
        assertEquals("4.4.36", descriptor.minCoreVersion());
        assertEquals(5, plugin.apiVersion());
        assertTrue(descriptor.apiVersion() >= 2 && descriptor.apiVersion() <= PluginApi.VERSION);
        assertTrue(plugin.tabOrder() > 1050 && plugin.tabOrder() < 2000);
        for (String s : new String[] {plugin.displayName(), plugin.navLabel(), plugin.tooltip()}) {
            assertFalse(s, s.contains("打卡") || s.contains("出勤") || s.contains("新光") || s.contains("小寶貝"));
        }
    }
}
