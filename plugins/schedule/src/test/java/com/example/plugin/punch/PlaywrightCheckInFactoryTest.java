package com.example.plugin.punch;

import com.example.service.*;

import com.microsoft.playwright.Playwright;
import org.junit.After;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PlaywrightCheckInFactoryTest {

    @After
    public void resetTrustAllSslAndServerUrl() {
        PlaywrightNodeSupport.setTrustAllSsl(false);
        PlaywrightNodeSupport.setServerUrl("");
    }

    @Test
    public void systemBrowsersSkipBundledDownload() {
        assertTrue(PlaywrightCheckInFactory.skipsBundledBrowserDownload("msedge"));
        assertTrue(PlaywrightCheckInFactory.skipsBundledBrowserDownload("edge"));
        assertTrue(PlaywrightCheckInFactory.skipsBundledBrowserDownload("chrome"));
        assertTrue(PlaywrightCheckInFactory.skipsBundledBrowserDownload(null));
        assertTrue(PlaywrightCheckInFactory.skipsBundledBrowserDownload("  MSEdge  "));
        assertTrue(PlaywrightCheckInFactory.skipsBundledBrowserDownload("unknown"));
    }

    @Test
    public void bundledBrowsersAllowDownload() {
        assertFalse(PlaywrightCheckInFactory.skipsBundledBrowserDownload("chromium"));
        assertFalse(PlaywrightCheckInFactory.skipsBundledBrowserDownload("firefox"));
        assertFalse(PlaywrightCheckInFactory.skipsBundledBrowserDownload("webkit"));
    }

    @Test
    public void createOptionsSetsSkipEnvForSystemBrowsers() {
        Playwright.CreateOptions edge = PlaywrightCheckInFactory.playwrightCreateOptions("msedge");
        assertNotNull(edge);
        assertEquals(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1"), edge.env);

        Playwright.CreateOptions chrome = PlaywrightCheckInFactory.playwrightCreateOptions("chrome");
        assertNotNull(chrome);
        assertEquals("1", chrome.env.get("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD"));

        assertNotNull(PlaywrightCheckInFactory.playwrightCreateOptions(null));
    }

    @Test
    public void createOptionsSetsDownloadHostForBundledBrowsers() {
        Playwright.CreateOptions chromium = PlaywrightCheckInFactory.playwrightCreateOptions("chromium");
        assertNotNull(chromium);
        assertEquals(
                PlaywrightNodeSupport.PLAYWRIGHT_DOWNLOAD_HOST,
                chromium.env.get("PLAYWRIGHT_DOWNLOAD_HOST"));
        assertFalse(chromium.env.containsKey("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD"));

        Playwright.CreateOptions firefox = PlaywrightCheckInFactory.playwrightCreateOptions("firefox");
        assertEquals(
                PlaywrightNodeSupport.PLAYWRIGHT_DOWNLOAD_HOST,
                firefox.env.get("PLAYWRIGHT_DOWNLOAD_HOST"));
        assertFalse(firefox.env.containsKey("NODE_TLS_REJECT_UNAUTHORIZED"));
    }

    @Test
    public void createOptionsAddsNodeTlsRelaxOnlyWhenTrustAllSsl() {
        PlaywrightNodeSupport.setTrustAllSsl(false);
        Playwright.CreateOptions chromium = PlaywrightCheckInFactory.playwrightCreateOptions("chromium");
        assertEquals(
                PlaywrightNodeSupport.PLAYWRIGHT_DOWNLOAD_HOST,
                chromium.env.get("PLAYWRIGHT_DOWNLOAD_HOST"));
        assertFalse(chromium.env.containsKey("NODE_TLS_REJECT_UNAUTHORIZED"));

        PlaywrightNodeSupport.setTrustAllSsl(true);
        try {
            Playwright.CreateOptions trusted = PlaywrightCheckInFactory.playwrightCreateOptions("chromium");
            assertEquals(
                    PlaywrightNodeSupport.PLAYWRIGHT_DOWNLOAD_HOST,
                    trusted.env.get("PLAYWRIGHT_DOWNLOAD_HOST"));
            assertEquals("0", trusted.env.get("NODE_TLS_REJECT_UNAUTHORIZED"));
            assertFalse(trusted.env.containsKey("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD"));

            Playwright.CreateOptions edge = PlaywrightCheckInFactory.playwrightCreateOptions("msedge");
            assertEquals("1", edge.env.get("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD"));
            assertEquals("0", edge.env.get("NODE_TLS_REJECT_UNAUTHORIZED"));
        } finally {
            PlaywrightNodeSupport.setTrustAllSsl(false);
        }
    }

    @Test
    public void createOptionsUsesRelayDownloadHostWhenServerIsLanRelay() {
        PlaywrightNodeSupport.setServerUrl("http://10.20.242.120:8888");
        Playwright.CreateOptions chromium = PlaywrightCheckInFactory.playwrightCreateOptions("chromium");
        assertEquals(
                "http://10.20.242.120:8888/relay/playwright-driver",
                chromium.env.get("PLAYWRIGHT_DOWNLOAD_HOST"));
        assertFalse(chromium.env.containsKey("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD"));

        Playwright.CreateOptions edge = PlaywrightCheckInFactory.playwrightCreateOptions("msedge");
        assertEquals("1", edge.env.get("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD"));
        assertFalse(edge.env.containsKey("PLAYWRIGHT_DOWNLOAD_HOST"));
    }

    @Test
    public void createOptionsIgnoresRenderCloudUrlAsRelay() {
        PlaywrightNodeSupport.setServerUrl("https://punchclock.onrender.com");
        Playwright.CreateOptions chromium = PlaywrightCheckInFactory.playwrightCreateOptions("chromium");
        assertEquals(
                PlaywrightNodeSupport.PLAYWRIGHT_DOWNLOAD_HOST,
                chromium.env.get("PLAYWRIGHT_DOWNLOAD_HOST"));
    }
}
