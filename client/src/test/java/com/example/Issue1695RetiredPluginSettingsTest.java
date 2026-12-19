package com.example;

import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginFolderState;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginSettingsCoordinator;
import com.example.plugin.PluginsManifest;
import com.example.service.PluginUpdateSync;
import com.example.service.TestPluginSync;
import com.example.ui.CandyButton;
import com.example.ui.PluginSettingsPanel;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * #1695：「設定 → 外掛」自動過濾並清理已下架的殘留官方外掛（gb、gzdoom…），
 * 且尚未取得官方清單時點「下載安裝」會自動先拉 plugins.json 再安裝。
 */
public class Issue1695RetiredPluginSettingsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String ID = "future-tool";

    private static String manifestJson(String... ids) throws Exception {
        StringBuilder sb = new StringBuilder("{\"plugins\":[");
        for (int i = 0; i < ids.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            String id = ids[i];
            sb.append("{\"id\":\"").append(id).append("\",\"name\":\"外掛 ").append(id)
                    .append("\",\"version\":\"1.0.0\",\"minCoreVersion\":\"99.0.0\",\"apiVersion\":2,\"file\":\"syshelper-plugin-")
                    .append(id).append(".jar\",\"url\":\"https://github.com/p4774756/PunchClock/releases/download/plugins/syshelper-plugin-")
                    .append(id).append(".jar\",\"sha256\":\"").append(sha).append("\",\"size\":").append(jarBytes.length).append('}');
        }
        return sb.append("]}").toString();
    }

    private static byte[] jarBytes;
    private static String sha;

    private static void prepareJar() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream zip = new JarOutputStream(bytes)) {
            zip.putNextEntry(new JarEntry("META-INF/syshelper-plugin.properties"));
            zip.write(("id=" + ID + "\nname=未來工具\nversion=1.0.0\nminCoreVersion=99.0.0\napiVersion=2\n")
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        jarBytes = bytes.toByteArray();
        sha = String.format("%064x", new java.math.BigInteger(1, MessageDigest.getInstance("SHA-256").digest(jarBytes)));
    }

    // ---------- 純邏輯 ----------

    @Test
    public void retiredRemovedOfficialIdsAreNotListed() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginFolderState state = folder.state();
        state.markOfficialRemoved("gb");
        state.markOfficialRemoved("gzdoom");
        state.markOfficialRemoved(ID);
        PluginsManifest manifest = PluginsManifest.parse(
                "{\"plugins\":[{\"id\":\"" + ID + "\",\"name\":\"未來工具\",\"version\":\"1.0.0\",\"minCoreVersion\":\"4.0.0\","
                        + "\"apiVersion\":2,\"url\":\"https://example.com/x.jar\",\"sha256\":\"" + "b".repeat(64) + "\",\"size\":1}]}");
        List<PluginCatalog.Row> rows = PluginCatalog.scan(new PluginCatalog.ScanInput(manifest, Map.of(), state, Map.of()));
        assertFalse(rows.stream().anyMatch(r -> "gb".equals(r.id)));
        assertFalse(rows.stream().anyMatch(r -> "gzdoom".equals(r.id)));
        PluginCatalog.Row kept = rows.stream().filter(r -> ID.equals(r.id)).findFirst().orElseThrow();
        assertEquals(PluginCatalog.RowKind.OFFICIAL_REMOVED, kept.kind);

        // 沒有清單、沒有種子時，已下架 id 一樣不列
        List<PluginCatalog.Row> noManifest = PluginCatalog.scan(new PluginCatalog.ScanInput(null, Map.of(), state, Map.of()));
        assertFalse(noManifest.stream().anyMatch(r -> "gb".equals(r.id) || "gzdoom".equals(r.id)));
    }

    @Test
    public void removedOfficialIdMissingFromKnownCatalogIsNotListed() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginFolderState state = folder.state();
        state.markOfficialRemoved("old-official");
        PluginsManifest manifest = PluginsManifest.parse(
                "{\"plugins\":[{\"id\":\"" + ID + "\",\"name\":\"未來工具\",\"version\":\"1.0.0\",\"minCoreVersion\":\"4.0.0\","
                        + "\"apiVersion\":2,\"url\":\"https://example.com/x.jar\",\"sha256\":\"" + "b".repeat(64) + "\",\"size\":1}]}");
        List<PluginCatalog.Row> rows = PluginCatalog.scan(new PluginCatalog.ScanInput(manifest, Map.of(), state, Map.of()));
        assertFalse(rows.stream().anyMatch(r -> "old-official".equals(r.id)));
    }

    @Test
    public void scanPrunesRetiredIdsFromPersistedState() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginFolderState state = folder.state();
        state.markOfficialRemoved("gb");
        state.markKnown(Set.of("gzdoom"));
        state.markOfficialRemoved(ID);
        String raw = "{\"plugins\":[{\"id\":\"" + ID + "\",\"name\":\"未來工具\",\"version\":\"1.0.0\",\"minCoreVersion\":\"4.0.0\","
                + "\"apiVersion\":2,\"url\":\"https://example.com/x.jar\",\"sha256\":\"" + "b".repeat(64) + "\",\"size\":1}]}";
        state.saveCachedManifest(raw);
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, new PluginManager(s -> { }), null);
        PluginSettingsCoordinator.Snapshot snapshot = coordinator.scan();
        assertFalse(state.removedOfficialIds().contains("gb"));
        assertFalse(state.knownIds().contains("gb"));
        assertFalse(state.knownIds().contains("gzdoom"));
        assertTrue("仍在官方目錄的已移除外掛紀錄保留", state.removedOfficialIds().contains(ID));
        assertTrue(snapshot.rows.stream().anyMatch(r -> ID.equals(r.id)));
        assertFalse(snapshot.rows.stream().anyMatch(r -> "gb".equals(r.id) || "gzdoom".equals(r.id)));
        String persisted = Files.readString(state.stateFile(), StandardCharsets.UTF_8);
        assertFalse(persisted.contains("gb"));
        assertFalse(persisted.contains("gzdoom"));
    }

    // ---------- 端到端（需要視窗環境） ----------

    private Path home;
    private String oldHome;
    private App app;

    @Before
    public void setUp() throws Exception {
        prepareJar();
        AppClientUpdateUi.skipStartupManifestFetchForTests = true;
        home = Files.createTempDirectory("syshelper-1695-");
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
    }

    @After
    public void tearDown() {
        AppClientUpdateUi.skipStartupManifestFetchForTests = false;
        if (oldHome != null) {
            System.setProperty("user.home", oldHome);
        }
        if (app != null) {
            SwingUtilities.invokeLater(app::dispose);
        }
    }

    private PluginFolder folder() {
        return new PluginFolder(PluginFolder.defaultDir(), s -> { });
    }

    private static String uncheckedManifest() {
        try {
            return manifestJson(ID);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void startApp(PluginUpdateSync.TextFetcher fetcher, boolean seedManifest) throws Exception {
        Assume.assumeFalse("需要視窗環境", GraphicsEnvironment.isHeadless());
        byte[] jar = jarBytes;
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setSize(1000, 720);
            app.setVisible(true);
            app.clientUpdateUi.usePluginSyncForTests(TestPluginSync.create(folder(), fetcher,
                    uri -> new ByteArrayInputStream(jar), s -> { }));
            if (seedManifest) {
                try {
                    String m = uncheckedManifest();
                    app.pluginSettingsCoordinator().setManifest(PluginsManifest.parse(m), m);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
            app.wirePluginSettingsPanelForManifestRefresh();
            app.showPluginSettings();
        });
    }

    private PluginSettingsPanel panel() {
        return app.serverRefs.pluginSettingsPanel;
    }

    private void waitUntil(java.util.function.BooleanSupplier cond, String what) throws Exception {
        long end = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < end) {
            boolean[] ok = new boolean[1];
            SwingUtilities.invokeAndWait(() -> ok[0] = cond.getAsBoolean());
            if (ok[0]) {
                return;
            }
            Thread.sleep(50);
        }
        String[] status = new String[1];
        SwingUtilities.invokeAndWait(() -> status[0] = panel().catalogStatusText());
        throw new AssertionError("逾時：" + what + "（狀態：" + status[0] + "）");
    }

    @Test
    public void retiredRemovedPluginIsHiddenAndPrunedOnLoad() throws Exception {
        folder().state().markOfficialRemoved("gb");
        folder().state().markOfficialRemoved(ID);
        startApp(uri -> uncheckedManifest(), true);
        waitUntil(() -> panel().downloadButtonFor(ID) != null, "已移除的官方外掛列出");
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(panel().pluginIds().contains("gb"));
            assertTrue(panel().pluginIds().contains(ID));
        });
        waitUntil(() -> !folder().state().removedOfficialIds().contains("gb"), "gb 殘留紀錄已清理");
        assertTrue(folder().state().removedOfficialIds().contains(ID));
    }

    @Test
    public void downloadWithoutManifestFetchesItFirstAndInstalls() throws Exception {
        folder().state().markOfficialRemoved(ID);
        AtomicInteger fetches = new AtomicInteger();
        startApp(uri -> {
            fetches.incrementAndGet();
            return uncheckedManifest();
        }, false);
        waitUntil(() -> panel().downloadButtonFor(ID) != null, "快取前…已移除列出現");
        assertEquals("尚未檢查更新，不應先抓清單", 0, fetches.get());
        SwingUtilities.invokeAndWait(() -> panel().downloadButtonFor(ID).doClick());
        waitUntil(() -> panel().downloadButtonFor(ID) == null && !panel().isDownloadBusy(ID), "自動抓清單後下載安裝完成");
        assertTrue(fetches.get() >= 1);
        SwingUtilities.invokeAndWait(() -> assertFalse(panel().catalogStatusText().contains("請先檢查更新")));
        assertFalse(folder().state().removedOfficialIds().contains(ID));
        try (java.util.stream.Stream<Path> files = Files.list(PluginFolder.defaultDir())) {
            assertTrue(files.anyMatch(f -> f.getFileName().toString().contains(ID) && f.toString().endsWith(".jar")));
        }
    }

    @Test
    public void downloadOfIdMissingFromFetchedManifestPrunesItWithMessage() throws Exception {
        // 沒有清單也沒有快取：已移除列先照舊顯示，點下去才拉清單並發現已下架
        folder().state().markOfficialRemoved("old-official");
        startApp(uri -> uncheckedManifest(), false);
        waitUntil(() -> panel().downloadButtonFor("old-official") != null, "殘留列出現");
        SwingUtilities.invokeAndWait(() -> panel().downloadButtonFor("old-official").doClick());
        waitUntil(() -> !panel().pluginIds().contains("old-official"), "殘留列從畫面移除");
        waitUntil(() -> panel().catalogStatusText().contains("已不在官方外掛清單"), "顯示已下架提示");
        assertFalse(folder().state().removedOfficialIds().contains("old-official"));
    }

    @Test
    public void downloadWhenManifestFetchFailsShowsNetworkError() throws Exception {
        folder().state().markOfficialRemoved(ID);
        startApp(uri -> {
            throw new IOException("測試用：網路斷線");
        }, false);
        waitUntil(() -> panel().downloadButtonFor(ID) != null, "已移除列出現");
        SwingUtilities.invokeAndWait(() -> panel().downloadButtonFor(ID).doClick());
        waitUntil(() -> panel().catalogStatusText().startsWith("無法下載：無法取得官方外掛清單"), "顯示連線錯誤");
        waitUntil(() -> "下載安裝".equals(panel().downloadButtonFor(ID).getText()), "按鈕還原");
        SwingUtilities.invokeAndWait(() -> {
            CandyButton b = panel().downloadButtonFor(ID);
            assertNotNull(b);
            assertTrue(b.isEnabled());
        });
        assertTrue("網路失敗不清掉紀錄", folder().state().removedOfficialIds().contains(ID));
    }
}
