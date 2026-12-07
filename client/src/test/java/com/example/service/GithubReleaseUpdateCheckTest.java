package com.example.service;

import com.example.ClientUpdatePolicy;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import javax.net.ssl.SSLSession;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1296：沒連雲端時直接查 GitHub Releases。 */
public class GithubReleaseUpdateCheckTest {

    private static final String SHA = "ab".repeat(32);

    private static String release(String tag, boolean draft, boolean pre, String body, String assetsJson) {
        return "{\"tag_name\":\"" + tag + "\",\"name\":\"" + tag + "\",\"draft\":" + draft
                + ",\"prerelease\":" + pre + ",\"published_at\":\"2026-12-03T00:00:00Z\",\"body\":\""
                + body + "\",\"assets\":[" + assetsJson + "]}";
    }

    private static String asset(String tag, String name, long size, String digest) {
        return "{\"name\":\"" + name + "\",\"size\":" + size + ",\"digest\":\"" + digest
                + "\",\"browser_download_url\":\"https://github.com/" + ClientUpdatePolicy.GITHUB_REPO
                + "/releases/download/" + tag + "/" + name + "\"}";
    }

    private static JsonObject obj(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    @Test
    public void versionParsesWithOrWithoutPrefix() {
        assertEquals("4.4.16", GithubReleaseUpdateCheck.versionFromTag("v4.4.16"));
        assertEquals("4.4.16", GithubReleaseUpdateCheck.versionFromTag("4.4.16"));
        assertEquals("4.4.16", GithubReleaseUpdateCheck.versionFromTag("SysHelper V4.4.16"));
    }

    @Test
    public void parsesReleaseIntoVerifiedUpdateNotice() {
        String json = release("v4.4.16", false, false, "- 新功能（#1)",
                asset("v4.4.16", "SysHelper.jar", 30000, "sha256:" + SHA));
        UpdateNotice n = GithubReleaseUpdateCheck.parseRelease(obj(json), "4.4.15", List.of());
        assertNotNull(n);
        assertEquals("4.4.16", n.version);
        assertEquals(SHA, n.sha256);
        assertEquals(30000L, n.size);
        assertTrue(n.path.endsWith("/v4.4.16/SysHelper.jar"));
        assertTrue(ClientUpdatePolicy.isAllowedClientUpdateUrl(n.path));
        assertTrue(ClientUpdatePolicy.shouldOffer("4.4.15", n.version));
        assertTrue(!ClientUpdatePolicy.shouldOffer("4.4.16", n.version));
    }

    @Test
    public void picksRunnableJarAndSkipsSourcesAndJavadoc() {
        String json = release("v1.2.3", false, false, "",
                asset("v1.2.3", "SysHelper-sources.jar", 10, "sha256:" + SHA) + ","
                        + asset("v1.2.3", "SysHelper-javadoc.jar", 10, "sha256:" + SHA) + ","
                        + asset("v1.2.3", "SKLbaby.jar", 20, "sha256:" + SHA) + ","
                        + asset("v1.2.3", "SysHelper.jar", 30, "sha256:" + SHA));
        assertEquals("SysHelper.jar", GithubReleaseUpdateCheck.pickJarAsset(obj(json)).get("name").getAsString());

        String onlyOther = release("v1.2.3", false, false, "",
                asset("v1.2.3", "Tool-sources.jar", 10, "sha256:" + SHA) + ","
                        + asset("v1.2.3", "Tool.jar", 20, "sha256:" + SHA));
        assertNull(GithubReleaseUpdateCheck.pickJarAsset(obj(onlyOther)));

        // #1457 只有舊檔名 SKLbaby.jar 時不再當成更新目標
        String legacyOnly = release("v1.2.3", false, false, "", asset("v1.2.3", "SKLbaby.jar", 20, "sha256:" + SHA));
        assertNull(GithubReleaseUpdateCheck.pickJarAsset(obj(legacyOnly)));

        String none = release("v1.2.3", false, false, "", asset("v1.2.3", "x-sources.jar", 10, "sha256:" + SHA));
        assertNull(GithubReleaseUpdateCheck.pickJarAsset(obj(none)));
    }

    @Test
    public void rejectsDraftPrereleaseMissingDigestOrForeignUrl() {
        String a = asset("v2.0.0", "SysHelper.jar", 30, "sha256:" + SHA);
        assertNull(GithubReleaseUpdateCheck.parseRelease(obj(release("v2.0.0", true, false, "", a)), "1.0.0", List.of()));
        assertNull(GithubReleaseUpdateCheck.parseRelease(obj(release("v2.0.0", false, true, "", a)), "1.0.0", List.of()));
        assertNull(GithubReleaseUpdateCheck.parseRelease(
                obj(release("v2.0.0", false, false, "", asset("v2.0.0", "SysHelper.jar", 30, ""))), "1.0.0", List.of()));
        String foreign = "{\"name\":\"SysHelper.jar\",\"size\":30,\"digest\":\"sha256:" + SHA
                + "\",\"browser_download_url\":\"https://evil.example/SysHelper.jar\"}";
        assertNull(GithubReleaseUpdateCheck.parseRelease(obj(release("v2.0.0", false, false, "", foreign)), "1.0.0", List.of()));
    }

    @Test
    public void listSkipsDraftsAndUsesNewestPublishedJar() {
        String list = "[" + release("v9.9.9", true, false, "", asset("v9.9.9", "SysHelper.jar", 30, "sha256:" + SHA)) + ","
                + release("v4.4.16", false, false, "- B", asset("v4.4.16", "SysHelper.jar", 30, "sha256:" + SHA)) + ","
                + release("v4.4.15", false, false, "- A", asset("v4.4.15", "SysHelper.jar", 30, "sha256:" + SHA)) + "]";
        UpdateNotice n = GithubReleaseUpdateCheck.parseReleaseList(JsonParser.parseString(list), "4.4.14");
        assertNotNull(n);
        assertEquals("4.4.16", n.version);
    }

    @Test
    public void checkFallsBackToLatestEndpoint() throws Exception {
        List<String> calls = new ArrayList<>();
        String latest = release("v4.4.16", false, false, "", asset("v4.4.16", "SysHelper.jar", 30, "sha256:" + SHA));
        GithubReleaseUpdateCheck check = new GithubReleaseUpdateCheck(uri -> {
            calls.add(uri.getPath());
            return uri.getPath().endsWith("/releases/latest") ? response(200, latest) : response(500, "");
        }, "https://api.test");
        GithubReleaseUpdateCheck.Result r = check.check("4.4.15");
        assertEquals("4.4.16", r.notice.version);
        assertEquals(2, calls.size());
        assertTrue(calls.get(1).endsWith("/repos/" + ClientUpdatePolicy.GITHUB_REPO + "/releases/latest"));
    }

    @Test
    public void offlineAndRateLimitGiveFriendlyMessages() {
        GithubReleaseUpdateCheck offline = new GithubReleaseUpdateCheck(uri -> {
            throw new IOException("no route");
        }, "https://api.test");
        try {
            offline.check("4.4.15");
            fail();
        } catch (GithubReleaseUpdateCheck.CheckException ex) {
            assertTrue(ex.getMessage().contains("無法連線至 GitHub"));
        }
        GithubReleaseUpdateCheck limited = new GithubReleaseUpdateCheck(uri -> response(403, "{}"), "https://api.test");
        try {
            limited.check("4.4.15");
            fail();
        } catch (GithubReleaseUpdateCheck.CheckException ex) {
            assertTrue(ex.getMessage().contains("次數上限"));
        }
    }

    @Test
    public void noHeartbeatPathAllowsOnlyGithubReleaseDownloads() {
        assertTrue(com.example.AppClientUpdateUiAccess.shouldCheckGithub(false, false));
        assertTrue(com.example.AppClientUpdateUiAccess.shouldCheckGithub(true, false));
        assertTrue(!com.example.AppClientUpdateUiAccess.shouldCheckGithub(true, true));
    }

    private static HttpResponse<String> response(int status, String body) {
        return new HttpResponse<>() {
            public int statusCode() { return status; }
            public HttpRequest request() { return null; }
            public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
            public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (a, b) -> true); }
            public String body() { return body; }
            public Optional<SSLSession> sslSession() { return Optional.empty(); }
            public URI uri() { return URI.create("https://api.test"); }
            public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
        };
    }
}
