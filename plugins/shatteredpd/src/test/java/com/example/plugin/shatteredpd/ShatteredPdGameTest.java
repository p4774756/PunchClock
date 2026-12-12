package com.example.plugin.shatteredpd;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Shattered Pixel Dungeon v4.0.3 真實附檔清單挑檔、啟動指令、預設靜音、存檔位置與雲端代號（#1781）。 */
public class ShatteredPdGameTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private ShatteredPdGame game(Platform p) throws IOException {
        return new ShatteredPdGame(p, tmp.getRoot().toPath().resolve("jre"));
    }

    @Test
    public void picksCrossPlatformJavaJarOnEveryDesktop() throws Exception {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(ShatteredPdGame.REPO), TestSupport.fixture("spd-release-v4.0.3.json"));
        for (Platform p : new Platform[] {Platform.MAC_X64, Platform.MAC_ARM64, Platform.WINDOWS_X64, Platform.LINUX_X64}) {
            GithubReleases.Pick pick = GithubReleases.resolve(game(p), p, net);
            assertEquals("v4.0.3", pick.tag);
            assertEquals("不挑 macOS.zip／Windows.zip，一律用跨平台 JAR", "ShatteredPD-v4.0.3-Java.jar", pick.asset.name);
            assertEquals(54805815L, pick.asset.size);
            assertEquals(ShatteredPdGame.KNOWN_SHA256, pick.asset.sha256());
        }
        assertTrue(game(Platform.OTHER).assetPatterns(Platform.OTHER).isEmpty());
    }

    @Test
    public void fallsBackToKnownReleaseWithOfficialChecksum() throws Exception {
        ShatteredPdGame g = game(Platform.WINDOWS_X64);
        GithubReleases.Pick p = GithubReleases.resolve(g, Platform.WINDOWS_X64, new TestSupport.FakeNet());
        assertEquals("v4.0.3", p.tag);
        assertEquals("https://github.com/00-Evan/shattered-pixel-dungeon/releases/download/v4.0.3/"
                + "ShatteredPD-v4.0.3-Java.jar", p.asset.url);
        assertEquals(ShatteredPdGame.KNOWN_SHA256, p.asset.sha256());
        assertNull(g.fallbackAssetName(Platform.OTHER));
    }

    @Test
    public void macCommandStartsOnFirstThreadWithSameJava() throws Exception {
        Path home = tmp.newFolder("home with space").toPath();
        Path jar = home.resolve("engine").resolve(ShatteredPdGame.JAR_NAME);
        ShatteredPdGame g = game(Platform.MAC_X64);
        LaunchContext ctx = new LaunchContext(Platform.MAC_X64, jar, home, null, g.checkData(null), true, true);
        List<String> cmd = g.command(ctx);
        assertEquals(List.of(tmp.getRoot().toPath().resolve("jre/bin/java").toString(),
                "-XstartOnFirstThread",
                "-Duser.home=" + home.resolve("home").toAbsolutePath(),
                "-jar", jar.toAbsolutePath().toString()), cmd);
        assertEquals(jar.getParent().toAbsolutePath(), g.workingDir(ctx));
        assertTrue(g.environment(ctx, Map.of()).isEmpty());
    }

    @Test
    public void windowsUsesJavawAndNoFirstThreadFlag() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Path bin = Files.createDirectories(tmp.getRoot().toPath().resolve("jre/bin"));
        ShatteredPdGame g = game(Platform.WINDOWS_X64);
        LaunchContext ctx = new LaunchContext(Platform.WINDOWS_X64, home.resolve("engine/ShatteredPD.jar"), home, null,
                g.checkData(null), true, true);
        assertFalse("沒有 Java 時啟動前就說清楚", g.preflight(ctx, new TestSupport.FakeRunner()).isEmpty());
        Files.write(bin.resolve("java.exe"), new byte[] {1});
        assertEquals(bin.resolve("java.exe").toString(), g.command(ctx).get(0));
        Files.write(bin.resolve("javaw.exe"), new byte[] {1});
        List<String> cmd = g.command(ctx);
        assertEquals("用 javaw 不開主控台視窗", bin.resolve("javaw.exe").toString(), cmd.get(0));
        assertFalse(cmd.contains("-XstartOnFirstThread"));
        assertTrue(g.preflight(ctx, new TestSupport.FakeRunner()).isEmpty());
    }

    @Test
    public void linuxPointsXdgDataHomeIntoGameFolder() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        ShatteredPdGame g = game(Platform.LINUX_X64);
        LaunchContext ctx = new LaunchContext(Platform.LINUX_X64, home.resolve("engine/ShatteredPD.jar"), home, null,
                g.checkData(null), true, true);
        assertEquals(home.resolve("home/.local/share").toAbsolutePath().toString(),
                g.environment(ctx, Map.of()).get("XDG_DATA_HOME"));
        assertEquals(home.resolve("home/.local/share/.shatteredpixel/shattered-pixel-dungeon"), g.saveDir(home));
    }

    @Test
    public void firstLaunchIsMutedWindowedAndTraditionalChinese() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        ShatteredPdGame g = game(Platform.MAC_X64);
        g.prepare(new LaunchContext(Platform.MAC_X64, null, home, null, g.checkData(null), true, true));
        Path file = home.resolve("home/Library/Application Support/Shattered Pixel Dungeon/settings.xml");
        assertTrue(Files.isRegularFile(file));
        Properties p = new Properties();
        try (java.io.InputStream in = Files.newInputStream(file)) {
            p.loadFromXML(in);
        }
        assertEquals("false", p.getProperty("music"));
        assertEquals("false", p.getProperty("soundfx"));
        assertEquals("官方桌面版預設全螢幕，要關掉", "false", p.getProperty("fullscreen"));
        assertEquals("zh-hant", p.getProperty("language"));
    }

    @Test
    public void keepsOtherSettingsAndOnlyUnmutesWhenUnchecked() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        ShatteredPdGame g = game(Platform.WINDOWS_X64);
        Path file = ShatteredPdGame.settingsFile(home, Platform.WINDOWS_X64);
        assertEquals(home.resolve("home/AppData/Roaming/.shatteredpixel/Shattered Pixel Dungeon/settings.xml"), file);
        Files.createDirectories(file.getParent());
        Properties old = new Properties();
        old.setProperty("language", "en");
        old.setProperty("zoom", "2");
        old.setProperty("music", "true");
        try (OutputStream out = Files.newOutputStream(file)) {
            old.storeToXML(out, null);
        }
        g.prepare(new LaunchContext(Platform.WINDOWS_X64, null, home, null, g.checkData(null), true, true));
        Properties p = ShatteredPdGame.readSettings(file);
        assertEquals("使用者自己改的語言不動", "en", p.getProperty("language"));
        assertEquals("2", p.getProperty("zoom"));
        assertEquals("false", p.getProperty("music"));
        g.prepare(new LaunchContext(Platform.WINDOWS_X64, null, home, null, g.checkData(null), false, false));
        p = ShatteredPdGame.readSettings(file);
        assertEquals("true", p.getProperty("music"));
        assertEquals("true", p.getProperty("soundfx"));
        assertEquals("true", p.getProperty("fullscreen"));
    }

    @Test
    public void savesLiveInsidePluginFolderAndSyncOnlyDatFiles() throws Exception {
        Path home = tmp.getRoot().toPath();
        assertEquals(home.resolve("home/Library/Application Support/Shattered Pixel Dungeon"),
                game(Platform.MAC_ARM64).saveDir(home));
        ShatteredPdGame g = game(Platform.WINDOWS_X64);
        assertTrue(g.isSaveFile("game1/game.dat"));
        assertTrue(g.isSaveFile("game2\\depth3.dat"));
        assertTrue(g.isSaveFile("rankings.dat"));
        assertTrue(g.isSaveFile("badges.dat"));
        assertFalse("設定檔各台電腦自己留", g.isSaveFile("settings.xml"));
        assertFalse(g.isSaveFile("../x.dat"));
        assertFalse(g.isSaveFile("/x.dat"));
        assertEquals("native-shatteredpd", g.cloudSlot());
        assertTrue(g.cloudSlot().matches("[A-Za-z0-9._-]{1,64}"));
        assertTrue("不用選版本", g.variantChoices().isEmpty());
    }

    @Test
    public void verifyJarRejectsOtherFiles() throws Exception {
        Path good = TestSupport.spdJar(tmp.newFile("good.jar").toPath());
        ShatteredPdGame.verifyJar(good);
        Path other = tmp.newFile("other.jar").toPath();
        Files.write(other, TestSupport.zip(new String[] {"a.txt"}, new byte[][] {{1}}));
        try {
            ShatteredPdGame.verifyJar(other);
            fail();
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Shattered Pixel Dungeon"));
        }
    }
}
