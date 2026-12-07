package com.example;

import com.example.plugin.PluginFolder;
import com.example.service.GithubReleaseUpdateCheck;
import com.example.service.PluginUpdateSync;
import com.example.service.TestPluginSync;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import javax.net.ssl.SSLSession;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1512：「版本」分頁只檢查主程式——即使 GitHub Release 附了 plugins.json，也不會去抓外掛清單或下載外掛。
 * 需要視窗環境（xvfb）；headless 時略過。
 */
public class Issue1512VersionTabCoreOnlyTest {

    private static final String SHA = "ab".repeat(32);
    private static final String BASE = "https://github.com/p4774756/PunchClock/releases/download/v9.9.9/";

    private String oldHome;
    private App app;

    @Before
    public void setUp() throws Exception {
        Assume.assumeFalse("需要視窗環境", GraphicsEnvironment.isHeadless());
        Path home = Files.createTempDirectory("syshelper-1512-");
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
    }

    @After
    public void tearDown() {
        if (oldHome != null) {
            System.setProperty("user.home", oldHome);
        }
        if (app != null) {
            SwingUtilities.invokeLater(app::dispose);
        }
    }

    private static String asset(String name, long size) {
        return "{\"name\":\"" + name + "\",\"size\":" + size + ",\"digest\":\"sha256:" + SHA
                + "\",\"browser_download_url\":\"" + BASE + name + "\"}";
    }

    private static HttpResponse<String> ok(String body) {
        return new HttpResponse<>() {
            public int statusCode() { return 200; }
            public HttpRequest request() { return null; }
            public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
            public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (a, b) -> true); }
            public String body() { return body; }
            public Optional<SSLSession> sslSession() { return Optional.empty(); }
            public URI uri() { return URI.create("https://api.test"); }
            public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
        };
    }

    @Test
    public void githubVersionCheckNeverFetchesPluginManifestOrJars() throws Exception {
        String release = "{\"tag_name\":\"v9.9.9\",\"name\":\"v9.9.9\",\"draft\":false,\"prerelease\":false,"
                + "\"published_at\":\"2026-12-07T00:00:00Z\",\"body\":\"- 測試\",\"assets\":["
                + asset("SysHelper.jar", 13_000_000) + "," + asset("SysHelper-core.jar", 1_600_000) + ","
                + asset("syshelper-plugin-pdf-tagger.jar", 4_000_000) + "," + asset("plugins.json", 900) + "]}";
        List<String> pluginRequests = Collections.synchronizedList(new ArrayList<>());
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setSize(900, 700);
            PluginFolder folder = new PluginFolder(PluginFolder.defaultDir(), s -> { });
            PluginUpdateSync sync = TestPluginSync.create(folder, uri -> {
                pluginRequests.add(uri.toString());
                return "{}";
            }, uri -> {
                pluginRequests.add(uri.toString());
                throw new java.io.IOException("版本頁不該下載外掛");
            }, s -> { });
            app.clientUpdateUi.usePluginSyncForTests(sync);
            app.clientUpdateUi.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri ->
                    uri.getPath().endsWith("/releases/latest") ? ok(release)
                            : ok("[" + release + "]")), Runnable::run);
            app.clientUpdateUi.checkGithubNow();
        });
        for (int i = 0; i < 20 && app.pendingManualCheck; i++) {
            Thread.sleep(100);
            SwingUtilities.invokeAndWait(() -> { });
        }
        assertNotNull("主程式有新版仍要提示", app.offeredUpdate);
        assertTrue(app.offeredUpdate.path.endsWith("/SysHelper-core.jar"));
        assertEquals("版本頁不碰外掛清單與外掛 jar：" + pluginRequests, 0, pluginRequests.size());
    }

    private static byte[] pluginJar(String id, String version) throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.jar.JarOutputStream zip = new java.util.jar.JarOutputStream(bytes)) {
            zip.putNextEntry(new java.util.jar.JarEntry("META-INF/syshelper-plugin.properties"));
            zip.write(("id=" + id + "\nname=" + id + "\nversion=" + version
                    + "\nminCoreVersion=\napiVersion=2\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static String sha256(byte[] data) throws Exception {
        return String.format("%064x", new java.math.BigInteger(1,
                java.security.MessageDigest.getInstance("SHA-256").digest(data)));
    }

    private java.awt.Component find(java.awt.Container root, String name) {
        for (java.awt.Component c : root.getComponents()) {
            if (name.equals(c.getName())) {
                return c;
            }
            if (c instanceof java.awt.Container) {
                java.awt.Component deeper = find((java.awt.Container) c, name);
                if (deeper != null) {
                    return deeper;
                }
            }
        }
        return null;
    }

    private void waitFor(java.util.function.BooleanSupplier cond, String what) throws Exception {
        for (int i = 0; i < 100; i++) {
            boolean[] ok = new boolean[1];
            SwingUtilities.invokeAndWait(() -> ok[0] = cond.getAsBoolean());
            if (ok[0]) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("逾時：" + what);
    }

    /** 外掛頁真的接起來：按「檢查更新」→ 標「有新版」→ 按「更新」才下載 → 出現「立即重啟」。 */
    @Test
    public void pluginPageCheckThenUpdateEndToEnd() throws Exception {
        Path plugins = Path.of(System.getProperty("user.home"), ".punchclock", "plugins");
        Files.createDirectories(plugins);
        Files.write(plugins.resolve("syshelper-plugin-pdf-tagger.jar"), pluginJar("pdf-tagger", "1.0.0"));
        byte[] fresh = pluginJar("pdf-tagger", "1.1.0");
        String manifest = "{\"schema\":1,\"core\":{\"version\":\"9.9.9\",\"sourceDigest\":\"" + "c".repeat(64)
                + "\"},\"plugins\":[{\"id\":\"pdf-tagger\",\"name\":\"pdf-tagger\",\"version\":\"1.1.0\","
                + "\"minCoreVersion\":\"\",\"apiVersion\":2,\"url\":\"" + BASE + "syshelper-plugin-pdf-tagger.jar\","
                + "\"sha256\":\"" + sha256(fresh) + "\",\"size\":" + fresh.length + "}]}";
        List<String> downloads = Collections.synchronizedList(new ArrayList<>());
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setSize(900, 700);
            app.setVisible(true);
            PluginFolder folder = new PluginFolder(PluginFolder.defaultDir(), s -> { });
            app.clientUpdateUi.usePluginSyncForTests(TestPluginSync.create(folder, uri -> {
                assertTrue(uri.toString(), uri.toString().equals(BASE + "plugins.json"));
                return manifest;
            }, uri -> {
                downloads.add(uri.toString());
                return new java.io.ByteArrayInputStream(fresh);
            }, s -> { }));
            // 關雲端：清單網址來自 GitHub Release 的 plugins.json（#1488 路徑）
            String release = "{\"tag_name\":\"v9.9.9\",\"name\":\"v9.9.9\",\"draft\":false,\"prerelease\":false,"
                    + "\"published_at\":\"2026-12-07T00:00:00Z\",\"body\":\"\",\"assets\":["
                    + asset("SysHelper-core.jar", 1_600_000) + "," + asset("plugins.json", 900) + "]}";
            app.clientUpdateUi.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri ->
                    uri.getPath().endsWith("/releases/latest") ? ok(release) : ok("[" + release + "]")),
                    Runnable::run);
            app.wirePluginSettingsPanelForManifestRefresh();
            app.showPluginSettings();
        });
        com.example.ui.PluginSettingsPanel[] panel = new com.example.ui.PluginSettingsPanel[1];
        SwingUtilities.invokeAndWait(() -> panel[0] = app.serverRefs.pluginSettingsPanel);
        assertEquals("檢查更新", panel[0].checkUpdateButton().getText());
        assertEquals("按檢查之前不下載", 0, downloads.size());

        SwingUtilities.invokeAndWait(() -> panel[0].checkUpdateButton().doClick());
        waitFor(() -> !panel[0].catalogStatusText().contains("正在"), "檢查完成");
        assertEquals("1 個外掛有新版", panel[0].catalogStatusText());
        assertEquals("檢查只比對，不下載", 0, downloads.size());
        boolean[] shown = new boolean[2];
        SwingUtilities.invokeAndWait(() -> {
            shown[0] = panel[0].versionTextFor("pdf-tagger").contains("有新版 v1.1.0");
            shown[1] = panel[0].updateButtonFor("pdf-tagger") != null && panel[0].updateButtonFor("pdf-tagger").isVisible();
        });
        assertTrue("該列標示有新版", shown[0]);
        assertTrue("該列有更新按鈕", shown[1]);

        SwingUtilities.invokeAndWait(() -> panel[0].updateButtonFor("pdf-tagger").doClick());
        waitFor(() -> panel[0].catalogStatusText().startsWith("已更新"), "更新完成");
        assertEquals("已更新 1 個外掛", panel[0].catalogStatusText());
        assertEquals(1, downloads.size());
        assertTrue(Files.isRegularFile(plugins.resolve("syshelper-plugin-pdf-tagger.jar.new")));
        boolean[] relaunch = new boolean[1];
        SwingUtilities.invokeAndWait(() -> relaunch[0] = panel[0].noteRelaunchButton().isVisible()
                && panel[0].pluginUpdateIds().isEmpty());
        assertTrue("需要重啟時出現立即重啟、新版標示消失", relaunch[0]);
    }
}
