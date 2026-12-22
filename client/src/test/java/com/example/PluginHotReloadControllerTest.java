package com.example;

import com.example.plugin.ExternalPluginLoader;
import com.example.plugin.PluginApi;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginJarsAccess;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginSettingsCoordinator;
import com.example.plugin.PluginsManifest;
import com.example.plugin.SysHelperPlugin;
import com.example.ui.PluginSettingsPanel;
import com.example.ui.UiFonts;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@link PluginLifecycleController} 免重啟熱更新、忙碌退回、不相容退回、切換失敗回退與 UI 狀態測試。 */
public class PluginHotReloadControllerTest {

    private static final String BASE = "https://github.com/p4774756/PunchClock/releases/download/v4.4.64/";

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<Runnable> queue = new ArrayList<>();
    private final Executor io = queue::add;
    private final List<String> logs = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private final Map<String, String> busyReasons = new LinkedHashMap<>();
    private final Map<String, Path> downloads = new LinkedHashMap<>();
    private final Set<String> pinned = new LinkedHashSet<>();

    private Path dir;
    private PluginFolder folder;
    private PluginManager manager;
    private PluginSettingsCoordinator coordinator;
    private PluginLifecycleController controller;
    private PluginSettingsPanel panel;
    private int failReloadTimes;

    @Before
    public void setUp() throws Exception {
        dir = tmp.newFolder("plugins").toPath();
        folder = new PluginFolder(dir, logs::add);
        manager = new PluginManager(logs::add);
        coordinator = new PluginSettingsCoordinator(folder, manager, getClass().getClassLoader());
        onEdt(() -> panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13)));
        controller = new PluginLifecycleController(folder, manager, coordinator, hidingParent(),
                "4.4.64", io, new FakeHost(), new FakeUpdates(), pinned);
    }

    @Test
    public void singlePluginHotReloadsImmediatelyWithoutRestartButton() throws Exception {
        Path v1 = folder.jarFor("alpha");
        PluginJarsAccess.write(v1, "alpha", "Alpha", "1.0.0", "4.0.0", PluginApi.VERSION);
        Path v2 = stageCandidateJar("alpha", "Alpha", "1.1.0", PluginApi.VERSION);
        folder.ensureApprovalBaseline();
        loadInitial();
        SysHelperPlugin oldInstance = manager.find("alpha");
        assertNotNull(oldInstance);

        setManifest(entryJson("alpha", "Alpha", "1.1.0", PluginApi.VERSION, v2));
        downloads.put("alpha", v2);
        wired();

        onEdt(() -> {
            panel.setPluginUpdates(Map.of("alpha", "1.1.0"));
            controller.updatePlugins(panel, List.of("alpha"));
        });
        drain();

        assertTrue(calls.contains("reload:alpha"));
        assertNotSame("應換成新版外掛實例", oldInstance, manager.find("alpha"));
        assertTrue(folder.stagedUpdates().isEmpty());
        assertFalse("舊版 jar 應在熱更新成功後清掉", Files.exists(v1));
        assertTrue("新版帶版號 jar 應存在", Files.exists(dir.resolve("syshelper-plugin-alpha-1.1.0.jar")));
        assertEquals("已更新至 v1.1.0（免重啟生效）", statusText());
        assertFalse("沒有待重啟項目時不應顯示立即重啟", relaunchVisible());
    }

    @Test
    public void busyPluginFallsBackToStagedRestartWithoutUnloadingOld() throws Exception {
        Path v1 = folder.jarFor("alpha");
        PluginJarsAccess.write(v1, "alpha", "Alpha", "1.0.0", "4.0.0", PluginApi.VERSION);
        Path v2 = stageCandidateJar("alpha", "Alpha", "1.1.0", PluginApi.VERSION);
        folder.ensureApprovalBaseline();
        loadInitial();
        SysHelperPlugin oldInstance = manager.find("alpha");

        setManifest(entryJson("alpha", "Alpha", "1.1.0", PluginApi.VERSION, v2));
        downloads.put("alpha", v2);
        busyReasons.put("alpha", "目前有檔案傳輸進行中");
        wired();

        onEdt(() -> {
            panel.setPluginUpdates(Map.of("alpha", "1.1.0"));
            controller.updatePlugins(panel, List.of("alpha"));
        });
        drain();

        assertFalse(calls.contains("reload:alpha"));
        assertSame("忙碌時不可卸載舊版外掛", oldInstance, manager.find("alpha"));
        assertEquals(1, folder.stagedUpdates().size());
        assertEquals("已下載 1 個外掛更新，重新啟動後套用", statusText());
        assertTrue("退回重啟時應顯示立即重啟", relaunchVisible());
    }

    @Test
    public void incompatibleApiFallsBackToStagedRestartWithoutStoppingOld() throws Exception {
        Path v1 = folder.jarFor("alpha");
        PluginJarsAccess.write(v1, "alpha", "Alpha", "1.0.0", "4.0.0", PluginApi.VERSION);
        Path v2 = stageCandidateJar("alpha", "Alpha", "2.0.0", PluginApi.VERSION + 1);
        folder.ensureApprovalBaseline();
        loadInitial();
        SysHelperPlugin oldInstance = manager.find("alpha");

        setManifest(entryJson("alpha", "Alpha", "2.0.0", PluginApi.VERSION + 1, v2));
        downloads.put("alpha", v2);
        wired();

        onEdt(() -> controller.updatePlugins(panel, List.of("alpha")));
        drain();

        assertFalse(calls.contains("reload:alpha"));
        assertSame("不相容時不可停用舊版外掛", oldInstance, manager.find("alpha"));
        assertEquals(1, folder.stagedUpdates().size());
        assertTrue(relaunchVisible());
    }

    @Test
    public void reloadFailureRollsBackToOldPluginAndStagesRestart() throws Exception {
        Path v1 = folder.jarFor("alpha");
        PluginJarsAccess.write(v1, "alpha", "Alpha", "1.0.0", "4.0.0", PluginApi.VERSION);
        Path v2 = stageCandidateJar("alpha", "Alpha", "1.1.0", PluginApi.VERSION);
        folder.ensureApprovalBaseline();
        loadInitial();

        setManifest(entryJson("alpha", "Alpha", "1.1.0", PluginApi.VERSION, v2));
        downloads.put("alpha", v2);
        failReloadTimes = 1;
        wired();

        onEdt(() -> controller.updatePlugins(panel, List.of("alpha")));
        drain();

        assertNotNull("切換失敗後應回退回舊版", manager.find("alpha"));
        assertEquals(v1, manager.loadedJarOf("alpha"));
        assertEquals(1, folder.stagedUpdates().size());
        assertTrue(relaunchVisible());
    }

    @Test
    public void mixedBatchHotReloadsOneAndStagesBusyOne() throws Exception {
        Path a1 = folder.jarFor("alpha");
        Path b1 = folder.jarFor("beta");
        PluginJarsAccess.write(a1, "alpha", "Alpha", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginJarsAccess.write(b1, "beta", "Beta", "1.0.0", "4.0.0", PluginApi.VERSION);
        Path a2 = stageCandidateJar("alpha", "Alpha", "1.1.0", PluginApi.VERSION);
        Path b2 = stageCandidateJar("beta", "Beta", "1.2.0", PluginApi.VERSION);
        folder.ensureApprovalBaseline();
        loadInitial();

        setManifest(entryJson("alpha", "Alpha", "1.1.0", PluginApi.VERSION, a2)
                + "," + entryJson("beta", "Beta", "1.2.0", PluginApi.VERSION, b2));
        downloads.put("alpha", a2);
        downloads.put("beta", b2);
        busyReasons.put("beta", "目前有排程任務執行中");
        wired();

        onEdt(() -> {
            panel.setPluginUpdates(Map.of("alpha", "1.1.0", "beta", "1.2.0"));
            controller.updatePlugins(panel, List.of("alpha", "beta"));
        });
        drain();

        assertTrue(calls.contains("reload:alpha"));
        assertFalse(calls.contains("reload:beta"));
        assertEquals(1, folder.stagedUpdates().size());
        assertEquals("beta", folder.stagedUpdates().get(0).id);
        assertEquals("已更新 1 個外掛（免重啟生效）；1 個需重啟後套用", statusText());
        assertTrue(relaunchVisible());
    }

    private void loadInitial() {
        ExternalPluginLoader.Result result = controller.loadExternalPlugins();
        assertTrue("初始外掛應全部載入：" + result.skipped(), result.skipped().isEmpty());
    }

    private void wired() throws Exception {
        onEdt(() -> controller.wire(null));
        drain();
    }

    private Path stageCandidateJar(String id, String name, String version, int api) throws IOException {
        Path jar = tmp.newFile(id + "-" + version + "-dl.jar").toPath();
        PluginJarsAccess.write(jar, id, name, version, "4.0.0", api);
        return jar;
    }

    private void setManifest(String entriesJson) {
        String json = "{\"schemaVersion\":1,\"core\":{\"version\":\"4.4.64\"},\"plugins\":[" + entriesJson + "]}";
        coordinator.setManifest(PluginsManifest.parse(json), json);
    }

    private static String entryJson(String id, String name, String version, int api, Path jar) throws IOException {
        String sha = ClientUpdatePolicy.sha256(jar);
        long size = Files.size(jar);
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"version\":\"" + version
                + "\",\"minCoreVersion\":\"4.0.0\",\"apiVersion\":" + api
                + ",\"url\":\"" + BASE + PluginFolder.jarFileName(id)
                + "\",\"sha256\":\"" + sha + "\",\"size\":" + size + "}";
    }

    private String statusText() throws Exception {
        String[] out = new String[1];
        onEdt(() -> out[0] = panel.catalogStatusText());
        return out[0];
    }

    private boolean relaunchVisible() throws Exception {
        boolean[] out = new boolean[1];
        onEdt(() -> out[0] = panel.noteRelaunchButton().isVisible());
        return out[0];
    }

    private void drain() throws Exception {
        for (int round = 0; round < 30 && !queue.isEmpty(); round++) {
            List<Runnable> jobs = new ArrayList<>(queue);
            queue.clear();
            for (Runnable job : jobs) {
                assertFalse("背景工作不能在 EDT", SwingUtilities.isEventDispatchThread());
                job.run();
            }
            onEdt(() -> { });
        }
        onEdt(() -> { });
    }

    private static void onEdt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    private static ClassLoader hidingParent() {
        ClassLoader base = PluginHotReloadControllerTest.class.getClassLoader();
        return new ClassLoader(base) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("com.example.plugin.fixture.")) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }

            @Override
            public java.net.URL getResource(String name) {
                if (name.startsWith("META-INF/services/") || name.equals(PluginApi.MANIFEST_PATH)) {
                    return null;
                }
                return super.getResource(name);
            }

            @Override
            public java.util.Enumeration<java.net.URL> getResources(String name) throws IOException {
                if (name.startsWith("META-INF/services/") || name.equals(PluginApi.MANIFEST_PATH)) {
                    return java.util.Collections.emptyEnumeration();
                }
                return super.getResources(name);
            }
        };
    }

    private final class FakeHost implements PluginLifecycleController.Host {
        @Override
        public PluginSettingsPanel panel() {
            return panel;
        }

        @Override
        public void refreshNavVisibility() {
        }

        @Override
        public void applyPinnedNav(Set<String> pinned) {
        }

        @Override
        public void saveConfigInBackground() {
        }

        @Override
        public void showQuietNotice(String text) {
            calls.add("notice:" + text);
        }

        @Override
        public void onPluginHotLoaded(String id) {
            calls.add("load:" + id);
        }

        @Override
        public boolean onPluginHotReloaded(String id) {
            calls.add("reload:" + id);
            if (failReloadTimes > 0) {
                failReloadTimes--;
                return false;
            }
            return true;
        }

        @Override
        public String pluginBusyReason(String id) {
            return busyReasons.get(id);
        }

        @Override
        public void requestRelaunch() {
            calls.add("relaunch");
        }

        @Override
        public void appendLog(String line) {
            logs.add(line);
        }
    }

    private final class FakeUpdates implements PluginLifecycleController.UpdatesPort {
        @Override
        public void checkPlugins(Consumer<AppClientUpdateUi.PluginCheck> onEdt) {
        }

        @Override
        public void updatePlugins(Collection<PluginsManifest.Entry> entries,
                                  Consumer<AppClientUpdateUi.PluginUpdateResult> onEdt) {
        }

        @Override
        public Path downloadPluginForHotReload(PluginsManifest.Entry entry) throws IOException {
            Path src = downloads.get(entry.descriptor.id());
            if (src == null) {
                throw new IOException("missing fixture");
            }
            Path target = folder.nextJarPathFor(entry.descriptor.id(), entry.descriptor.version(), entry.sha256);
            Files.copy(src, target);
            return target;
        }

        @Override
        public boolean refreshOfficialManifestQuietly() {
            return false;
        }

        @Override
        public void downloadOfficialPlugin(PluginsManifest.Entry entry, Consumer<String> onDone) {
        }

        @Override
        public String pluginUpdateNote() {
            return com.example.plugin.PendingPluginUpdates.summary(coordinator.pendingUpdates());
        }

        @Override
        public String pluginPendingStatus() {
            return com.example.plugin.PendingPluginUpdates.statusText(coordinator.pendingUpdates());
        }

        @Override
        public void refreshPendingPluginUpdates(boolean log) {
            List<PluginFolder.StagedUpdate> pending = coordinator.pendingUpdates();
            panel.setPendingRestart(
                    com.example.plugin.PendingPluginUpdates.rowTexts(pending),
                    com.example.plugin.PendingPluginUpdates.summary(pending));
            controller.refreshRestartPrompt();
        }
    }
}
