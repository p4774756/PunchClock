package com.example.plugin.classicgames;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginDescriptor;
import com.example.plugin.SysHelperPlugin;
import org.junit.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 清單、ServiceLoader 對得上；文案中性；《重裝武力》的雲端代號與平台支援（#1726）。 */
public class ClassicGamesPackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof ClassicGamesPlugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("classicgames", descriptor.id());
        assertEquals(plugin.id(), descriptor.id());
        assertEquals("重裝武力", descriptor.name());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals("1.4.1", descriptor.version());
        assertEquals(5, descriptor.apiVersion());
        assertEquals("4.4.36", descriptor.minCoreVersion());
        assertEquals(5, plugin.apiVersion());
        assertTrue(plugin.fillsHeight());
        assertFalse("選裝外掛：失敗不拖垮主程式", plugin.essential());
        assertTrue("排在工具類外掛裡", plugin.tabOrder() > 1090 && plugin.tabOrder() < 2000);
        assertTrue(plugin.tooltip(), plugin.tooltip().contains("重裝武力"));
    }

    @Test
    public void copyIsNeutral() {
        NativeGameDescriptor g = new SeriousSamGame();
        List<String> texts = new ArrayList<>(List.of(ClassicGamesPlugin.TITLE, ClassicGamesPlugin.TOOLTIP,
                ClassicGamesPanel.IDLE_TEXT, ClassicGamesPanel.TIP_CLOUD_OFF, ClassicGamesPanel.NEED_VARIANT_TEXT,
                ClassicGamesPanel.CANCEL_TEXT, ClassicGamesPanel.CANCELLING_TEXT, ClassicGamesPanel.CANCELLED_TEXT,
                g.title(), g.summary(), g.dataButtonText(), g.dataEmptyText()));
        for (String[] v : g.variantChoices()) {
            texts.add(v[1]);
        }
        for (String s : texts) {
            assertFalse(s, s.contains("打卡") || s.contains("出勤") || s.contains("簽到") || s.contains("新光")
                    || s.contains("小寶貝"));
        }
    }

    @Test
    public void seriousSamSlotsAndPlatforms() {
        NativeGameDescriptor g = new SeriousSamGame();
        assertEquals("serioussam", g.id());
        assertEquals("重裝武力", g.title());
        assertEquals(NativeGameDescriptor.VARIANT_AUTO, g.variantChoices().get(0)[0]);
        assertEquals("還不知道版本時沒有雲端代號", null, g.cloudSlot(NativeGameDescriptor.VARIANT_AUTO));
        Set<String> slots = new HashSet<>();
        for (String[] v : g.variantChoices().subList(1, g.variantChoices().size())) {
            String slot = g.cloudSlot(v[0]);
            assertNotNull(v[0], slot);
            assertTrue(slot, slots.add(slot));
            assertTrue(slot, slot.matches("[A-Za-z0-9._-]{1,64}"));
        }
        assertEquals(Set.of("native-serioussam-tfe", "native-serioussam-tse"), slots);
        assertFalse("支援 macOS Intel", g.assetPatterns(Platform.MAC_X64).isEmpty());
        assertFalse("支援 Windows x64", g.assetPatterns(Platform.WINDOWS_X64).isEmpty());
    }

    @Test
    public void removedGamesAndRelayAreGone() {
        for (String cls : new String[] {"DevilutionXGame", "OpenLF2Game", "FreeData", "FreeDataDownloader",
                "RelaySection", "GameRelay", "RelayLink", "GameRegistry", "IniFile"}) {
            try {
                Class.forName("com.example.plugin.classicgames." + cls);
                throw new AssertionError(cls + " 應該已移除（#1726）");
            } catch (ClassNotFoundException expected) {
                // 已移除
            }
        }
    }
}
