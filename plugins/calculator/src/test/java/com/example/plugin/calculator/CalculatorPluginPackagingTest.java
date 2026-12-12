package com.example.plugin.calculator;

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

/** #1361 外掛清單與 ServiceLoader 登記要對得上；#1792 計算機的 id、分類、排序與公司中性文案。 */
public class CalculatorPluginPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor d;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            d = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof CalculatorPlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("calculator", d.id());
        assertEquals(plugin.id(), d.id());
        assertEquals("計算機", d.name());
        assertEquals(plugin.displayName(), d.name());
        assertEquals("tools", d.category().toString().toLowerCase());
        assertEquals("1.0.0", d.version());
        assertEquals("切換鈕用到 4.4.44 才有的 CandyButton.setSunken", "4.4.44", d.minCoreVersion());
        assertTrue(d.apiVersion() >= 2 && d.apiVersion() <= PluginApi.VERSION);
        assertTrue(PluginDescriptor.isValidVersion(d.version()));
        assertTrue(PluginDescriptor.isValidVersion(d.minCoreVersion()));
    }

    @Test
    public void metadataAndNeutralWording() {
        CalculatorPlugin p = new CalculatorPlugin();
        assertEquals(1060, p.tabOrder());
        assertTrue("排在穴位查找之後、第三方外掛之前", p.tabOrder() > 1050 && p.tabOrder() < 2000);
        assertTrue(p.fillsHeight());
        assertTrue(p.hasTab());
        assertFalse(p.essential());
        for (String text : new String[]{p.displayName(), p.navLabel(), p.tooltip(), CalculatorPanel.COPY_LABEL,
                CalculatorPanel.HISTORY_OPEN, CalculatorPanel.HISTORY_CLEAR}) {
            assertFalse(text, text.contains("打卡"));
        }
    }
}
