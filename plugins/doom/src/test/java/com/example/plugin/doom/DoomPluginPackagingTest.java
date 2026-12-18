package com.example.plugin.doom;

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
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 確認毀滅戰士外掛清單、ServiceLoader 登記正確，且引擎原始碼不含任何 System.exit 呼叫。 */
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
        assertEquals(DoomPlugin.ID, plugin.id());
        assertEquals(plugin.id(), descriptor.id());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals(5, descriptor.apiVersion());
        assertTrue(PluginDescriptor.isValidVersion(descriptor.version()));
        assertTrue(PluginDescriptor.isValidVersion(descriptor.minCoreVersion()));
    }

    @Test
    public void noSystemExitCallsInMainSources() throws Exception {
        Path srcMain = Paths.get("src", "main", "java");
        if (!Files.isDirectory(srcMain)) {
            srcMain = Paths.get("plugins", "doom", "src", "main", "java");
        }
        assertTrue("找不到 src/main/java", Files.isDirectory(srcMain));
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(srcMain)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String trimmed = lines.get(i).trim();
                    if (trimmed.startsWith("//") || trimmed.startsWith("*")) {
                        continue;
                    }
                    if (trimmed.contains("System.exit(")) {
                        offenders.add(p + ":" + (i + 1) + ": " + trimmed);
                    }
                }
            }
        }
        assertTrue("不允許在內嵌引擎中呼叫 System.exit：" + offenders, offenders.isEmpty());
    }
}
