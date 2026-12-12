package com.example.plugin.openra;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** OpenRA release-20250330 真實附檔清單挑檔、啟動參數、存檔位置與雲端代號（#1759）。 */
public class OpenRaGameTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final OpenRaGame g = new OpenRaGame();

    @Test
    public void picksOfficialAssetsPerPlatform() throws Exception {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(OpenRaGame.REPO), TestSupport.fixture("openra-release-20250330.json"));
        GithubReleases.Pick mac = GithubReleases.resolve(g, Platform.MAC_X64, net);
        assertEquals("release-20250330", mac.tag);
        assertEquals("OpenRA-release-20250330.dmg", mac.asset.name);
        assertEquals("OpenRA-release-20250330.dmg", GithubReleases.resolve(g, Platform.MAC_ARM64, net).asset.name);
        assertEquals("OpenRA-release-20250330-x64-winportable.zip",
                GithubReleases.resolve(g, Platform.WINDOWS_X64, net).asset.name);
        assertEquals("OpenRA-release-20250330-x86-winportable.zip",
                GithubReleases.resolve(g, Platform.WINDOWS_X86, net).asset.name);
        assertTrue("Linux 不支援", g.assetPatterns(Platform.LINUX_X64).isEmpty());
    }

    @Test
    public void fallsBackToKnownReleaseWhenApiBlocked() throws Exception {
        GithubReleases.Pick p = GithubReleases.resolve(g, Platform.WINDOWS_X64, new TestSupport.FakeNet());
        assertEquals("release-20250330", p.tag);
        assertEquals("https://github.com/OpenRA/OpenRA/releases/download/release-20250330/"
                + "OpenRA-release-20250330-x64-winportable.zip", p.asset.url);
        assertTrue(g.fallbackAssetName(Platform.MAC_X64).endsWith("/OpenRA-release-20250330.dmg"));
        assertNull(g.fallbackAssetName(Platform.LINUX_X64));
    }

    @Test
    public void allThreeModsMustBeInstalled() throws Exception {
        Path engine = tmp.newFolder("engine").toPath();
        assertNull(g.findExecutable(engine, Platform.WINDOWS_X64));
        Files.write(engine.resolve("RedAlert.exe"), new byte[] {1});
        Files.write(engine.resolve("TiberianDawn.exe"), new byte[] {1});
        assertNull("少了沙丘 2000", g.findExecutable(engine, Platform.WINDOWS_X64));
        Files.write(engine.resolve("Dune2000.exe"), new byte[] {1});
        assertEquals(engine.resolve("RedAlert.exe"), g.findExecutable(engine, Platform.WINDOWS_X64));
        assertEquals(engine.resolve("Dune2000.exe"), OpenRaGame.executable(engine, Platform.WINDOWS_X64, "d2k"));

        Path mac = tmp.newFolder("mac").toPath();
        for (String app : new String[] {"OpenRA - Red Alert.app", "OpenRA - Tiberian Dawn.app", "OpenRA - Dune 2000.app"}) {
            Path bin = Files.createDirectories(mac.resolve(app).resolve("Contents").resolve("MacOS"));
            Files.write(bin.resolve("Launcher"), new byte[] {1});
        }
        assertEquals(mac.resolve("OpenRA - Tiberian Dawn.app/Contents/MacOS/Launcher"),
                OpenRaGame.executable(mac, Platform.MAC_X64, "cnc"));
        assertNotNull(g.findExecutable(mac, Platform.MAC_X64));
    }

    @Test
    public void windowsCommandRunsGameInProcessWithOwnSupportDir() throws Exception {
        Path home = tmp.newFolder("home with space").toPath();
        Path engine = Files.createDirectories(home.resolve("engine"));
        for (String exe : new String[] {"RedAlert.exe", "TiberianDawn.exe", "Dune2000.exe"}) {
            Files.write(engine.resolve(exe), new byte[] {1});
        }
        LaunchContext ctx = new LaunchContext(Platform.WINDOWS_X64, engine.resolve("RedAlert.exe"), home, null,
                g.checkData(null, "cnc"), true, true);
        g.prepare(ctx);
        assertTrue("SupportDir 要先存在", Files.isDirectory(home.resolve("support")));
        List<String> cmd = g.command(ctx);
        assertEquals(List.of(engine.resolve("TiberianDawn.exe").toString(),
                "Engine.LaunchPath=" + engine.resolve("TiberianDawn.exe"),
                "Game.Mod=cnc",
                "Engine.SupportDir=" + home.resolve("support").toAbsolutePath(),
                "Graphics.Mode=Windowed",
                "Sound.Mute=True"), cmd);
    }

    @Test
    public void macCommandUsesAppLauncher() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Path bin = Files.createDirectories(home.resolve("engine/OpenRA - Dune 2000.app/Contents/MacOS"));
        Files.write(bin.resolve("Launcher"), new byte[] {1});
        LaunchContext ctx = new LaunchContext(Platform.MAC_X64, bin.resolve("Launcher"), home, null,
                g.checkData(null, "d2k"), false, false);
        List<String> cmd = g.command(ctx);
        assertEquals(bin.resolve("Launcher").toString(), cmd.get(0));
        assertFalse("macOS 由 .app 的 Launcher 自己帶 Game.Mod", String.join(" ", cmd).contains("Game.Mod"));
        assertTrue(cmd.contains("Graphics.Mode=PseudoFullscreen"));
        assertTrue(cmd.contains("Sound.Mute=False"));
        assertTrue(cmd.contains("Engine.SupportDir=" + home.resolve("support").toAbsolutePath()));
    }

    @Test
    public void savesAndCloudSlotsAreSeparatePerMod() {
        Path home = tmp.getRoot().toPath();
        assertEquals(home.resolve("support/Saves/ra"), g.saveDir(home, "ra"));
        assertEquals(home.resolve("support/Saves/d2k"), g.saveDir(home, "d2k"));
        assertTrue(g.isSaveFile("release-20250330/Allies 01.orasav"));
        assertTrue(g.isSaveFile("release-20250330\\x.ORASAV"));
        assertFalse(g.isSaveFile("release-20250330/settings.yaml"));
        assertFalse(g.isSaveFile("../x.orasav"));
        Set<String> slots = new HashSet<>();
        for (String[] v : g.variantChoices()) {
            String s = g.cloudSlot(v[0]);
            assertTrue(s, s.matches("[A-Za-z0-9._-]{1,64}"));
            assertTrue(slots.add(s));
        }
        assertEquals(Set.of("native-openra-ra", "native-openra-cnc", "native-openra-d2k"), slots);
        assertEquals("ra", g.variantChoices().get(0)[0]);
    }

    @Test
    public void macOsVersionNote() {
        assertNull("macOS 12.7.6 Intel 可以跑", g.platformNote(Platform.MAC_X64, "12.7.6"));
        assertNull(g.platformNote(Platform.MAC_X64, "10.15.7"));
        assertNotNull(g.platformNote(Platform.MAC_X64, "10.14.6"));
        assertNull(g.platformNote(Platform.WINDOWS_X64, "10.0"));
    }
}
