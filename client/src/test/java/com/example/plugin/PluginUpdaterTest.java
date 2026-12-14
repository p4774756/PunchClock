package com.example.plugin;

import com.example.ClientUpdatePolicy;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1361 逐一比對外掛，只下載有變動的 jar 並校驗 sha256。 */
public class PluginUpdaterTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String BASE = "https://github.com/p4774756/PunchClock/releases/download/v4.5.0/";
    private static final String SHA_A = "a".repeat(64);
    private static final String SHA_B = "b".repeat(64);

    private static String entry(String id, String version, String minCore, int api, String sha, long size) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"version\":\"" + version + "\","
                + "\"minCoreVersion\":\"" + minCore + "\",\"apiVersion\":" + api + ","
                + "\"url\":\"" + BASE + PluginFolder.jarFileName(id) + "\",\"sha256\":\"" + sha + "\",\"size\":" + size + "}";
    }

    private static PluginsManifest manifest(String... entries) {
        return PluginsManifest.parse("{\"schema\":1,\"core\":{\"version\":\"4.5.0\",\"sourceDigest\":\"" + "c".repeat(64)
                + "\"},\"plugins\":[" + String.join(",", entries) + "]}");
    }

    @Test
    public void planDownloadsOnlyChangedNewAndCompatiblePlugins() {
        PluginsManifest m = manifest(
                entry("same", "1.0.0", "4.0.0", 2, SHA_A, 10),
                entry("changed", "1.0.1", "4.0.0", 2, SHA_B, 10),
                entry("brand-new", "1.0.0", "4.0.0", 2, SHA_A, 10),
                entry("deleted", "1.0.0", "4.0.0", 2, SHA_A, 10),
                entry("older", "0.9.0", "4.0.0", 2, SHA_B, 10),
                entry("needs-core", "2.0.0", "9.0.0", 2, SHA_B, 10),
                entry("needs-api", "2.0.0", "4.0.0", 99, SHA_B, 10));
        Map<String, PluginUpdater.Installed> installed = new HashMap<>();
        installed.put("same", new PluginUpdater.Installed("1.0.0", SHA_A));
        installed.put("changed", new PluginUpdater.Installed("1.0.0", SHA_A));
        installed.put("older", new PluginUpdater.Installed("1.0.0", SHA_A));
        installed.put("needs-core", new PluginUpdater.Installed("1.0.0", SHA_A));
        installed.put("needs-api", new PluginUpdater.Installed("1.0.0", SHA_A));

        List<PluginsManifest.Entry> todo = PluginUpdater.plan(m, installed, Set.of("deleted", "same"), Set.of("deleted"),
                "4.5.0", PluginApi.VERSION);

        List<String> ids = new ArrayList<>();
        todo.forEach(e -> ids.add(e.descriptor.id()));
        assertEquals(List.of("changed", "brand-new"), ids);
        // 主程式也要更新時，用新版號判斷
        assertTrue(PluginUpdater.plan(m, installed, Set.of(), Set.of(), "9.0.0", PluginApi.VERSION).stream()
                .anyMatch(e -> e.descriptor.id().equals("needs-core")));
    }

    @Test
    public void manifestSkipsMalformedEntries() {
        PluginsManifest m = PluginsManifest.parse("{\"plugins\":[{\"id\":\"x\"},"
                + entry("ok", "1.0.0", "", 2, SHA_A, 5) + ",\"junk\"]}");
        assertEquals(1, m.plugins().size());
        assertEquals("ok", m.plugins().get(0).descriptor.id());
    }

    @Test
    public void syncStagesVerifiedDownloadsAndRejectsBadChecksum() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJars.write(folder.jarFor("good"), "good", "good", "1.0.0", "", PluginApi.VERSION);

        Path built = PluginJars.write(tmp.getRoot().toPath().resolve("good-new.jar"), "good", "good", "1.1.0", "", 2);
        byte[] goodBytes = Files.readAllBytes(built);
        String goodSha = ClientUpdatePolicy.sha256(built);
        Path other = PluginJars.write(tmp.getRoot().toPath().resolve("new.jar"), "fresh", "fresh", "1.0.0", "", 2);
        byte[] freshBytes = Files.readAllBytes(other);

        PluginsManifest m = manifest(
                entry("good", "1.1.0", "", 2, goodSha, goodBytes.length),
                entry("fresh", "1.0.0", "", 2, SHA_B, freshBytes.length)); // sha 對不上
        Map<String, byte[]> served = Map.of(
                BASE + PluginFolder.jarFileName("good"), goodBytes,
                BASE + PluginFolder.jarFileName("fresh"), freshBytes);
        List<String> fetched = new ArrayList<>();
        PluginUpdater updater = new PluginUpdater(folder, (URI uri) -> {
            fetched.add(uri.toString());
            byte[] body = served.get(uri.toString());
            if (body == null) {
                throw new IOException("404");
            }
            return new ByteArrayInputStream(body);
        }, s -> { });

        PluginUpdater.Outcome outcome = updater.sync(m, "4.5.0");

        assertEquals(List.of("good v1.1.0"), outcome.updated);
        assertEquals(List.of("fresh v1.0.0"), outcome.failed);
        Path staged = dir.resolve(PluginFolder.jarFileName("good") + PluginFolder.STAGED_SUFFIX);
        assertTrue(Files.isRegularFile(staged));
        assertFalse(Files.exists(dir.resolve(PluginFolder.jarFileName("fresh") + PluginFolder.STAGED_SUFFIX)));
        assertEquals("1.0.0", PluginDescriptor.read(folder.jarFor("good")).version()); // 下次啟動才換

        // 再檢查一次：已下載待套用的不會重抓
        fetched.clear();
        PluginUpdater.Outcome again = updater.sync(m, "4.5.0");
        assertTrue(again.updated.isEmpty());
        assertFalse(fetched.contains(BASE + PluginFolder.jarFileName("good")));

        assertEquals(1, folder.applyStaged());
        assertEquals("1.1.0", PluginDescriptor.read(folder.jarFor("good")).version());
    }

    @Test
    public void refusesUrlsOutsideGithubReleases() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginsManifest m = PluginsManifest.parse("{\"plugins\":[{\"id\":\"evil\",\"version\":\"1.0.0\","
                + "\"url\":\"https://example.com/evil.jar\",\"sha256\":\"" + SHA_A + "\",\"size\":3}]}");
        PluginUpdater updater = new PluginUpdater(new PluginFolder(dir, s -> { }),
                uri -> new ByteArrayInputStream(new byte[]{1, 2, 3}), s -> { });
        PluginUpdater.Outcome outcome = updater.sync(m, "4.5.0");
        assertTrue(outcome.updated.isEmpty());
        assertEquals(1, outcome.failed.size());
    }

    /** #1430：資料夾裡還沒有的官方外掛，「下載安裝」直接放成正式 jar（才能馬上熱載入），並清除已移除紀錄。 */
    @Test
    public void downloadOfficialInstallsDirectlyWhenNotPresent() throws Exception {
        PluginFolder folder = new PluginFolder(tmp.getRoot().toPath().resolve("plugins"), s -> { });
        Path built = PluginJars.write(tmp.getRoot().toPath().resolve("built.jar"), "tool", "tool", "1.0.0", "", 2);
        byte[] body = Files.readAllBytes(built);
        PluginsManifest m = manifest(entry("tool", "1.0.0", "4.0.0", 2, ClientUpdatePolicy.sha256(built), body.length));
        folder.state().markOfficialRemoved("tool");
        PluginUpdater updater = new PluginUpdater(folder, uri -> new ByteArrayInputStream(body), s -> { });
        updater.downloadOfficial(m.plugins().get(0));
        assertTrue("正式 jar 在", Files.isRegularFile(folder.jarFor("tool")));
        assertFalse("不留 .new", Files.exists(folder.dir().resolve(PluginFolder.jarFileName("tool") + PluginFolder.STAGED_SUFFIX)));
        assertTrue(folder.installedById().containsKey("tool"));
        assertFalse(folder.state().removedOfficialIds().contains("tool"));
    }

    /** #1430：同 id 的 jar 已在資料夾（可能正在執行）時仍存成 .new，不覆蓋執行中的檔案。 */
    @Test
    public void downloadOfficialStagesWhenJarAlreadyThere() throws Exception {
        PluginFolder folder = new PluginFolder(tmp.getRoot().toPath().resolve("plugins"), s -> { });
        PluginJars.write(folder.jarFor("tool"), "tool", "tool", "1.0.0", "", 2);
        Path built = PluginJars.write(tmp.getRoot().toPath().resolve("built.jar"), "tool", "tool", "1.1.0", "", 2);
        byte[] body = Files.readAllBytes(built);
        PluginsManifest m = manifest(entry("tool", "1.1.0", "4.0.0", 2, ClientUpdatePolicy.sha256(built), body.length));
        new PluginUpdater(folder, uri -> new ByteArrayInputStream(body), s -> { }).downloadOfficial(m.plugins().get(0));
        assertTrue(Files.isRegularFile(folder.dir().resolve(PluginFolder.jarFileName("tool") + PluginFolder.STAGED_SUFFIX)));
        assertEquals("1.0.0", PluginDescriptor.read(folder.jarFor("tool")).version());
    }

    /** #1512：檢查只比對、不下載；只列本機已裝且有新版的外掛，不含沒裝的新外掛。 */
    @Test
    public void availableUpdatesListsOnlyInstalledNewerPluginsAndDownloadsNothing() throws Exception {
        PluginFolder folder = new PluginFolder(tmp.getRoot().toPath().resolve("plugins"), s -> { });
        PluginJars.write(folder.jarFor("a"), "a", "a", "1.0.0", "", PluginApi.VERSION);
        PluginJars.write(folder.jarFor("b"), "b", "b", "1.0.0", "", PluginApi.VERSION);
        Path sameB = folder.jarFor("b");
        PluginsManifest m = manifest(
                entry("a", "1.2.0", "", 2, SHA_B, 10),
                entry("b", "1.0.0", "", 2, ClientUpdatePolicy.sha256(sameB), 10),
                entry("brand-new", "1.0.0", "", 2, SHA_B, 10));
        PluginUpdater updater = new PluginUpdater(folder, uri -> {
            throw new IOException("檢查時不該下載：" + uri);
        }, s -> { });

        List<String> ids = new ArrayList<>();
        updater.availableUpdates(m, "4.5.0").forEach(e -> ids.add(e.descriptor.id()));
        assertEquals(List.of("a"), ids);
        assertTrue(updater.availableUpdates(null, "4.5.0").isEmpty());
    }

    /** #1512：按「更新」才下載，存成 .new，之後不會再被列為有新版。 */
    @Test
    public void updateStagesOnePluginAndItStopsBeingListed() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJars.write(folder.jarFor("a"), "a", "a", "1.0.0", "", PluginApi.VERSION);
        Path built = PluginJars.write(tmp.getRoot().toPath().resolve("a-new.jar"), "a", "a", "1.2.0", "", 2);
        byte[] bytes = Files.readAllBytes(built);
        PluginsManifest m = manifest(entry("a", "1.2.0", "", 2, ClientUpdatePolicy.sha256(built), bytes.length));
        PluginUpdater updater = new PluginUpdater(folder, uri -> new ByteArrayInputStream(bytes), s -> { });

        PluginsManifest.Entry found = updater.availableUpdates(m, "4.5.0").get(0);
        updater.update(found);

        assertTrue(Files.isRegularFile(dir.resolve(PluginFolder.jarFileName("a") + PluginFolder.STAGED_SUFFIX)));
        assertEquals("1.0.0", PluginDescriptor.read(folder.jarFor("a")).version());
        assertTrue(updater.availableUpdates(m, "4.5.0").isEmpty());
    }

    private PluginUpdater retryUpdater(PluginFolder folder, List<byte[]> responses, List<String> logs) {
        int[] calls = {0};
        return new PluginUpdater(folder, uri -> {
            byte[] body = responses.get(Math.min(calls[0]++, responses.size() - 1));
            return new ByteArrayInputStream(body);
        }, logs::add);
    }

    /** #1559：第一次下載被截斷（校驗失敗）時自動重試一次，第二次完整就成功。 */
    @Test
    public void checksumFailureIsRetriedOnceAndSucceeds() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJars.write(folder.jarFor("a"), "a", "a", "1.0.0", "", PluginApi.VERSION);
        Path built = PluginJars.write(tmp.getRoot().toPath().resolve("a-new.jar"), "a", "a", "1.2.0", "", 2);
        byte[] bytes = Files.readAllBytes(built);
        byte[] truncated = java.util.Arrays.copyOf(bytes, bytes.length / 2);
        PluginsManifest m = manifest(entry("a", "1.2.0", "", 2, ClientUpdatePolicy.sha256(built), bytes.length));
        List<String> logs = new ArrayList<>();
        PluginUpdater updater = retryUpdater(folder, List.of(truncated, bytes), logs);

        updater.update(m.plugins().get(0));

        assertTrue(Files.isRegularFile(dir.resolve(PluginFolder.jarFileName("a") + PluginFolder.STAGED_SUFFIX)));
        assertTrue(logs.stream().anyMatch(l -> l.contains("重試")));
    }

    /** #1559：重試後仍然校驗失敗，丟出「檔案校驗失敗」並且不留暫存檔。 */
    @Test
    public void checksumFailureTwiceReportsShortReason() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJars.write(folder.jarFor("a"), "a", "a", "1.0.0", "", PluginApi.VERSION);
        Path built = PluginJars.write(tmp.getRoot().toPath().resolve("a-new.jar"), "a", "a", "1.2.0", "", 2);
        byte[] bytes = Files.readAllBytes(built);
        byte[] truncated = java.util.Arrays.copyOf(bytes, bytes.length / 2);
        PluginsManifest m = manifest(entry("a", "1.2.0", "", 2, ClientUpdatePolicy.sha256(built), bytes.length));
        PluginUpdater updater = retryUpdater(folder, List.of(truncated), new ArrayList<>());

        try {
            updater.update(m.plugins().get(0));
            org.junit.Assert.fail("應該校驗失敗");
        } catch (IOException e) {
            assertEquals("檔案校驗失敗", PluginUpdater.shortReason(e));
        }
        assertFalse(Files.exists(dir.resolve(PluginFolder.jarFileName("a") + PluginFolder.STAGED_SUFFIX)));
        try (java.util.stream.Stream<Path> files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.getFileName().toString().startsWith(".download-")));
        }
    }

    @Test
    public void shortReasonForOtherErrors() {
        assertEquals("下載失敗", PluginUpdater.shortReason(new IOException("offline")));
        assertEquals("下載中斷", PluginUpdater.shortReason(
                new PluginUpdater.TransferInterruptedException(new IOException("eof"))));
        assertEquals("發生錯誤", PluginUpdater.shortReason(new IllegalStateException("x")));
    }

    @Test
    public void installedPluginMissingFromManifestIsIgnoredNotRemoved() {
        // 外掛已下架、從線上清單移除：已安裝的使用者不會因此出錯，只是不再有更新、也不會被刪或重新下載
        PluginsManifest m = manifest(entry("quote", "1.0.0", "4.0.0", 2, SHA_A, 10));
        Map<String, PluginUpdater.Installed> installed = new HashMap<>();
        installed.put("acupoints", new PluginUpdater.Installed("1.3.2", SHA_B));
        installed.put("quote", new PluginUpdater.Installed("1.0.0", SHA_A));
        assertTrue(PluginUpdater.plan(m, installed, Set.of("acupoints", "quote"), Set.of(), "4.5.0", PluginApi.VERSION)
                .isEmpty());
        assertTrue(PluginUpdater.needsNewerCore(m, installed, "4.5.0", PluginApi.VERSION).isEmpty());
    }
}
