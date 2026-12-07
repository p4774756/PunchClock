package com.example.service;

import com.example.ClientUpdatePolicy;
import com.example.plugin.PluginsManifest;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1361 Release 附外掛清單時：新版更新器下載不含種子的主程式，舊格式照舊。 */
public class GithubReleasePluginsTest {

    private static final String SHA = "ab".repeat(32);

    private static String asset(String name, long size) {
        return "{\"name\":\"" + name + "\",\"size\":" + size + ",\"digest\":\"sha256:" + SHA
                + "\",\"browser_download_url\":\"https://github.com/" + ClientUpdatePolicy.GITHUB_REPO
                + "/releases/download/v4.5.0/" + name + "\"}";
    }

    private static JsonObject release(String... assets) {
        return JsonParser.parseString("{\"tag_name\":\"v4.5.0\",\"name\":\"v4.5.0\",\"draft\":false,"
                + "\"prerelease\":false,\"published_at\":\"2026-12-05T00:00:00Z\",\"body\":\"\",\"assets\":["
                + String.join(",", assets) + "]}").getAsJsonObject();
    }

    @Test
    public void prefersCoreJarWhenReleaseHasPluginsManifest() {
        JsonObject r = release(asset("SysHelper.jar", 13_000_000), asset("SysHelper-core.jar", 8_000_000),
                asset("syshelper-plugin-pdf-tagger.jar", 4_000_000), asset("plugins.json", 900));
        UpdateNotice n = GithubReleaseUpdateCheck.parseRelease(r, "4.4.18", List.of());
        assertNotNull(n);
        assertEquals(8_000_000, n.size);
        assertTrue(n.path.endsWith("/SysHelper-core.jar"));
        assertTrue(GithubReleaseUpdateCheck.pluginsManifestUrl(r).endsWith("/v4.5.0/plugins.json"));
    }

    @Test
    public void prefersCoreJarEvenWithoutPluginsManifest() {
        // #1488 一律給主程式，不看有沒有外掛清單，也不判斷 App 版本。
        JsonObject r = release(asset("SysHelper.jar", 13_000_000), asset("SysHelper-core.jar", 1_500_000));
        UpdateNotice n = GithubReleaseUpdateCheck.parseRelease(r, "4.0.0", List.of());
        assertNotNull(n);
        assertEquals(1_500_000, n.size);
        assertTrue(n.path.endsWith("/SysHelper-core.jar"));
    }

    @Test
    public void oldStyleReleaseKeepsFullJar() {
        JsonObject r = release(asset("SysHelper.jar", 13_000_000), asset("SysHelper.jar", 13_000_000));
        UpdateNotice n = GithubReleaseUpdateCheck.parseRelease(r, "4.4.17", List.of());
        assertTrue(n.path.endsWith("/SysHelper.jar"));
        assertNull(GithubReleaseUpdateCheck.pluginsManifestUrl(r));
    }

    @Test
    public void pluginJarsAreNeverPickedAsTheApp() {
        JsonObject r = release(asset("syshelper-plugin-pdf-tagger.jar", 4_000_000), asset("SysHelper-core.jar", 1));
        assertNull(GithubReleaseUpdateCheck.pickJarAsset(r));
        assertEquals("SysHelper.jar", GithubReleaseUpdateCheck.pickJarAsset(
                release(asset("syshelper-plugin-x.jar", 1), asset("SysHelper.jar", 2))).get("name").getAsString());
    }

    @Test
    public void coreUnchangedOnlyWhenDigestsMatch() {
        String digest = "c".repeat(64);
        PluginsManifest m = PluginsManifest.parse("{\"core\":{\"version\":\"4.5.1\",\"sourceDigest\":\""
                + digest + "\"},\"plugins\":[]}");
        assertTrue(PluginUpdateSync.coreUnchanged(m, "4.5.1", digest));
        assertFalse(PluginUpdateSync.coreUnchanged(m, "4.5.1", "d".repeat(64)));
        assertFalse(PluginUpdateSync.coreUnchanged(m, "4.5.2", digest));
        assertFalse(PluginUpdateSync.coreUnchanged(m, "4.5.1", ""));
        assertFalse(PluginUpdateSync.coreUnchanged(null, "4.5.1", digest));
    }
}
