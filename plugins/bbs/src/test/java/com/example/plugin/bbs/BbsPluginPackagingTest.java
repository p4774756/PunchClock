package com.example.plugin.bbs;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginDescriptor;
import com.example.plugin.SysHelperPlugin;
import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 清單與 ServiceLoader 對得上；文案中性；不播聲音（不碰 javax.sound／Toolkit.beep）。 */
public class BbsPluginPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof BbsPlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("bbs", descriptor.id());
        assertEquals(plugin.id(), descriptor.id());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals("1.0.0", descriptor.version());
        assertEquals(5, descriptor.apiVersion());
        assertEquals("4.4.36", descriptor.minCoreVersion());
        assertEquals(5, plugin.apiVersion());
        assertTrue(plugin.fillsHeight());
        assertFalse(plugin.essential());
        assertEquals("plugin", plugin.navIconId());
        assertTrue(plugin.tabOrder() > 1080 && plugin.tabOrder() < 2000);
        for (String s : new String[] {plugin.displayName(), plugin.navLabel(), plugin.tooltip(), BbsPanel.HINT,
                BbsPanel.IDLE_TEXT, BbsPanel.CLOSED_TEXT}) {
            assertFalse(s, s.contains("打卡") || s.contains("出勤") || s.contains("簽到") || s.contains("新光")
                    || s.contains("小寶貝"));
        }
    }

    @Test
    public void neverPlaysSound() throws Exception {
        Path classes = Paths.get(BbsPlugin.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> bad = new ArrayList<>();
        try (Stream<Path> s = Files.walk(classes)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".class")).collect(Collectors.toList())) {
                String body = new String(Files.readAllBytes(p), StandardCharsets.ISO_8859_1);
                for (String banned : new String[] {"javax/sound/", "beep", "JOptionPane", "toFront"}) {
                    if (body.contains(banned)) {
                        bad.add(classes.relativize(p) + " → " + banned);
                    }
                }
            }
        }
        assertEquals(String.join("\n", bad), 0, bad.size());
    }
}
