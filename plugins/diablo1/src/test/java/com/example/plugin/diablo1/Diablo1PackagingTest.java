package com.example.plugin.diablo1;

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

/** 清單、ServiceLoader 對得上；文案中性；只含暗黑破壞神 1，雲端代號與舊外掛相同。 */
public class Diablo1PackagingTest {

    @Test
    public void manifestMatchesPluginAndServiceRegistration() throws Exception {
        PluginDescriptor descriptor;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            descriptor = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin plugin : ServiceLoader.load(SysHelperPlugin.class)) {
            if (plugin instanceof Diablo1Plugin) {
                found.add(plugin);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin plugin = found.get(0);
        assertEquals("diablo1", descriptor.id());
        assertEquals(plugin.id(), descriptor.id());
        assertEquals("暗黑破壞神 1", descriptor.name());
        assertEquals(plugin.displayName(), descriptor.name());
        assertEquals("1.0.0", descriptor.version());
        assertEquals(5, descriptor.apiVersion());
        assertEquals("4.4.36", descriptor.minCoreVersion());
        assertEquals(5, plugin.apiVersion());
        assertTrue(plugin.fillsHeight());
        assertFalse("選裝外掛：失敗不拖垮主程式", plugin.essential());
        assertTrue("排在經典遊戲之後、第三方外掛之前", plugin.tabOrder() > 1095 && plugin.tabOrder() < 2000);
        assertEquals("遊戲手把圖示", "gamepad", plugin.navIconId());
    }

    @Test
    public void copyIsNeutral() {
        List<String> texts = new ArrayList<>(List.of(Diablo1Plugin.TITLE, Diablo1Plugin.TOOLTIP,
                Diablo1Panel.IDLE_TEXT, Diablo1Panel.TIP_CLOUD_OFF, Diablo1Panel.NEED_VARIANT_TEXT,
                Diablo1Panel.CANCEL_TEXT, Diablo1Panel.CANCELLING_TEXT, Diablo1Panel.CANCELLED_TEXT));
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
                for (String[] v : g.variantChoices()) {
                    assertEquals("各版本存檔在同一個資料夾，共用雲端代號", g.cloudSlot(), g.cloudSlot(v[0]));
                }
                gameSlots.add(g.cloudSlot());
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
        assertEquals("只有暗黑破壞神 1", 1, GameRegistry.all().size());
        assertEquals(DevilutionXGame.ID, GameRegistry.all().get(0).id());
        assertEquals("與舊經典遊戲外掛相同的雲端代號，舊存檔接得上", "native-devilutionx",
                GameRegistry.all().get(0).cloudSlot());
    }
}
