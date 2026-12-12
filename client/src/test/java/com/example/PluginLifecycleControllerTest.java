package com.example;

import com.example.plugin.ExternalPluginLoader;
import com.example.plugin.PluginApi;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginJarsAccess;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginSettingsCoordinator;
import com.example.plugin.PluginsManifest;
import com.example.ui.PluginSettingsPanel;
import com.example.ui.UiFonts;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1748／#1751 {@link PluginLifecycleController}：寫檔一律在背景、寫完回 EDT 更新畫面；勾選／釘選走背景存檔。 */
public class PluginLifecycleControllerTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 手動執行的「背景執行緒」：呼叫端當下不會執行，測試再在非 EDT 的執行緒上跑。 */
    private final List<Runnable> queue = new ArrayList<>();
    private final Executor io = queue::add;
    private final List<String> calls = new ArrayList<>();
    private final Set<String> pinned = new LinkedHashSet<>();
    private PluginFolder folder;
    private PluginManager manager;
    private PluginLifecycleController controller;
    private PluginSettingsPanel panel;
    private String updateNote = "";

    @Before
    public void setUp() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        folder = new PluginFolder(dir, s -> { });
        PluginJarsAccess.write(folder.jarFor("tool"), "tool", "小工具", "1.0.0", "4.0.0", PluginApi.VERSION);
        folder.ensureApprovalBaseline();
        manager = new PluginManager(s -> { });
        PluginSettingsCoordinator coordinator =
                new PluginSettingsCoordinator(folder, manager, getClass().getClassLoader());
        onEdt(() -> panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13)));
        controller = new PluginLifecycleController(folder, manager, coordinator, getClass().getClassLoader(),
                AppVersion.VERSION, io, new FakeHost(), new FakeUpdates(), pinned);
    }

    @Test
    public void wireScansInBackgroundThenFillsTheList() throws Exception {
        onEdt(() -> controller.wire(null));
        assertTrue("掃描排到背景，畫面還沒有列", panel.pluginIds().isEmpty());
        drain();
        assertTrue(panel.pluginIds().contains("tool"));
    }

    @Test
    public void removeAndUndoWriteMarkerOffTheEdt() throws Exception {
        wired();
        onEdt(() -> panel.removeButtonFor("tool").doClick());
        assertTrue("畫面立刻切成待移除", panel.isRemovalPending("tool"));
        assertFalse("EDT 上沒有同步寫移除記號", folder.isRemovalScheduled("tool"));
        assertEquals(1, queue.size());
        drain();
        assertTrue("背景寫好移除記號", folder.isRemovalScheduled("tool"));
        assertTrue("有待移除 → 顯示立即重啟", relaunchVisible());

        onEdt(() -> panel.removeButtonFor("tool").doClick());
        assertFalse(panel.isRemovalPending("tool"));
        assertTrue("復原前記號還在（尚未在背景刪掉）", folder.isRemovalScheduled("tool"));
        drain();
        assertFalse("背景刪掉移除記號", folder.isRemovalScheduled("tool"));
        assertFalse("沒有待套用項目 → 隱藏立即重啟", relaunchVisible());
    }

    @Test
    public void failedRemovalRevertsTheRow() throws Exception {
        wired();
        onEdt(() -> panel.removeButtonFor("tool").doClick());
        Files.delete(folder.jarFor("tool"));
        drain();
        assertFalse("寫入失敗 → 還原", panel.isRemovalPending("tool"));
        assertFalse(folder.isRemovalScheduled("tool"));
        assertFalse(relaunchVisible());
    }

    @Test
    public void skipAndApproveWriteStateOffTheEdt() throws Exception {
        wired();
        onEdt(() -> controller.skipCustom(panel, null, "tool"));
        assertFalse("EDT 上沒有同步寫略過", folder.state().skippedIds().contains("tool"));
        drain();
        assertTrue(folder.state().skippedIds().contains("tool"));

        onEdt(() -> controller.approveAndHotLoad(panel, null, "tool"));
        assertFalse("EDT 上沒有同步寫核准", folder.state().approvedIds().contains("tool")
                && !folder.state().skippedIds().contains("tool"));
        drain();
        assertTrue(folder.state().approvedIds().contains("tool"));
    }

    @Test
    public void toggleAndPinSaveConfigInBackground() throws Exception {
        onEdt(() -> controller.onToggled("tool", false));
        assertEquals(List.of("nav", "save"), calls);
        calls.clear();
        onEdt(() -> controller.onPinToggled("tool", true));
        assertTrue(pinned.contains("tool"));
        assertEquals(List.of("pin:[tool]", "save"), calls);
        calls.clear();
        onEdt(() -> controller.onPinToggled("tool", false));
        assertFalse(pinned.contains("tool"));
        assertEquals(List.of("pin:[]", "save"), calls);
    }

    @Test
    public void restartPromptFollowsDownloadedUpdates() throws Exception {
        wired();
        assertFalse(relaunchVisible());
        updateNote = "1 個外掛更新已下載";
        onEdt(controller::refreshRestartPrompt);
        assertTrue(relaunchVisible());
    }

    @Test
    public void hotLoadOfMissingJarReportsSkipAndKeepsStateClean() throws Exception {
        Files.delete(folder.jarFor("tool"));
        AtomicReference<ExternalPluginLoader.SingleLoadResult> got = new AtomicReference<>();
        onEdt(() -> controller.tryHotLoad("tool", got::set));
        drain();
        assertNotNull(got.get());
        assertFalse(got.get().success());
        assertFalse(calls.contains("hot:tool"));
    }

    @Test
    public void loadNotesHidePendingApprovalLines() {
        assertEquals(List.of("a.jar：壞掉"),
                PluginLifecycleController.loadNotes(List.of("a.jar：壞掉", "b.jar：尚未核准安裝")));
    }

    private void wired() throws Exception {
        onEdt(() -> controller.wire(null));
        drain();
        assertTrue(panel.pluginIds().contains("tool"));
    }

    private boolean relaunchVisible() throws Exception {
        boolean[] v = new boolean[1];
        onEdt(() -> v[0] = panel.noteRelaunchButton().isVisible());
        return v[0];
    }

    /** 在非 EDT 的執行緒跑完背景佇列（含途中再排進來的），再等 EDT 把回呼跑完。 */
    private void drain() throws Exception {
        for (int round = 0; round < 20 && !queue.isEmpty(); round++) {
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

    private final class FakeHost implements PluginLifecycleController.Host {
        @Override
        public PluginSettingsPanel panel() {
            return panel;
        }

        @Override
        public void refreshNavVisibility() {
            calls.add("nav");
        }

        @Override
        public void applyPinnedNav(Set<String> p) {
            calls.add("pin:" + p);
        }

        @Override
        public void saveConfigInBackground() {
            calls.add("save");
        }

        @Override
        public void showQuietNotice(String text) {
            calls.add("notice");
        }

        @Override
        public void onPluginHotLoaded(String id) {
            calls.add("hot:" + id);
        }

        @Override
        public void requestRelaunch() {
            calls.add("relaunch");
        }

        @Override
        public void appendLog(String line) {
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
        public boolean refreshOfficialManifestQuietly() {
            return false;
        }

        @Override
        public void downloadOfficialPlugin(PluginsManifest.Entry entry, Consumer<String> onDone) {
        }

        @Override
        public String pluginUpdateNote() {
            return updateNote;
        }

        @Override
        public String pluginPendingStatus() {
            return "";
        }

        @Override
        public void refreshPendingPluginUpdates(boolean log) {
        }
    }
}
