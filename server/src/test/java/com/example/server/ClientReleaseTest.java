package com.example.server;

import com.google.gson.JsonParser;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ClientReleaseTest {

    private static final String DIGEST =
            "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";

    @Test
    public void parsesGithubReleaseAsset() {
        String json = "{"
                + "\"tag_name\":\"v4.0.2\","
                + "\"published_at\":\"2026-11-01T12:00:00Z\","
                + "\"body\":\"第一行\\n\\n第二行\","
                + "\"assets\":[{\"name\":\"SKLbaby.jar\",\"size\":12345,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.0.2/SKLbaby.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}]"
                + "}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject());
        assertTrue(release.isAvailable());
        assertEquals("4.0.2", release.version());
        assertEquals(DIGEST, release.sha256());
        assertEquals(12345L, release.size());
        assertEquals(2, release.changeLines().size());
        assertEquals("第一行", release.changeLines().get(0));
    }

    @Test
    public void prefersSysHelperWhenMultipleJarAssetsPresent() {
        String json = "{"
                + "\"tag_name\":\"v4.4.13\","
                + "\"published_at\":\"2026-12-02T12:00:00Z\","
                + "\"body\":\"\","
                + "\"assets\":["
                + "{\"name\":\"SKLbaby.jar\",\"size\":100,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.4.13/SKLbaby.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"},"
                + "{\"name\":\"SysHelper.jar\",\"size\":30000,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.4.13/SysHelper.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}"
                + "]"
                + "}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject());
        assertTrue(release.isAvailable());
        assertEquals("4.4.13", release.version());
        assertEquals(30000L, release.size());
        assertTrue(release.downloadUrl().endsWith("/SysHelper.jar"));
    }

    @Test
    public void picksUpCoreJarAssetWithoutChangingTheFullJarUsedByUpdates() {
        String base = "https://github.com/p4774756/PunchClock/releases/download/v4.4.24/";
        String json = "{\"tag_name\":\"v4.4.24\",\"published_at\":\"2026-12-06T00:00:00Z\",\"body\":\"\","
                + "\"assets\":["
                + "{\"name\":\"SysHelper-core.jar\",\"size\":1589579,\"browser_download_url\":\"" + base + "SysHelper-core.jar\"},"
                + "{\"name\":\"SysHelper.jar\",\"size\":6476210,\"browser_download_url\":\"" + base + "SysHelper.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}]}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject());
        assertTrue(release.isAvailable());
        assertEquals(6476210L, release.size());
        assertTrue(release.downloadUrl().endsWith("/SysHelper.jar"));
        assertTrue(release.hasCore());
        assertEquals(1589579L, release.coreSize());
        assertEquals(base + "SysHelper-core.jar", release.coreDownloadUrl());
        assertEquals(1589579L, release.withHistory(java.util.List.of()).coreSize());
        // 主程式沒有 sha256 時不能當更新檔，心跳退回完整包。
        assertFalse(release.hasCoreUpdate());
        assertTrue(release.updateDownloadUrl().endsWith("/SysHelper.jar"));
    }

    @Test
    public void heartbeatUpdateUsesCoreJarAndKeepsPluginsManifest() {
        String base = "https://github.com/p4774756/PunchClock/releases/download/v4.4.27/";
        String coreDigest = "1111111111111111111111111111111111111111111111111111111111111111";
        String json = "{\"tag_name\":\"v4.4.27\",\"published_at\":\"2026-12-07T00:00:00Z\",\"body\":\"\","
                + "\"assets\":["
                + "{\"name\":\"SysHelper.jar\",\"size\":6703178,\"browser_download_url\":\"" + base + "SysHelper.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"},"
                + "{\"name\":\"SysHelper-core.jar\",\"size\":1593992,\"browser_download_url\":\"" + base + "SysHelper-core.jar\","
                + "\"digest\":\"sha256:" + coreDigest + "\"},"
                + "{\"name\":\"plugins.json\",\"size\":3692,\"browser_download_url\":\"" + base + "plugins.json\"}]}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject())
                .withHistory(java.util.List.of());
        assertTrue(release.hasCoreUpdate());
        assertEquals(base + "SysHelper-core.jar", release.updateDownloadUrl());
        assertEquals(1593992L, release.updateSize());
        assertEquals(coreDigest, release.updateSha256());
        assertEquals(base + "plugins.json", release.pluginsManifestUrl());
        assertFalse(release.hasWindowsInstaller());
        // 下載頁的完整包資訊不變
        assertEquals(6703178L, release.size());
        assertEquals(DIGEST, release.sha256());
    }

    @Test
    public void releaseWithoutCoreAssetHasNoCore() {
        String json = "{\"tag_name\":\"v4.4.13\",\"published_at\":\"2026-12-02T12:00:00Z\",\"body\":\"\","
                + "\"assets\":[{\"name\":\"SysHelper.jar\",\"size\":30000,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.4.13/SysHelper.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}]}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject());
        assertTrue(release.isAvailable());
        assertFalse(release.hasCore());
    }

    @Test
    public void fallsBackToSklbabyWhenSysHelperMissing() {
        String json = "{"
                + "\"tag_name\":\"v4.4.12\","
                + "\"published_at\":\"2026-12-02T12:00:00Z\","
                + "\"body\":\"\","
                + "\"assets\":[{\"name\":\"SKLbaby.jar\",\"size\":12345,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.4.12/SKLbaby.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}]"
                + "}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject());
        assertTrue(release.isAvailable());
        assertEquals("4.4.12", release.version());
        assertTrue(release.downloadUrl().endsWith("/SKLbaby.jar"));
    }

    @Test
    public void fallsBackToLegacyXiaoBaobeiJarAsset() {
        String json = "{"
                + "\"tag_name\":\"v4.0.2\","
                + "\"published_at\":\"2026-11-01T12:00:00Z\","
                + "\"body\":\"\","
                + "\"assets\":[{\"name\":\"XiaoBaobei.jar\",\"size\":99,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.0.2/XiaoBaobei.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}]"
                + "}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject());
        assertTrue(release.isAvailable());
        assertEquals("4.0.2", release.version());
    }

    @Test
    public void prefersSklbabyWhenBothJarAssetsPresent() {
        String json = "{"
                + "\"tag_name\":\"v4.0.3\","
                + "\"published_at\":\"2026-11-01T12:00:00Z\","
                + "\"body\":\"\","
                + "\"assets\":["
                + "{\"name\":\"XiaoBaobei.jar\",\"size\":1,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.0.3/XiaoBaobei.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"},"
                + "{\"name\":\"SKLbaby.jar\",\"size\":20000,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.0.3/SKLbaby.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}"
                + "]"
                + "}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject());
        assertTrue(release.isAvailable());
        assertEquals("4.0.3", release.version());
        assertEquals(20000L, release.size());
        assertTrue(release.downloadUrl().endsWith("/SKLbaby.jar"));
    }

    @Test
    public void missingJarAssetIsNotAvailable() {
        String json = "{\"tag_name\":\"v4.0.2\",\"assets\":[{\"name\":\"other.zip\",\"size\":1}]}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject());
        assertFalse(release.isAvailable());
    }

    @Test
    public void firstLinesSkipsBlanks() {
        assertEquals(1, ClientRelease.firstLines("  hello \n\n", 3).size());
        assertEquals("hello", ClientRelease.firstLines("  hello \n\n", 3).get(0));
    }

    @Test
    public void versionFromTagStripsV() {
        assertEquals("4.0.3", ClientRelease.versionFromTag("v4.0.3"));
        assertEquals("4.0.3", ClientRelease.versionFromTag("V4.0.3"));
    }

    @Test
    public void fromGithubListKeepsPublishedHistoryAndPicksLatestJar() {
        String json = "["
                + "{\"tag_name\":\"v4.4.16\",\"draft\":false,\"prerelease\":false,"
                + "\"published_at\":\"2026-12-03T00:00:00Z\","
                + "\"body\":\"SysHelper.jar（需先安裝 Java 11 或以上）。\\n\\n相對 v4.4.15 的變更：\\n- SSE（#1267）\","
                + "\"assets\":[{\"name\":\"SysHelper.jar\",\"size\":12345,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.4.16/SysHelper.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}]},"
                + "{\"tag_name\":\"v4.4.15\",\"draft\":false,\"prerelease\":true,"
                + "\"body\":\"不該列入\","
                + "\"assets\":[{\"name\":\"SysHelper.jar\",\"size\":12345,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.4.15/SysHelper.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}]},"
                + "{\"tag_name\":\"v4.4.15\",\"draft\":false,\"prerelease\":false,"
                + "\"body\":\"- 身分證產生器（#1266）\","
                + "\"assets\":[{\"name\":\"SysHelper.jar\",\"size\":12345,"
                + "\"browser_download_url\":\"https://github.com/p4774756/PunchClock/releases/download/v4.4.15/SysHelper.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}]}"
                + "]";
        ClientRelease release = ClientRelease.fromGithubList(JsonParser.parseString(json));
        assertTrue(release.isAvailable());
        assertEquals("4.4.16", release.version());
        assertEquals(2, release.history().size());
        assertEquals("4.4.16", release.history().get(0).version);
        assertEquals("4.4.15", release.history().get(1).version);
        String notes = release.releaseNotesFor("4.4.14");
        assertTrue(notes.contains("v4.4.16"));
        assertTrue(notes.contains("・SSE（#1267）"));
        assertTrue(notes.contains("v4.4.15"));
        assertTrue(notes.contains("・身分證產生器（#1266）"));
        assertFalse(notes.contains("不該列入"));
        assertFalse(notes.contains("SysHelper.jar"));
    }

    @Test
    public void fromGithubListRejectsNonArray() {
        assertFalse(ClientRelease.fromGithubList(JsonParser.parseString("{\"tag_name\":\"v1.0.0\"}")).isAvailable());
    }

    @Test
    public void picksUpWindowsInstallerAsset() {
        String base = "https://github.com/p4774756/PunchClock/releases/download/v4.4.27/";
        String json = "{\"tag_name\":\"v4.4.27\",\"published_at\":\"2026-12-07T00:00:00Z\",\"body\":\"\","
                + "\"assets\":["
                + "{\"name\":\"SysHelper.jar\",\"size\":6703178,\"browser_download_url\":\"" + base + "SysHelper.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"},"
                + "{\"name\":\"SysHelper-win.exe\",\"size\":43590656,\"browser_download_url\":\"" + base + "SysHelper-win.exe\"}]}";
        ClientRelease release = ClientRelease.fromGithub(JsonParser.parseString(json).getAsJsonObject())
                .withHistory(java.util.List.of());
        assertTrue(release.hasWindowsInstaller());
        assertEquals(base + "SysHelper-win.exe", release.windowsDownloadUrl());
        assertEquals(43590656L, release.windowsSize());
        assertEquals(6703178L, release.size());
    }
}
