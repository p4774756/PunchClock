package com.example.server.web;

import org.junit.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SiteVersionTest {

    @Test
    public void shortCommitFromRenderEnv() {
        assertEquals("c7479ab", SiteVersion.shortCommit(Map.of("RENDER_GIT_COMMIT", "C7479AB91F633E34976937DB208FD34AECE1DD9B")));
        assertEquals("", SiteVersion.shortCommit(Map.of()));
        assertEquals("", SiteVersion.shortCommit(Map.of("RENDER_GIT_COMMIT", "abc")));
        assertEquals("", SiteVersion.shortCommit(Map.of("RENDER_GIT_COMMIT", "not-a-sha-value")));
        assertEquals("", SiteVersion.shortCommit(null));
    }

    @Test
    public void fullCommitAndVersionJson() {
        String sha = "c7479ab91f633e34976937db208fd34aece1dd9b";
        assertEquals(sha, SiteVersion.fullCommit(Map.of("RENDER_GIT_COMMIT", sha.toUpperCase())));
        assertEquals("", SiteVersion.fullCommit(Map.of("RENDER_GIT_COMMIT", "not-a-sha")));
        assertEquals("", SiteVersion.fullCommit(Map.of()));
        assertEquals("", SiteVersion.fullCommit(null));
        Map<String, String> json = SiteVersion.versionJson(Map.of("RENDER_GIT_COMMIT", sha), "2026-12-09T06:00:00Z");
        assertEquals(sha, json.get("commit"));
        assertEquals("2026-12-09T06:00:00Z", json.get("buildTime"));
        assertEquals(2, json.size());
        assertEquals("", SiteVersion.versionJson(Map.of(), null).get("commit"));
    }

    @Test
    public void labelUsesCommitAndFallsBackToVersion() {
        assertEquals("網站 c7479ab", SiteVersion.label("4.0.0", "c7479ab"));
        assertEquals("網站 v4.0.0", SiteVersion.label("4.0.0", ""));
        assertEquals("網站版本 4.0.0 · commit c7479ab", SiteVersion.title("4.0.0", "c7479ab"));
    }

    @Test
    public void relativeMatchesFrontendRules() {
        Instant now = Instant.parse("2026-12-05T04:00:00Z");
        assertEquals("剛剛", SiteVersion.relative(now.minusSeconds(30), now));
        assertEquals("5 分鐘前", SiteVersion.relative(now.minusSeconds(300), now));
        assertEquals("2 小時前", SiteVersion.relative(now.minusSeconds(7300), now));
        assertEquals("3 天前", SiteVersion.relative(now.minusSeconds(3 * 86400), now));
        assertEquals("剛剛", SiteVersion.relative(now.plusSeconds(90), now));
    }

    @Test
    public void headerHtmlHasRelativeTextAndFullTaipeiTitle() {
        String html = SiteVersion.headerHtml("4.0.0", "c7479ab", "2026-12-04T18:17:53Z");
        assertTrue(html, html.contains(">網站 c7479ab</span>"));
        assertTrue(html, html.contains("data-rel-time datetime=\"2026-12-04T18:17:53Z\""));
        assertTrue(html, html.contains("title=\"部署於 2026/12/05 02:17 台北\""));
        assertTrue(html, html.contains(">更新於 "));
        assertFalse("no bare deploy time that looks like the current time", html.contains(">2026-12-05 02:17<"));
    }

    @Test
    public void headerHtmlDevBuild() {
        String html = SiteVersion.headerHtml("4.0.0", "", "");
        assertTrue(html, html.contains("網站 v4.0.0"));
        assertTrue(html, html.contains("開發版"));
    }
}
