package com.example.plugin;

import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JLabel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 「設定 → 外掛」背後的啟用／停用狀態：可重複切換、不影響生命週期、核心分頁不可停用。 */
public class PluginEnableStateTest {

    private final List<String> events = new ArrayList<>();
    private final PluginManager manager = new PluginManager(msg -> { });

    private SysHelperPlugin plugin(String id, int order) {
        return new SysHelperPlugin() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return "name-" + id;
            }

            @Override
            public int tabOrder() {
                return order;
            }

            @Override
            public JComponent createPanel(PluginContext context) {
                return new JLabel(id);
            }

            @Override
            public void onStart(PluginContext context) {
                events.add(id + ":start");
            }

            @Override
            public void onStop() {
                events.add(id + ":stop");
            }
        };
    }

    @Test
    public void everythingIsEnabledByDefault() {
        manager.register(plugin("a", 1));
        assertTrue(manager.isEnabled("a"));
        assertTrue(manager.disabledIds().isEmpty());
        assertTrue("未登記的 id（含核心分頁）視為啟用", manager.isEnabled("settings"));
        assertTrue(manager.isEnabled(null));
    }

    @Test
    public void togglingIsIdempotentAndReportsChange() {
        manager.register(plugin("a", 1));
        assertTrue(manager.setEnabled("a", false));
        assertFalse("再關一次沒有變化", manager.setEnabled("a", false));
        assertFalse(manager.isEnabled("a"));
        assertTrue(manager.setEnabled("a", true));
        assertFalse(manager.setEnabled("a", true));
        assertTrue(manager.isEnabled("a"));
        for (int i = 0; i < 5; i++) {
            manager.setEnabled("a", false);
            manager.setEnabled("a", true);
        }
        assertTrue(manager.disabledIds().isEmpty());
    }

    @Test
    public void unregisteredAndCoreIdsCanNotBeDisabled() {
        manager.register(plugin("a", 1));
        assertFalse(manager.setEnabled("missing", false));
        assertFalse(manager.setEnabled(PluginTabs.SETTINGS_ID, false));
        assertFalse(manager.setEnabled(PluginTabs.LOG_ID, false));
        assertFalse(manager.setEnabled(null, false));
        assertTrue(manager.disabledIds().isEmpty());

        manager.setDisabledIds(Arrays.asList(PluginTabs.SETTINGS_ID, PluginTabs.LOG_ID, " ", null, "a"));
        assertEquals(Arrays.asList("a"), new ArrayList<>(manager.disabledIds()));
        assertTrue(manager.isEnabled(PluginTabs.SETTINGS_ID));
        assertTrue(manager.isEnabled(PluginTabs.LOG_ID));
    }

    @Test
    public void setDisabledIdsReplacesAndKeepsUnknownIdsForLater() {
        manager.register(plugin("a", 1));
        manager.register(plugin("b", 2));
        manager.setDisabledIds(Arrays.asList("b", "gone", "b"));
        assertEquals(Arrays.asList("b", "gone"), new ArrayList<>(manager.disabledIds()));
        assertFalse(manager.isEnabled("b"));
        assertTrue(manager.isEnabled("a"));

        manager.setDisabledIds(Arrays.asList("a"));
        assertEquals(Arrays.asList("a"), new ArrayList<>(manager.disabledIds()));
        assertTrue(manager.isEnabled("b"));

        manager.setDisabledIds(null);
        assertTrue(manager.disabledIds().isEmpty());
    }

    @Test
    public void disabledIdsIsAReadOnlySnapshot() {
        manager.register(plugin("a", 1));
        manager.setEnabled("a", false);
        java.util.Set<String> snapshot = manager.disabledIds();
        manager.setEnabled("a", true);
        assertEquals(1, snapshot.size());
        try {
            snapshot.add("x");
            org.junit.Assert.fail("應為唯讀");
        } catch (UnsupportedOperationException expected) {
            // ok
        }
    }

    @Test
    public void togglingNeverRestartsOrStopsPlugins() {
        manager.register(plugin("a", 1));
        manager.register(plugin("b", 2));
        manager.createTabs(null);
        manager.startAll(null);
        assertEquals(Arrays.asList("a:start", "b:start"), events);

        for (int i = 0; i < 3; i++) {
            manager.setEnabled("a", false);
            manager.setEnabled("a", true);
            manager.setEnabled("b", false);
        }
        manager.startAll(null);
        assertEquals("切換不會重複啟動", Arrays.asList("a:start", "b:start"), events);

        manager.stopAll();
        manager.stopAll();
        assertEquals(Arrays.asList("a:start", "b:start", "b:stop", "a:stop"), events);
    }

    @Test
    public void disabledPluginsStillGetTabsSoTabIndicesStayPut() {
        manager.register(plugin("a", 1));
        manager.register(plugin("b", 2));
        manager.setEnabled("a", false);
        List<PluginTabs.Entry> tabs = manager.createTabs(null);
        assertEquals(2, tabs.size());
        assertEquals("a", tabs.get(0).id());
    }
}
