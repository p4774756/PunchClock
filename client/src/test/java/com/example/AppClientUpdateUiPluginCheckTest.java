package com.example;

import com.example.plugin.PluginFolder;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginSettingsCoordinator;
import com.example.service.GithubReleaseUpdateCheck;
import com.example.service.PluginUpdateSync;
import com.example.service.TestPluginSync;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1512：外掛頁「檢查更新」同時重掃資料夾與檢查線上清單，有新版只標示、不自動下載。 */
public class AppClientUpdateUiPluginCheckTest {

    private static final String CLOUD = "https://cloud.example.test";
    private static final String GH = "https://github.com/p4774756/PunchClock/releases/download/v9.9.9/";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static byte[] jar(String id, String version) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream zip = new JarOutputStream(bytes)) {
            zip.putNextEntry(new JarEntry("META-INF/syshelper-plugin.properties"));
            zip.write(("id=" + id + "\nname=" + id + "\nversion=" + version
                    + "\nminCoreVersion=\napiVersion=2\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static String sha(byte[] data) throws Exception {
        return String.format("%064x", new java.math.BigInteger(1, MessageDigest.getInstance("SHA-256").digest(data)));
    }

    private static String entry(String id, String version, byte[] data) throws Exception {
        return "{\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"version\":\"" + version
                + "\",\"minCoreVersion\":\"\",\"apiVersion\":2,\"url\":\"" + GH + "syshelper-plugin-" + id
                + ".jar\",\"sha256\":\"" + sha(data) + "\",\"size\":" + data.length + "}";
    }

    private static String manifest(String... entries) {
        return "{\"schema\":1,\"core\":{\"version\":\"9.9.9\",\"sourceDigest\":\"" + "c".repeat(64)
                + "\"},\"plugins\":[" + String.join(",", entries) + "]}";
    }

    private PluginFolder folderWith(String... idVersions) throws IOException {
        Path dir = tmp.newFolder("plugins").toPath();
        PluginFolder folder = new PluginFolder(dir, s -> { });
        for (int i = 0; i < idVersions.length; i += 2) {
            Files.write(folder.jarFor(idVersions[i]), jar(idVersions[i], idVersions[i + 1]));
        }
        return folder;
    }

    private AppClientUpdateUi.PluginCheck check(AppClientUpdateUi ui) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<AppClientUpdateUi.PluginCheck> out = new AtomicReference<>();
        ui.checkPlugins(c -> {
            out.set(c);
            done.countDown();
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> { });
        return out.get();
    }

    @Test
    public void failedFetchStillRescansAndSaysLocalCache() throws Exception {
        PluginFolder folder = folderWith();
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, new PluginManager(s -> { }), null);
        AppClientUpdateUi ui = new AppClientUpdateUi(coordinator);
        ui.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("no network");
        }), Runnable::run);
        ui.usePluginSyncForTests(TestPluginSync.create(folder, uri -> {
            throw new IOException("no network");
        }, uri -> {
            throw new IOException("no network");
        }, s -> { }));

        AppClientUpdateUi.PluginCheck result = check(ui);
        assertFalse(result.fetched);
        assertNotNull(result.snapshot);
        assertTrue(result.updates.isEmpty());
        assertEquals("檢查失敗（使用本機快取）", result.statusText());
    }

    @Test
    public void cloudRouteListsNewerPluginsWithoutDownloadingAnything() throws Exception {
        PluginFolder folder = folderWith("alpha", "1.0.0", "beta", "1.0.0", "gamma", "1.0.0");
        byte[] a2 = jar("alpha", "1.1.0");
        byte[] b2 = jar("beta", "2.0.0");
        byte[] g1 = Files.readAllBytes(folder.jarFor("gamma"));
        String json = manifest(entry("alpha", "1.1.0", a2), entry("beta", "2.0.0", b2), entry("gamma", "1.0.0", g1));
        List<URI> requested = new ArrayList<>();
        PluginUpdateSync sync = TestPluginSync.cloud(folder, uri -> {
            requested.add(uri);
            return json;
        }, uri -> {
            throw new IOException("檢查時不該下載：" + uri);
        }, s -> { }, CLOUD);
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, new PluginManager(s -> { }), null);
        AppClientUpdateUi ui = new AppClientUpdateUi(coordinator);
        ui.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("開雲端不該連 GitHub：" + uri);
        }), Runnable::run);
        ui.usePluginSyncForTests(sync);

        AppClientUpdateUi.PluginCheck result = check(ui);

        assertTrue(result.fetched);
        assertEquals(List.of("alpha", "beta"), new ArrayList<>(result.updates.keySet()));
        assertEquals("2 個外掛有新版", result.statusText());
        assertEquals(1, requested.size());
        assertEquals(CLOUD + PluginUpdateSync.CLOUD_MANIFEST_PATH, requested.get(0).toString());
        assertFalse("沒有自動下載", Files.exists(folder.dir().resolve(
                PluginFolder.jarFileName("alpha") + ".new")));
    }

    @Test
    public void upToDateSaysSo() throws Exception {
        PluginFolder folder = folderWith("alpha", "1.0.0");
        byte[] a1 = Files.readAllBytes(folder.jarFor("alpha"));
        String json = manifest(entry("alpha", "1.0.0", a1));
        PluginUpdateSync sync = TestPluginSync.cloud(folder, uri -> json, uri -> {
            throw new IOException("不該下載");
        }, s -> { }, CLOUD);
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, new PluginManager(s -> { }), null);
        AppClientUpdateUi ui = new AppClientUpdateUi(coordinator);
        ui.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("x");
        }), Runnable::run);
        ui.usePluginSyncForTests(sync);

        AppClientUpdateUi.PluginCheck result = check(ui);
        assertTrue(result.updates.isEmpty());
        assertEquals("已是最新", result.statusText());
    }

    @Test
    public void updateDownloadsOnlyWhatWasAskedAndReportsCount() throws Exception {
        PluginFolder folder = folderWith("alpha", "1.0.0", "beta", "1.0.0");
        byte[] a2 = jar("alpha", "1.1.0");
        byte[] b2 = jar("beta", "2.0.0");
        String json = manifest(entry("alpha", "1.1.0", a2), entry("beta", "2.0.0", b2));
        List<String> downloaded = new ArrayList<>();
        PluginUpdateSync sync = TestPluginSync.cloud(folder, uri -> json, uri -> {
            downloaded.add(uri.toString());
            return new ByteArrayInputStream(uri.toString().contains("alpha") ? a2 : b2);
        }, s -> { }, CLOUD);
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, new PluginManager(s -> { }), null);
        AppClientUpdateUi ui = new AppClientUpdateUi(coordinator);
        ui.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("x");
        }), Runnable::run);
        ui.usePluginSyncForTests(sync);
        AppClientUpdateUi.PluginCheck found = check(ui);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<AppClientUpdateUi.PluginUpdateResult> out = new AtomicReference<>();
        ui.updatePlugins(List.of(found.updates.get("alpha")), r -> {
            out.set(r);
            done.countDown();
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> { });

        assertEquals("已更新 1 個外掛", out.get().statusText());
        assertEquals(List.of("alpha v1.1.0"), out.get().updatedLabels);
        assertEquals(1, downloaded.size());
        assertTrue(downloaded.get(0).startsWith(CLOUD + "/api/client-update/plugins/"));
        assertTrue(Files.isRegularFile(folder.dir().resolve(
                PluginFolder.jarFileName("alpha") + ".new")));
        assertFalse(Files.exists(folder.dir().resolve(PluginFolder.jarFileName("beta") + ".new")));
        // 下載完成後再檢查，只剩 beta 還有新版
        assertEquals(List.of("beta"), new ArrayList<>(check(ui).updates.keySet()));
    }

    @Test
    public void failedUpdateIsReportedAndLeavesNoStagedFile() throws Exception {
        PluginFolder folder = folderWith("alpha", "1.0.0");
        byte[] a2 = jar("alpha", "1.1.0");
        String json = manifest(entry("alpha", "1.1.0", a2));
        PluginUpdateSync sync = TestPluginSync.cloud(folder, uri -> json, uri -> {
            throw new IOException("offline");
        }, s -> { }, CLOUD);
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, new PluginManager(s -> { }), null);
        AppClientUpdateUi ui = new AppClientUpdateUi(coordinator);
        ui.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("x");
        }), Runnable::run);
        ui.usePluginSyncForTests(sync);
        AppClientUpdateUi.PluginCheck found = check(ui);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<AppClientUpdateUi.PluginUpdateResult> out = new AtomicReference<>();
        ui.updatePlugins(found.updates.values(), r -> {
            out.set(r);
            done.countDown();
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("更新失敗：alpha（下載失敗）", out.get().statusText());
        assertTrue(out.get().updatedIds.isEmpty());
    }

    @Test
    public void statusTellsUserToUpdateCoreFirstWhenNewPluginNeedsNewerApi() {
        java.util.Map<String, com.example.plugin.PluginsManifest.Entry> none = new java.util.LinkedHashMap<>();
        java.util.Map<String, com.example.plugin.PluginsManifest.Entry> one = new java.util.LinkedHashMap<>();
        one.put("quote", null);
        assertEquals("1 個外掛的新版需先更新主程式",
                new AppClientUpdateUi.PluginCheck(true, null, none, one).statusText());
        java.util.Map<String, com.example.plugin.PluginsManifest.Entry> upd = new java.util.LinkedHashMap<>();
        upd.put("formatter", null);
        assertEquals("1 個外掛有新版；1 個外掛的新版需先更新主程式",
                new AppClientUpdateUi.PluginCheck(true, null, upd, one).statusText());
        assertEquals("已是最新", new AppClientUpdateUi.PluginCheck(true, null, none, none).statusText());
    }

    // ===== #1606 待重啟更新累計（以磁碟上的 .new 為準） =====

    private AppClientUpdateUi.PluginUpdateResult update(AppClientUpdateUi ui, com.example.plugin.PluginsManifest.Entry entry)
            throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<AppClientUpdateUi.PluginUpdateResult> out = new AtomicReference<>();
        ui.updatePlugins(List.of(entry), r -> {
            out.set(r);
            done.countDown();
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> { });
        return out.get();
    }

    @Test
    public void pendingRestartUpdatesAccumulateAcrossSeparateClicks() throws Exception {
        PluginFolder folder = folderWith("alpha", "1.0.0", "beta", "1.0.0");
        byte[] a2 = jar("alpha", "1.1.0");
        byte[] b2 = jar("beta", "2.0.0");
        String json = manifest(entry("alpha", "1.1.0", a2), entry("beta", "2.0.0", b2));
        PluginUpdateSync sync = TestPluginSync.cloud(folder, uri -> json,
                uri -> new ByteArrayInputStream(uri.toString().contains("alpha") ? a2 : b2), s -> { }, CLOUD);
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, new PluginManager(s -> { }), null);
        AppClientUpdateUi ui = new AppClientUpdateUi(coordinator);
        ui.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("x");
        }), Runnable::run);
        ui.usePluginSyncForTests(sync);
        AppClientUpdateUi.PluginCheck found = check(ui);
        assertEquals("還沒下載：沒有待套用", "", ui.pluginUpdateNote());

        AppClientUpdateUi.PluginUpdateResult first = update(ui, found.updates.get("alpha"));
        assertEquals("已下載 1 個外掛更新，重新啟動後套用", first.statusText(coordinator.pendingUpdates().size()));
        assertEquals("已下載 1 個外掛更新（alpha v1.1.0），重新啟動 SysHelper 後套用。", ui.pluginUpdateNote());
        // 讓 alpha 的待套用檔比 beta 早，排序才穩定（依下載先後）
        Path alphaNew = folder.dir().resolve(PluginFolder.jarFileName("alpha") + ".new");
        Files.setLastModifiedTime(alphaNew, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() - 60_000));

        AppClientUpdateUi.PluginUpdateResult second = update(ui, found.updates.get("beta"));
        assertEquals("第二次單獨更新後仍是累計 2 個", "已下載 2 個外掛更新，重新啟動後套用",
                second.statusText(coordinator.pendingUpdates().size()));
        assertEquals("已下載 2 個外掛更新（alpha v1.1.0、beta v2.0.0），重新啟動 SysHelper 後套用。", ui.pluginUpdateNote());
        assertEquals("已下載 2 個外掛更新，重新啟動後套用", ui.pluginPendingStatus());
        java.util.Map<String, String> rows =
                com.example.plugin.PendingPluginUpdates.rowTexts(coordinator.pendingUpdates());
        assertEquals("v1.0.0 → v1.1.0，重啟後套用", rows.get("alpha"));
        assertEquals("v1.0.0 → v2.0.0，重啟後套用", rows.get("beta"));

        // 同一個外掛再按一次更新：不重複計
        update(ui, found.updates.get("alpha"));
        assertEquals(2, coordinator.pendingUpdates().size());
        assertEquals(1, ui.pluginUpdateNote().split("alpha v1.1.0", -1).length - 1);

        // 重新檢查後仍維持（兩個都已下載，不再列為有新版）
        assertTrue(check(ui).updates.isEmpty());
        assertEquals(2, coordinator.pendingUpdates().size());

        // 重啟套用後清空
        assertEquals(2, folder.applyStaged());
        assertTrue(coordinator.pendingUpdates().isEmpty());
        assertEquals("", ui.pluginUpdateNote());
        assertEquals("", ui.pluginPendingStatus());
    }

    @Test
    public void failedDownloadIsNotCountedAsPending() throws Exception {
        PluginFolder folder = folderWith("alpha", "1.0.0", "beta", "1.0.0");
        byte[] a2 = jar("alpha", "1.1.0");
        byte[] b2 = jar("beta", "2.0.0");
        String json = manifest(entry("alpha", "1.1.0", a2), entry("beta", "2.0.0", b2));
        PluginUpdateSync sync = TestPluginSync.cloud(folder, uri -> json, uri -> {
            if (uri.toString().contains("beta")) {
                throw new IOException("offline");
            }
            return new ByteArrayInputStream(a2);
        }, s -> { }, CLOUD);
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, new PluginManager(s -> { }), null);
        AppClientUpdateUi ui = new AppClientUpdateUi(coordinator);
        ui.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("x");
        }), Runnable::run);
        ui.usePluginSyncForTests(sync);
        AppClientUpdateUi.PluginCheck found = check(ui);
        update(ui, found.updates.get("alpha"));
        AppClientUpdateUi.PluginUpdateResult failed = update(ui, found.updates.get("beta"));
        assertTrue(failed.updatedIds.isEmpty());
        assertEquals("已下載 1 個外掛更新（alpha v1.1.0），重新啟動 SysHelper 後套用。", ui.pluginUpdateNote());
        assertEquals("全部失敗時維持原本的失敗說法", "更新失敗：beta（下載失敗）", failed.statusText(1));
        assertEquals(1, coordinator.pendingUpdates().size());
    }

    @Test
    public void brokenStagedFileIsIgnored() throws Exception {
        PluginFolder folder = folderWith("alpha", "1.0.0");
        Files.write(folder.dir().resolve(PluginFolder.jarFileName("alpha") + ".new"), new byte[] {1, 2, 3});
        assertTrue(folder.stagedUpdates().isEmpty());
    }
}
