package com.example.plugin;

import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JLabel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PluginManagerTest {

    private final List<String> logs = new ArrayList<>();
    private final List<String> events = new ArrayList<>();
    private final PluginManager manager = new PluginManager(logs::add);
    private final PluginContext context = new NoopContext();

    @Test
    public void registersAndOrdersByTabOrderStably() {
        assertTrue(manager.register(new FakePlugin("c", 300)));
        assertTrue(manager.register(new FakePlugin("a", 100)));
        assertTrue(manager.register(new FakePlugin("b1", 200)));
        assertTrue(manager.register(new FakePlugin("b2", 200)));

        assertEquals(Arrays.asList("a", "b1", "b2", "c"), ids(manager.plugins()));
        assertNotNull(manager.find("b2"));
        assertNull(manager.find("missing"));
    }

    @Test
    public void duplicateIdIsSkippedAndLogged() {
        FakePlugin first = new FakePlugin("dup", 100);
        assertTrue(manager.register(first));
        assertFalse(manager.register(new FakePlugin("dup", 50)));

        assertEquals(1, manager.plugins().size());
        assertSame(first, manager.find("dup"));
        assertEquals(1, logs.size());
        assertTrue(logs.get(0).contains("dup"));
    }

    @Test
    public void createTabsReusesPanelsWhenCalledAgain() {
        FakePlugin a = new FakePlugin("a", 100);
        assertTrue(manager.register(a));
        JComponent first = manager.createTabs(context).get(0).panel();
        assertTrue(manager.register(new FakePlugin("b", 200)));
        List<PluginTabs.Entry> again = manager.createTabs(context);
        assertEquals(2, again.size());
        assertSame("執行中重排分頁不可重建已存在的分頁", first, again.get(0).panel());
    }

    @Test
    public void blankIdIsSkipped() {
        assertFalse(manager.register(new FakePlugin(" ", 1)));
        assertTrue(manager.plugins().isEmpty());
    }

    @Test
    public void apiVersionMismatchIsSkippedAndNeverStarted() {
        FakePlugin old = new FakePlugin("old", 100);
        old.apiVersion = PluginManager.HOST_API_VERSION + 1;
        FakePlugin ok = new FakePlugin("ok", 200);

        assertFalse(manager.register(old));
        assertTrue(manager.register(ok));
        manager.createTabs(context);
        manager.startAll(context);
        manager.stopAll();

        assertEquals(Arrays.asList("ok"), ids(manager.plugins()));
        assertEquals(Arrays.asList("ok:panel", "ok:start", "ok:stop"), events);
        assertTrue(logs.get(0).contains("old"));
        assertTrue(logs.get(0).contains("v" + (PluginManager.HOST_API_VERSION + 1)));
    }

    @Test
    public void lifecycleStartsInTabOrderAndStopsInReverseOnce() {
        manager.register(new FakePlugin("second", 200));
        manager.register(new FakePlugin("first", 100));

        manager.startAll(context);
        manager.startAll(context); // 重複呼叫不會再啟動一次
        assertEquals(Arrays.asList("first:start", "second:start"), events);

        events.clear();
        manager.stopAll();
        manager.stopAll(); // 已停止就不會重複
        assertEquals(Arrays.asList("second:stop", "first:stop"), events);
    }

    @Test
    public void createTabsBuildsOneEntryPerPluginWithMetadata() {
        FakePlugin fill = new FakePlugin("fill", 200);
        fill.fills = true;
        manager.register(fill);
        manager.register(new FakePlugin("plain", 100));

        List<PluginTabs.Entry> tabs = manager.createTabs(context);

        assertEquals(Arrays.asList("plain", "fill"),
                tabs.stream().map(PluginTabs.Entry::id).collect(Collectors.toList()));
        assertEquals("title-plain", tabs.get(0).title());
        assertEquals("tip-plain", tabs.get(0).tooltip());
        assertFalse(tabs.get(0).fillsHeight());
        assertTrue(tabs.get(1).fillsHeight());
    }

    @Test
    public void nonEssentialFailuresAreIsolatedAndLogged() {
        FakePlugin badPanel = new FakePlugin("bad-panel", 100);
        badPanel.failPanel = true;
        FakePlugin badStart = new FakePlugin("bad-start", 200);
        badStart.failStart = true;
        FakePlugin badStop = new FakePlugin("bad-stop", 300);
        badStop.failStop = true;
        FakePlugin good = new FakePlugin("good", 400);
        for (FakePlugin p : Arrays.asList(badPanel, badStart, badStop, good)) {
            manager.register(p);
        }

        List<PluginTabs.Entry> tabs = manager.createTabs(context);
        manager.startAll(context);
        events.clear();
        manager.stopAll();

        assertEquals(Arrays.asList("bad-start", "bad-stop", "good"),
                tabs.stream().map(PluginTabs.Entry::id).collect(Collectors.toList()));
        // bad-panel 沒有分頁，也不會被啟動／停止；good 與 bad-stop 仍正常停止。
        assertEquals(Arrays.asList("good:stop", "bad-stop:stop"), events);
        assertEquals(3, logs.size());
    }

    @Test
    public void linkageErrorsFromNonEssentialPluginsAreIsolated() {
        FakePlugin badPanel = new FakePlugin("link-panel", 100);
        badPanel.failPanel = true;
        badPanel.linkage = true;
        FakePlugin badStart = new FakePlugin("link-start", 200);
        badStart.failStart = true;
        badStart.linkage = true;
        FakePlugin badStop = new FakePlugin("link-stop", 300);
        badStop.failStop = true;
        badStop.linkage = true;
        FakePlugin good = new FakePlugin("good", 400);
        for (FakePlugin p : Arrays.asList(badPanel, badStart, badStop, good)) {
            manager.register(p);
        }

        List<PluginTabs.Entry> tabs = manager.createTabs(context);
        manager.startAll(context);
        events.clear();
        manager.stopAll();

        assertEquals(Arrays.asList("link-start", "link-stop", "good"),
                tabs.stream().map(PluginTabs.Entry::id).collect(Collectors.toList()));
        assertEquals(Arrays.asList("good:stop", "link-stop:stop"), events);
        assertEquals(3, logs.size());
        assertTrue(logs.stream().allMatch(l -> l.contains("NoSuchMethodError")));

        // 執行中安裝後啟動（startIfNeeded）同樣隔離
        PluginManager hot = new PluginManager(logs::add);
        FakePlugin hotBad = new FakePlugin("link-hot", 100);
        hotBad.failStart = true;
        hotBad.linkage = true;
        hot.register(hotBad);
        hot.startIfNeeded(context, "link-hot");
        assertTrue(logs.get(logs.size() - 1).contains("link-hot"));
    }

    @Test
    public void essentialLinkageErrorsPropagate() {
        FakePlugin core = new FakePlugin("core-link", 100);
        core.essential = true;
        core.failStart = true;
        core.linkage = true;
        manager.register(core);
        try {
            manager.startAll(context);
            fail("essential plugin LinkageError must propagate");
        } catch (NoSuchMethodError expected) {
            assertTrue(expected.getMessage().contains("core-link"));
        }
    }

    @Test
    public void essentialFailuresPropagate() {
        FakePlugin core = new FakePlugin("core", 100);
        core.essential = true;
        core.failStart = true;
        manager.register(core);
        try {
            manager.startAll(context);
            fail("essential plugin failure must propagate");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("core"));
        }

        PluginManager panelManager = new PluginManager(logs::add);
        FakePlugin corePanel = new FakePlugin("core-panel", 100);
        corePanel.essential = true;
        corePanel.failPanel = true;
        panelManager.register(corePanel);
        try {
            panelManager.createTabs(context);
            fail("essential panel failure must propagate");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("core-panel"));
        }
    }

    @Test
    public void discoverLoadsServiceLoaderPluginsAndAppliesTheSameChecks() {
        // src/test/resources/META-INF/services 宣告了 ServiceLoaded（OK）與 ServiceTooNew（API 太新）。
        int count = manager.discover(PluginManagerTest.class.getClassLoader());

        assertEquals(1, count);
        assertNotNull(manager.find("service-loaded"));
        assertNull(manager.find("service-too-new"));
        assertEquals(TabOrder.EXTERNAL_START, manager.find("service-loaded").tabOrder());
    }

    private static List<String> ids(List<SysHelperPlugin> plugins) {
        return plugins.stream().map(SysHelperPlugin::id).collect(Collectors.toList());
    }

    private final class FakePlugin implements SysHelperPlugin {
        private final String id;
        private final int order;
        int apiVersion = PluginManager.HOST_API_VERSION;
        boolean fills;
        boolean essential;
        boolean failPanel;
        boolean failStart;
        boolean failStop;
        /** #1747 失敗時改丟 LinkageError（模擬外掛用到主程式沒有的方法或類別）。 */
        boolean linkage;

        FakePlugin(String id, int order) {
            this.id = id;
            this.order = order;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String displayName() {
            return "title-" + id;
        }

        @Override
        public String tooltip() {
            return "tip-" + id;
        }

        @Override
        public int tabOrder() {
            return order;
        }

        @Override
        public int apiVersion() {
            return apiVersion;
        }

        @Override
        public boolean fillsHeight() {
            return fills;
        }

        @Override
        public boolean essential() {
            return essential;
        }

        @Override
        public JComponent createPanel(PluginContext ctx) {
            if (failPanel) {
                if (linkage) {
                    throw new NoSuchMethodError("panel " + id);
                }
                throw new IllegalStateException("panel " + id);
            }
            events.add(id + ":panel");
            return new JLabel(id);
        }

        @Override
        public void onStart(PluginContext ctx) {
            if (failStart) {
                if (linkage) {
                    throw new NoSuchMethodError("start " + id);
                }
                throw new IllegalStateException("start " + id);
            }
            events.add(id + ":start");
        }

        @Override
        public void onStop() {
            events.add(id + ":stop");
            if (failStop) {
                if (linkage) {
                    throw new NoSuchMethodError("stop " + id);
                }
                throw new IllegalStateException("stop " + id);
            }
        }
    }

    /** 由 META-INF/services 載入的測試外掛。 */
    public static class ServiceLoaded implements SysHelperPlugin {
        @Override
        public String id() {
            return "service-loaded";
        }

        @Override
        public String displayName() {
            return "svc";
        }

        @Override
        public int tabOrder() {
            return TabOrder.EXTERNAL_START;
        }

        @Override
        public JComponent createPanel(PluginContext context) {
            return new JLabel("svc");
        }
    }

    /** API 版本比主程式新：discover 要略過。 */
    public static class ServiceTooNew extends ServiceLoaded {
        @Override
        public String id() {
            return "service-too-new";
        }

        @Override
        public int apiVersion() {
            return PluginManager.HOST_API_VERSION + 1;
        }
    }

    static class NoopContext implements PluginContext {
        @Override
        public java.awt.Window owner() {
            return null;
        }

        @Override
        public void log(String message) {
        }

        @Override
        public void showTab(String tabId) {
        }

        @Override
        public void showCloudSettings() {
        }
    }

    /** #1430：還沒登記的外掛（剛下載、尚未載入）也能從停用清單拿掉；setEnabled 對沒登記的 id 不動作。 */
    @Test
    public void forgetDisabledWorksForUnregisteredIds() {
        PluginManager manager = new PluginManager(s -> { });
        manager.setDisabledIds(java.util.List.of("demo-widget", "peer-transfer"));
        assertFalse(manager.isEnabled("demo-widget"));
        assertFalse("沒登記時 setEnabled 不動作", manager.setEnabled("demo-widget", true));
        assertFalse(manager.isEnabled("demo-widget"));
        assertTrue(manager.forgetDisabled("demo-widget"));
        assertTrue(manager.isEnabled("demo-widget"));
        assertFalse(manager.isEnabled("peer-transfer"));
        assertFalse(manager.forgetDisabled("demo-widget"));
    }
}
