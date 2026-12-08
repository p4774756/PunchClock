package com.example;

import com.example.service.GithubReleaseUpdateCheck;
import com.example.service.PluginUpdateSync;
import com.example.service.TestPluginSync;
import com.example.plugin.PluginFolder;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.net.ssl.SSLSession;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1543 外掛清單來源：直連先讀固定的 plugins Release，抓不到才退回最新主程式 Release；開雲端只問雲端。 */
public class Issue1543PluginManifestSourceTest {

    private static final String FIXED = ClientUpdatePolicy.PLUGINS_RELEASE_MANIFEST_URL;
    private static final String LATEST = "https://github.com/" + ClientUpdatePolicy.GITHUB_REPO
            + "/releases/download/v9.9.9/plugins.json";
    private static final String FIXED_JSON = "{\"schema\":1,\"core\":{\"version\":\"9.9.9\"},\"plugins\":[]}";
    private static final String LATEST_JSON = "{\"schema\":1,\"core\":{\"version\":\"9.9.8\"},\"plugins\":[]}";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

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

    private static String asset(String name) {
        return "{\"name\":\"" + name + "\",\"size\":100,\"digest\":\"sha256:" + "ab".repeat(32)
                + "\",\"browser_download_url\":\"https://github.com/" + ClientUpdatePolicy.GITHUB_REPO
                + "/releases/download/v9.9.9/" + name + "\"}";
    }

    private static final String RELEASE = "{\"tag_name\":\"v9.9.9\",\"name\":\"v9.9.9\",\"draft\":false,"
            + "\"prerelease\":false,\"published_at\":\"2026-12-08T00:00:00Z\",\"body\":\"\",\"assets\":["
            + asset("SysHelper.jar") + "," + asset("SysHelper-core.jar") + "," + asset("plugins.json") + "]}";

    private PluginFolder folder() throws IOException {
        return new PluginFolder(tmp.newFolder("plugins").toPath(), s -> { });
    }

    @Test
    public void fixedReleaseUrlIsAllowedAndOnGithub() {
        assertEquals("https://github.com/p4774756/PunchClock/releases/download/plugins/plugins.json", FIXED);
        assertTrue(ClientUpdatePolicy.isAllowedClientUpdateUrl(FIXED));
    }

    @Test
    public void directReadsFixedReleaseWithoutAskingGithubApi() throws Exception {
        List<String> fetched = Collections.synchronizedList(new ArrayList<>());
        PluginUpdateSync sync = TestPluginSync.create(folder(), uri -> {
            fetched.add(uri.toString());
            return FIXED_JSON;
        }, uri -> {
            throw new IOException("不該下載");
        }, s -> { });
        GithubReleaseUpdateCheck api = GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("固定清單抓得到就不該問 GitHub API：" + uri);
        });
        PluginUpdateSync.ManifestFetch got = AppClientUpdateUi.fetchPluginManifest(sync, api);
        assertEquals("9.9.9", got.manifest.coreVersion());
        assertEquals(List.of(FIXED), fetched);
    }

    @Test
    public void directFallsBackToLatestCoreReleaseWhenFixedMissing() throws Exception {
        List<String> fetched = Collections.synchronizedList(new ArrayList<>());
        PluginUpdateSync sync = TestPluginSync.create(folder(), uri -> {
            fetched.add(uri.toString());
            if (uri.toString().equals(FIXED)) {
                throw new IOException("http 404");
            }
            return LATEST_JSON;
        }, uri -> {
            throw new IOException("不該下載");
        }, s -> { });
        GithubReleaseUpdateCheck api = GithubReleaseUpdateCheck.withTransport(uri ->
                uri.getPath().endsWith("/releases/latest") ? ok(RELEASE) : ok("[" + RELEASE + "]"));
        PluginUpdateSync.ManifestFetch got = AppClientUpdateUi.fetchPluginManifest(sync, api);
        assertEquals("9.9.8", got.manifest.coreVersion());
        assertEquals(List.of(FIXED, LATEST), fetched);
    }

    @Test
    public void directFallsBackWhenFixedIsGarbage() throws Exception {
        List<String> fetched = Collections.synchronizedList(new ArrayList<>());
        PluginUpdateSync sync = TestPluginSync.create(folder(), uri -> {
            fetched.add(uri.toString());
            return uri.toString().equals(FIXED) ? "<html>not json" : LATEST_JSON;
        }, uri -> {
            throw new IOException("不該下載");
        }, s -> { });
        GithubReleaseUpdateCheck api = GithubReleaseUpdateCheck.withTransport(uri ->
                uri.getPath().endsWith("/releases/latest") ? ok(RELEASE) : ok("[" + RELEASE + "]"));
        assertEquals("9.9.8", AppClientUpdateUi.fetchPluginManifest(sync, api).manifest.coreVersion());
        assertEquals(List.of(FIXED, LATEST), fetched);
    }

    @Test
    public void directFailsWhenBothSourcesFail() throws Exception {
        PluginUpdateSync sync = TestPluginSync.create(folder(), uri -> {
            throw new IOException("offline");
        }, uri -> {
            throw new IOException("不該下載");
        }, s -> { });
        GithubReleaseUpdateCheck api = GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("offline");
        });
        try {
            AppClientUpdateUi.fetchPluginManifest(sync, api);
            fail("兩邊都抓不到應該失敗");
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void cloudOnlyAsksCloud() throws Exception {
        List<String> fetched = Collections.synchronizedList(new ArrayList<>());
        String base = "https://cloud.example.test";
        PluginUpdateSync sync = TestPluginSync.cloud(folder(), uri -> {
            fetched.add(uri.toString());
            return FIXED_JSON;
        }, uri -> {
            throw new IOException("不該下載");
        }, s -> { }, base);
        GithubReleaseUpdateCheck api = GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new IOException("開雲端不該連 GitHub：" + uri);
        });
        AppClientUpdateUi.fetchPluginManifest(sync, api);
        assertEquals(List.of(base + PluginUpdateSync.CLOUD_MANIFEST_PATH), fetched);
    }
}
