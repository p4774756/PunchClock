package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.store.ClientReleaseService;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1488 雲端代抓外掛清單與外掛 jar：只轉清單內的檔案，並驗 sha256。 */
public class ClientPluginRoutesTest {

    private static final String GH = "https://github.com/p4774756/PunchClock/releases/download/v4.5.0/";
    /** 夠大且高度可壓縮，才會觸發 Javalin 的 gzip（#1558）。 */
    private static final byte[] JAR = ("fake-plugin-jar-".repeat(8192)).getBytes(StandardCharsets.UTF_8);

    private Javalin app;
    private String base;
    private final List<String> fetched = Collections.synchronizedList(new ArrayList<>());
    private final HttpClient http = HttpClient.newHttpClient();
    private byte[] served = JAR;

    private static String manifest(String sha) {
        return "{\"schema\":1,\"core\":{\"version\":\"4.5.0\"},\"plugins\":[{\"id\":\"timer\",\"name\":\"計時器\","
                + "\"version\":\"1.0.0\",\"file\":\"syshelper-plugin-timer.jar\",\"url\":\"" + GH
                + "syshelper-plugin-timer.jar\",\"sha256\":\"" + sha + "\",\"size\":" + JAR.length + "}]}";
    }

    @Before
    public void setUp() {
        String sha = ClientPluginRoutes.sha256(JAR);
        ClientRelease release = new ClientRelease("4.5.0", "2026-12-07T00:00:00Z", "a".repeat(64), 10L,
                GH + "SysHelper.jar", List.of()).withPluginsManifest(GH + "plugins.json");
        ClientPluginRoutes routes = new ClientPluginRoutes(ClientReleaseService.fixed(release), (url, max) -> {
            fetched.add(url);
            if (url.endsWith("plugins.json")) {
                return manifest(sha).getBytes(StandardCharsets.UTF_8);
            }
            return served;
        });
        app = Javalin.create();
        routes.register(app);
        app.start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    private HttpResponse<byte[]> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    public void servesManifestAndVerifiedPluginJarAndCachesIt() throws Exception {
        HttpResponse<byte[]> m = get(ClientPluginRoutes.MANIFEST_PATH);
        assertEquals(200, m.statusCode());
        assertTrue(new String(m.body(), StandardCharsets.UTF_8).contains("syshelper-plugin-timer.jar"));

        HttpResponse<byte[]> jar = get(ClientPluginRoutes.PLUGIN_PATH_PREFIX + "syshelper-plugin-timer.jar");
        assertEquals(200, jar.statusCode());
        assertArrayEquals(JAR, jar.body());
        HttpResponse<byte[]> again = get(ClientPluginRoutes.PLUGIN_PATH_PREFIX + "syshelper-plugin-timer.jar");
        assertEquals(200, again.statusCode());
        // 清單抓一次（#1543 固定的 plugins Release）、jar 抓一次（第二次走快取）
        assertEquals(List.of(com.example.ClientUpdatePolicy.PLUGINS_RELEASE_MANIFEST_URL,
                GH + "syshelper-plugin-timer.jar"), fetched);
    }

    @Test
    public void jarDownloadWithAcceptEncodingGzipIsNotCompressedOrTruncated() throws Exception {
        HttpResponse<byte[]> jar = http.send(HttpRequest.newBuilder(
                        URI.create(base + ClientPluginRoutes.PLUGIN_PATH_PREFIX + "syshelper-plugin-timer.jar"))
                .header("Accept-Encoding", "gzip").GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, jar.statusCode());
        assertTrue(jar.headers().firstValue("Content-Encoding").isEmpty());
        assertEquals(String.valueOf(JAR.length), jar.headers().firstValue("Content-Length").orElse(""));
        assertArrayEquals(JAR, jar.body());
    }

    @Test
    public void refusesFilesNotInManifest() throws Exception {
        assertEquals(404, get(ClientPluginRoutes.PLUGIN_PATH_PREFIX + "syshelper-plugin-other.jar").statusCode());
        assertEquals(404, get(ClientPluginRoutes.PLUGIN_PATH_PREFIX + "SysHelper.jar").statusCode());
        assertEquals(404, get(ClientPluginRoutes.PLUGIN_PATH_PREFIX + "..%2Fsecret.jar").statusCode());
    }

    @Test
    public void refusesJarWithWrongChecksum() throws Exception {
        served = "tampered".getBytes(StandardCharsets.UTF_8);
        assertEquals(502, get(ClientPluginRoutes.PLUGIN_PATH_PREFIX + "syshelper-plugin-timer.jar").statusCode());
    }

    @Test
    public void releaseWithoutManifestIs404() throws Exception {
        app.stop();
        ClientRelease noManifest = new ClientRelease("4.5.0", "", "a".repeat(64), 10L, GH + "SysHelper.jar", List.of());
        app = Javalin.create();
        new ClientPluginRoutes(ClientReleaseService.fixed(noManifest), (url, max) -> {
            if (url.equals(com.example.ClientUpdatePolicy.PLUGINS_RELEASE_MANIFEST_URL)) {
                throw new java.io.IOException("http 404");
            }
            throw new AssertionError("不應連線：" + url);
        }).register(app);
        app.start(0);
        base = "http://127.0.0.1:" + app.port();
        assertEquals(404, get(ClientPluginRoutes.MANIFEST_PATH).statusCode());
    }
}
