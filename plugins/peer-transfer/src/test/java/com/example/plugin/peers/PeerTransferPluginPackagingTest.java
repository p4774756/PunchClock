package com.example.plugin.peers;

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

/** #1368 好友與傳檔外掛 jar 的清單與 ServiceLoader 登記要對得上，主程式才載得到。 */
public class PeerTransferPluginPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof PeerTransferPlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals(plugin.id(), descriptor.id());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals("新外掛要求 v3 核心", 3, descriptor.apiVersion());
        assertTrue(PluginDescriptor.isValidVersion(descriptor.version()));
        assertTrue(PluginDescriptor.isValidVersion(descriptor.minCoreVersion()));
    }
}
