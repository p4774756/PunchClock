package com.example.plugin.formatter;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginDescriptor;
import com.example.plugin.SysHelperPlugin;
import org.junit.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1361 外掛 jar 的清單與 ServiceLoader 登記要對得上，主程式才載得到。 */
public class FormatterPluginPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof FormatterPlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals(plugin.id(), descriptor.id());
        assertEquals(plugin.displayName(), descriptor.name());
        assertTrue("舊外掛維持原 apiVersion，核心向下相容", descriptor.apiVersion() >= 2 && descriptor.apiVersion() <= PluginApi.VERSION);
        assertEquals("1.1.0", descriptor.version());
        assertTrue(PluginDescriptor.isValidVersion(descriptor.version()));
        assertTrue(PluginDescriptor.isValidVersion(descriptor.minCoreVersion()));
    }
}
