package com.example.plugin;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1581 核心為每個外掛提供 v5 服務：專屬資料夾、設定、背景工作、主題；外掛停止時收乾淨。 */
public class PluginApiV5HostTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<String> logs = new CopyOnWriteArrayList<>();
    private PluginHostServices services;

    private static final PluginTheme LIGHT = new PluginTheme(new Color(192, 192, 192), Color.BLACK, Color.WHITE,
            new Color(0, 0, 128), Color.WHITE, new Color(64, 64, 64));
    private static final PluginTheme DARK = new PluginTheme(new Color(30, 30, 30), Color.WHITE, Color.BLACK,
            new Color(60, 90, 160), Color.WHITE, Color.GRAY);

    @After
    public void tearDown() {
        if (services != null) {
            services.shutdown();
        }
    }

    private PluginManager manager() {
        services = new PluginHostServices(tmp.getRoot().toPath().resolve("plugins-data"),
                new PluginBackground("t", 2, logs::add), new PluginThemeHub(LIGHT, logs::add), logs::add);
        PluginManager m = new PluginManager(logs::add);
        m.setHostServices(services);
        return m;
    }

    private static final class Base implements PluginContext {
        @Override
        public Window owner() {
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

        @Override
        public String cloudServerUrl() {
            return "https://cloud.example.test";
        }
    }

    private static final class V5Plugin implements SysHelperPlugin {
        final String id;
        PluginContext panelContext;
        PluginContext startContext;
        final List<PluginTheme> themes = new CopyOnWriteArrayList<>();
        final CountDownLatch themeLatch = new CountDownLatch(1);
        BackgroundTask pending;

        V5Plugin(String id) {
            this.id = id;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String displayName() {
            return id;
        }

        @Override
        public int tabOrder() {
            return 2000;
        }

        @Override
        public int apiVersion() {
            return 5;
        }

        @Override
        public JComponent createPanel(PluginContext context) {
            panelContext = context;
            return new JLabel(id);
        }

        @Override
        public void onStart(PluginContext context) {
            startContext = context;
            context.addThemeListener(t -> {
                themes.add(t);
                themeLatch.countDown();
            });
            pending = context.runInBackground(() -> {
                Thread.sleep(10_000);
                return 1;
            }, null, null);
        }
    }

    @Test
    public void eachPluginGetsItsOwnDataDirAndSettings() throws Exception {
        PluginManager m = manager();
        V5Plugin a = new V5Plugin("quote");
        V5Plugin b = new V5Plugin("pdf-tagger");
        assertTrue(m.register(a));
        assertTrue(m.register(b));
        Base base = new Base();
        m.createTabs(base);
        m.startAll(base);

        assertSame("同一外掛的分頁與啟動拿到同一份 context", a.panelContext, a.startContext);
        assertNotSame(a.panelContext, b.panelContext);
        assertEquals("https://cloud.example.test", a.panelContext.cloudServerUrl());

        Path da = a.panelContext.dataDir();
        Path db = b.panelContext.dataDir();
        assertEquals(tmp.getRoot().toPath().resolve("plugins-data/quote"), da);
        assertEquals(tmp.getRoot().toPath().resolve("plugins-data/pdf-tagger"), db);
        assertTrue(Files.isDirectory(da));

        assertSame(a.panelContext.settings(), a.startContext.settings());
        a.panelContext.settings().putString("k", "a");
        assertFalse(b.panelContext.settings().contains("k"));
        assertEquals("a", PluginSettings.inDir(da).getString("k", ""));
        m.stopAll();
    }

    @Test
    public void unsafeIdsCannotEscapeDataRoot() {
        assertEquals("_", ScopedPluginContext.safeDirName(".."));
        assertEquals("a_b", ScopedPluginContext.safeDirName("a/b"));
        assertEquals("x.y-z_1", ScopedPluginContext.safeDirName("x.y-z_1"));
    }

    @Test
    public void themeComesFromHostAndListenersGetChangesOnEdt() throws Exception {
        PluginManager m = manager();
        V5Plugin a = new V5Plugin("a");
        m.register(a);
        m.createTabs(new Base());
        m.startAll(new Base());
        assertEquals(LIGHT, a.startContext.theme());
        assertFalse(a.startContext.theme().dark());

        services.themes().publish(DARK);
        assertTrue(a.themeLatch.await(5, TimeUnit.SECONDS));
        assertEquals(List.of(DARK), a.themes);
        assertTrue(a.startContext.theme().dark());
        m.stopAll();
    }

    @Test
    public void stopCancelsBackgroundWorkAndRemovesThemeListeners() throws Exception {
        PluginManager m = manager();
        V5Plugin a = new V5Plugin("a");
        m.register(a);
        m.createTabs(new Base());
        m.startAll(new Base());
        assertEquals(1, services.themes().listenerCount());
        assertFalse(a.pending.isDone());

        m.stopAll();
        assertTrue(a.pending.isCancelled());
        assertEquals(0, services.themes().listenerCount());
        assertEquals(0, ((ScopedPluginContext) a.startContext).pendingTasksForTest());
    }

    @Test
    public void backgroundResultReturnsOnEdt() throws Exception {
        PluginManager m = manager();
        V5Plugin a = new V5Plugin("a");
        m.register(a);
        m.createTabs(new Base());
        AtomicReference<Boolean> onEdt = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        a.panelContext.runInBackground(() -> "ok", r -> {
            onEdt.set(SwingUtilities.isEventDispatchThread());
            latch.countDown();
        }, null);
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertTrue(onEdt.get());
    }

    @Test
    public void withoutHostServicesOldBehaviourIsUnchanged() {
        PluginManager m = new PluginManager(logs::add);
        V5Plugin a = new V5Plugin("a");
        m.register(a);
        Base base = new Base();
        m.createTabs(base);
        assertSame(base, a.panelContext);
    }

    @Test
    public void defaultDataRootSitsNextToPluginsFolder() {
        String key = PluginFolder.DIR_PROPERTY;
        String before = System.getProperty(key);
        try {
            System.setProperty(key, tmp.getRoot().toPath().resolve("x/plugins").toString());
            assertEquals(tmp.getRoot().toPath().resolve("x/plugins-data"), PluginHostServices.defaultDataRoot());
        } finally {
            if (before == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, before);
            }
        }
    }

    @Test
    public void updaterReportsPluginsThatNeedNewerCoreWithoutDownloading() {
        String base = "https://github.com/p4774756/PunchClock/releases/download/plugins/";
        String sha = "a".repeat(64);
        PluginsManifest manifest = PluginsManifest.parse("{\"schema\":1,\"plugins\":["
                + "{\"id\":\"quote\",\"name\":\"行情\",\"version\":\"1.2.0\",\"minCoreVersion\":\"4.4.36\",\"apiVersion\":5,"
                + "\"url\":\"" + base + "syshelper-plugin-quote.jar\",\"sha256\":\"" + "b".repeat(64) + "\",\"size\":1},"
                + "{\"id\":\"same\",\"name\":\"同\",\"version\":\"1.0.0\",\"minCoreVersion\":\"9.0.0\",\"apiVersion\":9,"
                + "\"url\":\"" + base + "syshelper-plugin-same.jar\",\"sha256\":\"" + sha + "\",\"size\":1}]}");
        Map<String, PluginUpdater.Installed> installed = new HashMap<>();
        installed.put("quote", new PluginUpdater.Installed("1.1.1", sha));
        installed.put("same", new PluginUpdater.Installed("1.0.0", sha));

        // 舊主程式（API v4、4.4.35）：不下載，但列為「需先更新主程式」
        assertTrue(PluginUpdater.plan(manifest, installed, java.util.Set.of(), java.util.Set.of(), "4.4.35", 4).isEmpty());
        List<String> ids = new ArrayList<>();
        PluginUpdater.needsNewerCore(manifest, installed, "4.4.35", 4).forEach(e -> ids.add(e.descriptor.id()));
        assertEquals(List.of("quote"), ids);
        // 新主程式：可以下載，不再提示
        assertEquals(1, PluginUpdater.plan(manifest, installed, java.util.Set.of(), java.util.Set.of(), "4.4.36", 5).size());
        assertTrue(PluginUpdater.needsNewerCore(manifest, installed, "4.4.36", 5).isEmpty());
    }
}
