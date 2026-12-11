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

/** 清單、ServiceLoader 對得上；文案中性；遊戲清單代號不重複。 */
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
        assertEquals("經典遊戲", descriptor.name());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals("1.2.0", descriptor.version());
        assertEquals(5, descriptor.apiVersion());
        assertEquals("4.4.36", descriptor.minCoreVersion());
        assertEquals(5, plugin.apiVersion());
        assertTrue(plugin.fillsHeight());
        assertFalse("選裝外掛：失敗不拖垮主程式", plugin.essential());
        assertTrue("排在工具類外掛裡", plugin.tabOrder() > 1090 && plugin.tabOrder() < 2000);
    }

    @Test
    public void copyIsNeutral() {
        List<String> texts = new ArrayList<>(List.of(ClassicGamesPlugin.TITLE, ClassicGamesPlugin.TOOLTIP,
                ClassicGamesPanel.IDLE_TEXT, ClassicGamesPanel.TIP_CLOUD_OFF, ClassicGamesPanel.NEED_VARIANT_TEXT));
        for (NativeGameDescriptor g : GameRegistry.all()) {
            texts.add(g.title());
            texts.add(g.summary());
            texts.add(g.dataButtonText());
            texts.add(g.dataEmptyText());
            for (String[] v : g.variantChoices()) {
                texts.add(v[1]);
            }
        }
        for (String s : texts) {
            assertFalse(s, s.contains("打卡") || s.contains("出勤") || s.contains("簽到") || s.contains("新光")
                    || s.contains("小寶貝"));
        }
    }

    @Test
    public void registryIdsAndSlotsAreUnique() {
        Set<String> ids = new HashSet<>();
        Set<String> slots = new HashSet<>();
        Set<String> homes = new HashSet<>();
        for (NativeGameDescriptor g : GameRegistry.all()) {
            assertTrue(g.id(), g.id().matches("[a-z0-9-]+"));
            assertTrue(ids.add(g.id()));
            List<String> gameSlots = new ArrayList<>();
            if (g.variantChoices().isEmpty()) {
                gameSlots.add(g.cloudSlot());
            } else {
                assertEquals(NativeGameDescriptor.VARIANT_AUTO, g.variantChoices().get(0)[0]);
                assertEquals("還不知道版本時沒有雲端代號", null, g.cloudSlot(NativeGameDescriptor.VARIANT_AUTO));
                for (String[] v : g.variantChoices().subList(1, g.variantChoices().size())) {
                    gameSlots.add(g.cloudSlot(v[0]));
                }
            }
            for (String slot : gameSlots) {
                assertNotNull(g.id(), slot);
                assertTrue(slot, slots.add(slot));
                assertTrue(slot, slot.matches("[A-Za-z0-9._-]{1,64}"));
            }
            assertTrue(homes.add(g.homeDirName()));
            assertEquals(g, GameRegistry.byId(g.id()));
            assertFalse("至少支援 macOS Intel", g.assetPatterns(Platform.MAC_X64).isEmpty());
            assertFalse("至少支援 Windows x64", g.assetPatterns(Platform.WINDOWS_X64).isEmpty());
        }
        assertEquals(DevilutionXGame.ID, GameRegistry.all().get(0).id());
        assertEquals(SeriousSamGame.ID, GameRegistry.all().get(1).id());
    }
}
