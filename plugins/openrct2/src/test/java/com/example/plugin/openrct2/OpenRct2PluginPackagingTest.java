package com.example.plugin.openrct2;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginDescriptor;
import com.example.plugin.PluginSettings;
import com.example.plugin.PluginTheme;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.ui.StateColors;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JTable;
import java.awt.Color;
import java.awt.Component;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 外掛清單、ServiceLoader、公司中性文案與選取列狀態色對比度驗證。 */
public class OpenRct2PluginPackagingTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor d;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            d = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof OpenRct2Plugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("openrct2", d.id());
        assertEquals(plugin.id(), d.id());
        assertEquals("OpenRCT2 管理器", d.name());
        assertEquals(plugin.displayName(), d.name());
        assertEquals("games", d.category().toString().toLowerCase());
        assertEquals("1.0.1", d.version());
        assertEquals("4.4.36", d.minCoreVersion());
        assertEquals(5, d.apiVersion());
        assertEquals("gamepad", plugin.navIconId());
        assertTrue(PluginDescriptor.isValidVersion(d.version()));
        assertTrue(PluginDescriptor.isValidVersion(d.minCoreVersion()));
    }

    @Test
    public void metadataAndNeutralWording() {
        OpenRct2Plugin p = new OpenRct2Plugin();
        assertTrue(p.tabOrder() > 1090 && p.tabOrder() < 2000);
        assertTrue(p.fillsHeight());
        assertTrue(p.hasTab());
        assertFalse(p.essential());
        for (String text : new String[]{p.displayName(), p.navLabel(), p.tooltip(),
                OpenRct2Panel.STATUS_ENABLED, OpenRct2Panel.STATUS_DISABLED}) {
            assertFalse(text, text.contains("打卡"));
        }
    }

    @Test
    public void jsTableSelectedRowMaintainsWcagContrast() throws Exception {
        Path dataDir = temp.newFolder("openrct2-user").toPath();
        Path pluginDir = dataDir.resolve("plugin");
        Files.createDirectories(pluginDir);
        Files.writeString(pluginDir.resolve("demo.js"), "registerPlugin({});", StandardCharsets.UTF_8);

        PluginSettings settings = PluginSettings.inDir(temp.newFolder("settings").toPath());
        settings.putString(OpenRct2Panel.KEY_USER_DATA_DIR, dataDir.toString());

        PluginTheme darkTheme = new PluginTheme(
                new Color(0x0A, 0x0D, 0x12),
                new Color(0xF1, 0xF5, 0xF9),
                new Color(0x0D, 0x11, 0x18),
                new Color(0x00, 0x38, 0xA8),
                Color.WHITE,
                new Color(0x94, 0xA3, 0xB8));

        OpenRct2Panel panel = new OpenRct2Panel(settings, darkTheme, null, null);
        JTable jsTable = panel.jsTable();
        assertEquals(1, jsTable.getRowCount());
        Component cell = jsTable.getDefaultRenderer(Object.class)
                .getTableCellRendererComponent(jsTable, OpenRct2Panel.STATUS_ENABLED, true, false, 0, 1);
        double ratio = StateColors.contrast(cell.getForeground(), cell.getBackground());
        assertTrue("選取列狀態字對比度應 >= 4.5，實際：" + ratio, ratio >= StateColors.MIN_CONTRAST);
    }
}
