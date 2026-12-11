package com.example.plugin.classicgames;

import org.junit.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 平台偵測與「依平台挑官方發行檔」（用 DevilutionX 1.5.5 真實的附檔清單）。 */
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
    public void picksOfficialDevilutionxAssets() throws Exception {
        GithubReleases.Release r = GithubReleases.parse(TestSupport.fixture("devilutionx-1.5.5.json"));
        assertEquals("1.5.5", r.tag);
        DevilutionXGame g = new DevilutionXGame();
        assertEquals("Intel Mac 用 Universal（intel-x86 版是 32 位元，新版 macOS 不能跑）",
                "devilutionx-macOS-universal.dmg", GithubReleases.pickAsset(r.assets, g.assetPatterns(Platform.MAC_X64)).name);
        assertEquals("devilutionx-macOS-universal.dmg", GithubReleases.pickAsset(r.assets, g.assetPatterns(Platform.MAC_ARM64)).name);
        assertEquals("devilutionx-windows-x86_64.zip", GithubReleases.pickAsset(r.assets, g.assetPatterns(Platform.WINDOWS_X64)).name);
        assertEquals("devilutionx-windows-i386.zip", GithubReleases.pickAsset(r.assets, g.assetPatterns(Platform.WINDOWS_X86)).name);
        assertTrue(g.assetPatterns(Platform.LINUX_X64).isEmpty());
        assertEquals("https://github.com/diasurgical/DevilutionX/releases/download/1.5.5/devilutionx-windows-x86_64.zip",
                GithubReleases.pickAsset(r.assets, g.assetPatterns(Platform.WINDOWS_X64)).url);
    }

    @Test
    public void macNeverPicks32BitIntelOrPpcBuilds() {
        DevilutionXGame g = new DevilutionXGame();
        List<ReleaseAsset> legacy = List.of(new ReleaseAsset("devilutionx-macOS-10.4-tiger-ppc.dmg", "u1", 1),
                new ReleaseAsset("devilutionx-macOS-intel-x86.dmg", "u2", 2));
        assertNull(GithubReleases.pickAsset(legacy, g.assetPatterns(Platform.MAC_X64)));
        assertNull(GithubReleases.pickAsset(legacy, g.assetPatterns(Platform.MAC_ARM64)));
        assertEquals("u3", GithubReleases.pickAsset(List.of(new ReleaseAsset("devilutionx-macOS-x86_64.dmg", "u3", 3)),
                g.assetPatterns(Platform.MAC_X64)).url);
        assertEquals(DevilutionXGame.MAC_UNIVERSAL_ASSET, g.fallbackAssetName(Platform.MAC_X64));
    }

    @Test
    public void resolveUsesApiThenFallsBackToLatestDownloadUrl() throws Exception {
        DevilutionXGame g = new DevilutionXGame();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(DevilutionXGame.REPO), TestSupport.fixture("devilutionx-1.5.5.json"));
        GithubReleases.Pick p = GithubReleases.resolve(g, Platform.MAC_X64, net);
        assertEquals("1.5.5", p.tag);
        assertEquals("devilutionx-macOS-universal.dmg", p.asset.name);

        TestSupport.FakeNet blocked = new TestSupport.FakeNet();
        GithubReleases.Pick f = GithubReleases.resolve(g, Platform.WINDOWS_X64, blocked);
        assertEquals("latest", f.tag);
        assertEquals("https://github.com/diasurgical/DevilutionX/releases/latest/download/devilutionx-windows-x86_64.zip",
                f.asset.url);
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
