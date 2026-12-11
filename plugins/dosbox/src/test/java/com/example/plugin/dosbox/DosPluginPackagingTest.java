package com.example.plugin.dosbox;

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

/** 清單、ServiceLoader、授權檔要對得上；引擎不能用到 applet、javassist 等 Java 17/21 沒有或沒帶的類別。 */
public class DosPluginPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof DosPlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("dosbox", descriptor.id());
        assertEquals(plugin.id(), descriptor.id());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals("1.1.0", descriptor.version());
        assertEquals(5, descriptor.apiVersion());
        assertEquals("4.4.36", descriptor.minCoreVersion());
        assertEquals(5, plugin.apiVersion());
        assertTrue(plugin.fillsHeight());
        assertFalse(plugin.essential());
        assertEquals("plugin", plugin.navIconId());
        assertTrue(plugin.tabOrder() > 1060 && plugin.tabOrder() < 2000);
        for (String s : new String[] {plugin.displayName(), plugin.navLabel(), plugin.tooltip(), DosPanel.HINT,
                DosPanel.IDLE_TEXT}) {
            assertFalse(s, s.contains("打卡") || s.contains("出勤") || s.contains("簽到") || s.contains("新光")
                    || s.contains("小寶貝"));
        }
    }

    @Test
    public void licenseAndNoticeShipInJar() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/META-INF/LICENSE-jdosbox-GPL-2.0.txt")) {
            assertNotNull(in);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("GNU GENERAL PUBLIC LICENSE") && text.contains("Version 2"));
        }
        try (InputStream in = getClass().getResourceAsStream("/META-INF/NOTICE-dosbox.txt")) {
            assertNotNull(in);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("jDOSBox") && text.contains("GPL-2.0") && text.contains("不包含任何遊戲"));
        }
    }

    @Test
    public void engineHasNoAppletJavassistOrBundledRoms() throws Exception {
        Path classes = Paths.get(DosPlugin.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertTrue(Files.isDirectory(classes.resolve("jdos")));
        List<String> bad = new ArrayList<>();
        try (Stream<Path> s = Files.walk(classes)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".class")).collect(Collectors.toList())) {
                String body = new String(Files.readAllBytes(p), StandardCharsets.ISO_8859_1);
                for (String banned : new String[] {"java/applet/", "javassist/", "javazoom/", "sun/misc/", "sun/awt/"}) {
                    if (body.contains(banned)) {
                        bad.add(classes.relativize(p) + " → " + banned);
                    }
                }
            }
        }
        assertEquals(String.join("\n", bad), 0, bad.size());
        for (String rom : new String[] {"bios.bin", "vgabios.bin", "soundbank-min.gm"}) {
            assertFalse(rom, Files.exists(classes.resolve(rom)));
        }
        assertFalse(Files.exists(classes.resolve("jdos/gui/MainApplet.class")));
        assertFalse(Files.exists(classes.resolve("jdos/gui/MainFrame.class")));
    }

    @Test
    public void engineLoadsInItsOwnClassLoader() throws Exception {
        try (EngineLoader.Session a = EngineLoader.open(); EngineLoader.Session b = EngineLoader.open()) {
            assertNotNull(a.engine);
            assertTrue(a.engine.getClass().getClassLoader() != b.engine.getClass().getClassLoader());
            assertTrue(a.engine.getClass().getClassLoader() != DosPlugin.class.getClassLoader());
            // 外掛介面共用同一份，彼此才轉得過去
            assertEquals(DosEngine.class, a.engine.getClass().getInterfaces()[0]);
            assertFalse(a.engine.isRunning());
            assertTrue(a.engine.stop(10));
        }
    }
}
