package com.example.plugin.gb;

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

/** #1668 清單、ServiceLoader、授權檔要對得上；核心不能帶開機 ROM、除錯器或外部依賴。 */
public class GbPluginPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof GbPlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("gb", descriptor.id());
        assertEquals(plugin.id(), descriptor.id());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals("1.0.0", descriptor.version());
        assertEquals(5, descriptor.apiVersion());
        assertEquals("4.4.36", descriptor.minCoreVersion());
        assertEquals(5, plugin.apiVersion());
        assertTrue(plugin.fillsHeight());
        assertFalse(plugin.essential());
        assertTrue(plugin.tabOrder() > 1080 && plugin.tabOrder() < 2000);
        for (String s : new String[] {plugin.displayName(), plugin.navLabel(), plugin.tooltip(), GbPanel.HINT,
                GbPanel.IDLE_TEXT, GbPanel.PAUSED_OVERLAY, GbPanel.TIP_CLOUD_OFF, GbPanel.TIP_PROFILE,
                GbPanel.TIP_LIBRARY, GbPanel.LIBRARY_OFFLINE}) {
            assertFalse(s, s.contains("打卡") || s.contains("出勤") || s.contains("簽到") || s.contains("新光")
                    || s.contains("小寶貝"));
        }
        assertTrue(GbPanel.HINT.contains("Z") && GbPanel.HINT.contains("P"));
    }

    @Test
    public void licenseAndNoticeShipInJar() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/META-INF/LICENSE-coffee-gb-MIT.txt")) {
            assertNotNull(in);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("MIT License") && text.contains("Rękawek"));
        }
        try (InputStream in = getClass().getResourceAsStream("/META-INF/NOTICE-gb.txt")) {
            assertNotNull(in);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("Coffee GB") && text.contains("MIT") && text.contains("不包含任何遊戲"));
        }
    }

    @Test
    public void coreHasNoBootRomDebuggerOrExternalDeps() throws Exception {
        Path classes = Paths.get(GbPlugin.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path core = classes.resolve("eu/rekawek/coffeegb");
        assertTrue(Files.isDirectory(core));
        assertFalse(Files.exists(core.resolve("memory/BootRom.class")));
        assertFalse(Files.exists(core.resolve("debug")));
        assertFalse(Files.exists(core.resolve("gui")));
        assertFalse(Files.exists(core.resolve("Main.class")));
        List<String> bad = new ArrayList<>();
        try (Stream<Path> s = Files.walk(classes)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".class")).collect(Collectors.toList())) {
                String body = new String(Files.readAllBytes(p), StandardCharsets.ISO_8859_1);
                for (String banned : new String[] {"com/google/common/", "org/slf4j/", "org/apache/commons/",
                        "org/jline/", "sun/misc/", "java/applet/"}) {
                    if (body.contains(banned)) {
                        bad.add(classes.relativize(p) + " → " + banned);
                    }
                }
            }
        }
        assertEquals(String.join("\n", bad), 0, bad.size());
        try (Stream<Path> s = Files.walk(classes)) {
            assertFalse("不能內附 ROM", s.anyMatch(f -> {
                String n = f.getFileName().toString().toLowerCase();
                return n.endsWith(".gb") || n.endsWith(".gbc") || n.endsWith(".bin");
            }));
        }
    }
}
