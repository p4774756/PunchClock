package com.example.plugin.classicgames;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 平台偵測與「依平台挑官方發行檔」（《重裝武力》SeriousSamClassic 1.10.7 真實的附檔清單）。 */
public class PlatformAndReleaseTest {

    @Test
    public void detectsPlatforms() {
        assertEquals(Platform.MAC_X64, Platform.detect("Mac OS X", "x86_64"));
        assertEquals(Platform.MAC_ARM64, Platform.detect("Mac OS X", "aarch64"));
        assertEquals(Platform.WINDOWS_X64, Platform.detect("Windows 10", "amd64"));
        assertEquals(Platform.WINDOWS_X64, Platform.detect("Windows 11", "AMD64"));
        assertEquals(Platform.WINDOWS_X86, Platform.detect("Windows 7", "x86"));
        assertEquals(Platform.LINUX_X64, Platform.detect("Linux", "amd64"));
        assertEquals(Platform.OTHER, Platform.detect("Linux", "aarch64"));
        assertEquals(Platform.OTHER, Platform.detect(null, null));
        assertTrue(Platform.MAC_X64.isMac() && !Platform.MAC_X64.isWindows());
        assertTrue(Platform.WINDOWS_X64.isWindows());
    }

    @Test
    public void resolveUsesApiThenFallsBackToPinnedUrl() throws Exception {
        SeriousSamGame g = new SeriousSamGame();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(SeriousSamGame.REPO), TestSupport.fixture("serioussamclassic-1.10.7.json"));
        GithubReleases.Pick p = GithubReleases.resolve(g, Platform.MAC_X64, net);
        assertEquals("1.10.7", p.tag);
        assertEquals(SeriousSamGame.MAC_ASSET, p.asset.name);
        GithubReleases.Pick w = GithubReleases.resolve(g, Platform.WINDOWS_X64, net);
        assertEquals(SeriousSamGame.WIN64_ASSET, w.asset.name);

        TestSupport.FakeNet blocked = new TestSupport.FakeNet();
        GithubReleases.Pick f = GithubReleases.resolve(g, Platform.WINDOWS_X64, blocked);
        assertEquals("1.10.7", f.tag);
        assertTrue(f.asset.url, f.asset.url.endsWith("/releases/download/1.10.7/" + SeriousSamGame.WIN64_ASSET));
        try {
            GithubReleases.resolve(g, Platform.LINUX_X64, net);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Linux"));
        }
    }

    @Test(expected = IOException.class)
    public void badJsonIsAnIOException() throws Exception {
        GithubReleases.parse("<html>rate limited</html>");
    }
}
