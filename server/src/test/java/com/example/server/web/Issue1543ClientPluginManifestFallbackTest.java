package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.store.ClientReleaseService;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1543 雲端外掛清單：先抓固定的 plugins Release，抓不到退回最新主程式 Release，並有時效快取。 */
public class Issue1543ClientPluginManifestFallbackTest {

    private static final String FIXED = "https://github.com/p4774756/PunchClock/releases/download/plugins/plugins.json";
    private static final String GH = "https://github.com/p4774756/PunchClock/releases/download/v4.5.0/";

    private Javalin app;
    private final HttpClient http = HttpClient.newHttpClient();
    private final List<String> fetched = Collections.synchronizedList(new ArrayList<>());
    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final AtomicBoolean fixedUp = new AtomicBoolean(true);
    private final AtomicBoolean latestUp = new AtomicBoolean(true);

    private static String manifest(String tag) {
        return "{\"schema\":1,\"core\":{\"version\":\"4.5.0\"},\"plugins\":[{\"id\":\"timer\",\"name\":\"t\","
                + "\"version\":\"1.0.0\",\"file\":\"syshelper-plugin-timer.jar\",\"url\":\"" + GH
                + "syshelper-plugin-timer.jar\",\"sha256\":\"" + "a".repeat(64) + "\",\"size\":3,\"tag\":\"" + tag
                + "\"}]}";
    }

    private String start(ClientRelease release) {
        ClientPluginRoutes routes = new ClientPluginRoutes(ClientReleaseService.fixed(release), (url, max) -> {
            fetched.add(url);
            if (url.equals(FIXED)) {
                if (!fixedUp.get()) {
                    throw new IOException("http 404");
                }
                return manifest("fixed").getBytes(StandardCharsets.UTF_8);
            }
            if (url.equals(GH + "plugins.json")) {
                if (!latestUp.get()) {
                    throw new IOException("http 503");
                }
                return manifest("latest").getBytes(StandardCharsets.UTF_8);
            }
            throw new IOException("unexpected " + url);
        }, FIXED, now::get);
        app = Javalin.create();
        routes.register(app);
        app.start(0);
        return "http://127.0.0.1:" + app.port();
    }

    private static ClientRelease releaseWithManifest() {
        return new ClientRelease("4.5.0", "", "a".repeat(64), 10L, GH + "SysHelper.jar", List.of())
                .withPluginsManifest(GH + "plugins.json");
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    private HttpResponse<String> get(String base) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + ClientPluginRoutes.MANIFEST_PATH)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    public void prefersFixedReleaseAndRefreshesAfterTtl() throws Exception {
        String base = start(releaseWithManifest());
        assertTrue(get(base).body().contains("\"fixed\""));
        assertTrue(get(base).body().contains("\"fixed\""));
        assertEquals("時效內只抓一次", List.of(FIXED), fetched);
        now.addAndGet(ClientPluginRoutes.MANIFEST_TTL_MS + 1);
        assertTrue(get(base).body().contains("\"fixed\""));
        assertEquals(List.of(FIXED, FIXED), fetched);
    }

    @Test
    public void fallsBackToLatestReleaseWhenFixedMissing() throws Exception {
        fixedUp.set(false);
        String base = start(releaseWithManifest());
        HttpResponse<String> r = get(base);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("\"latest\""));
        assertEquals(List.of(FIXED, GH + "plugins.json"), fetched);
    }

    @Test
    public void keepsLastGoodManifestWhenBothFail() throws Exception {
        String base = start(releaseWithManifest());
        assertTrue(get(base).body().contains("\"fixed\""));
        fixedUp.set(false);
        latestUp.set(false);
        now.addAndGet(ClientPluginRoutes.MANIFEST_TTL_MS + 1);
        HttpResponse<String> r = get(base);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("\"fixed\""));
    }

    @Test
    public void bothMissingWithoutCacheIs404() throws Exception {
        fixedUp.set(false);
        String base = start(new ClientRelease("4.5.0", "", "a".repeat(64), 10L, GH + "SysHelper.jar", List.of()));
        assertEquals(404, get(base).statusCode());
    }

    @Test
    public void pluginJarLookupUsesFallbackManifest() throws Exception {
        fixedUp.set(false);
        String base = start(releaseWithManifest());
        // 清單內沒有的檔名仍然 404，不會變成任意代理
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(base
                + ClientPluginRoutes.PLUGIN_PATH_PREFIX + "syshelper-plugin-other.jar")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(404, r.statusCode());
    }
}
