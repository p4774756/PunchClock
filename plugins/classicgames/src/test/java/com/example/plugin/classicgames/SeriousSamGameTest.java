package com.example.plugin.classicgames;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1700《重裝武力》：下載檔挑選、.gro 資料夾檢查、TFE／TSE 啟動參數、macOS 函式庫檢查、只同步 SaveGame。 */
public class SeriousSamGameTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final SeriousSamGame g = new SeriousSamGame(List.of());

    private static final String BASE = "https://github.com/tx00100xt/SeriousSamClassic/releases/download/1.10.7/";

    // ---- 下載檔 ----

    @Test
    public void picksVerifiedAssetsFromRealRelease() throws Exception {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(SeriousSamGame.REPO), TestSupport.fixture("serioussamclassic-1.10.7.json"));
        GithubReleases.Pick mac = GithubReleases.resolve(g, Platform.MAC_X64, net);
        assertEquals("1.10.7", mac.tag);
        assertEquals(SeriousSamGame.MAC_ASSET, mac.asset.name);
        assertEquals(BASE + SeriousSamGame.MAC_ASSET, mac.asset.url);
        GithubReleases.Pick win = GithubReleases.resolve(g, Platform.WINDOWS_X64, net);
        assertEquals("一般版，不是 directx9 版", SeriousSamGame.WIN64_ASSET, win.asset.name);
        assertEquals(BASE + SeriousSamGame.WIN64_ASSET, win.asset.url);
        assertEquals(SeriousSamGame.WIN32_ASSET, GithubReleases.resolve(g, Platform.WINDOWS_X86, net).asset.name);
        assertTrue(g.assetPatterns(Platform.MAC_ARM64).isEmpty());
        assertTrue(g.assetPatterns(Platform.LINUX_X64).isEmpty());
    }

    @Test
    public void fallsBackToPinnedVersionUrlWhenApiFails() throws Exception {
        TestSupport.FakeNet net = new TestSupport.FakeNet(); // API 回 403
        GithubReleases.Pick mac = GithubReleases.resolve(g, Platform.MAC_X64, net);
        assertEquals("1.10.7", mac.tag);
        assertEquals(SeriousSamGame.MAC_ASSET, mac.asset.name);
        assertEquals(BASE + SeriousSamGame.MAC_ASSET, mac.asset.url);
        GithubReleases.Pick win = GithubReleases.resolve(g, Platform.WINDOWS_X64, net);
        assertEquals(BASE + SeriousSamGame.WIN64_ASSET, win.asset.url);
        assertEquals("latest", GithubReleases.tagOf("https://example.com/a.zip"));
    }

    // ---- .gro 資料夾 ----

    @Test
    public void detectsFirstAndSecondEncounter() throws Exception {
        DataCheck tfe = g.checkData(TestSupport.samData(tmp.newFolder("tfe").toPath(), "tfe"), "auto");
        assertTrue(tfe.toString(), tfe.ok);
        assertEquals("tfe", tfe.variant);
        assertTrue(tfe.message, tfe.message.contains("第一次遭遇") && tfe.message.contains("6 個 .gro"));
        DataCheck tse = g.checkData(TestSupport.samData(tmp.newFolder("tse").toPath(), "tse"), "auto");
        assertTrue(tse.toString(), tse.ok);
        assertEquals("tse", tse.variant);
        assertTrue(tse.message.contains("第二次遭遇"));
    }

    @Test
    public void bothGamesInOneFolderNeedsVariantChoice() throws Exception {
        Path dir = tmp.newFolder("both").toPath();
        TestSupport.samData(dir, "tfe");
        TestSupport.samData(dir, "tse");
        DataCheck auto = g.checkData(dir, "auto");
        assertFalse(auto.ok);
        assertTrue(auto.message, auto.message.contains("版本"));
        DataCheck tse = g.checkData(dir, "tse");
        assertTrue(tse.ok);
        assertEquals("tse", tse.variant);
        assertEquals("tfe", g.checkData(dir, "tfe").variant);
    }

    @Test
    public void rejectsWrongOrBrokenData() throws Exception {
        assertFalse(g.checkData(null, "auto").ok);
        Path file = tmp.newFile("1_00c.gro").toPath();
        assertFalse("要選資料夾", g.checkData(file, "auto").ok);
        Path empty = tmp.newFolder("empty").toPath();
        assertTrue(g.checkData(empty, "auto").message.contains("沒有 .gro"));
        Path other = tmp.newFolder("other").toPath();
        TestSupport.gro(other.resolve("Mod.gro"));
        assertTrue(g.checkData(other, "auto").message.contains("不是第一次或第二次遭遇"));
        Path partial = tmp.newFolder("partial").toPath();
        TestSupport.gro(partial.resolve("1_00c.gro"));
        DataCheck p = g.checkData(partial, "auto");
        assertFalse(p.ok);
        assertTrue(p.message, p.message.contains("1_00_music.gro"));
        Path tfeOnly = TestSupport.samData(tmp.newFolder("tfeonly").toPath(), "tfe");
        DataCheck wrong = g.checkData(tfeOnly, "tse");
        assertFalse("指定第二次遭遇但只有第一次的檔案", wrong.ok);
        assertTrue(wrong.message, wrong.message.contains("SE1_00.gro") && wrong.message.contains("自動判斷"));
        Path broken = TestSupport.samData(tmp.newFolder("broken").toPath(), "tfe");
        Files.write(broken.resolve("1_00c.gro"), "not a zip".getBytes());
        assertTrue(g.checkData(broken, "auto").message.contains("不是有效的 .gro"));
    }

    @Test
    public void groNamesAreCaseInsensitive() throws Exception {
        Path dir = tmp.newFolder("upper").toPath();
        TestSupport.gro(dir.resolve("SE1_00.GRO"));
        TestSupport.gro(dir.resolve("se1_00_levels.gro"));
        Files.createDirectories(dir.resolve("LEVELS"));
        Files.write(dir.resolve("LEVELS/Some.WLD"), new byte[] {1});
        DataCheck c = g.checkData(dir, "auto");
        assertTrue(c.toString(), c.ok);
        assertEquals("tse", c.variant);
    }

    @Test
    public void groWithoutLevelsFolderTellsUserToExtractFully() throws Exception {
        for (String variant : new String[] {"tfe", "tse"}) {
            Path dir = TestSupport.samData(tmp.newFolder("nolevels-" + variant).toPath(), variant);
            TestSupport.deleteTree(dir.resolve("Levels"));
            DataCheck c = g.checkData(dir, "auto");
            assertFalse(c.toString(), c.ok);
            assertTrue(c.message, c.message.contains("缺少 Levels 資料夾") && c.message.contains("01_Hatshepsut.wld")
                    && c.message.contains("GOG") && c.message.contains("Scripts") && c.message.contains("Data"));
            assertFalse("不能用到打卡字樣", c.message.contains("打卡"));
        }
    }

    @Test
    public void emptyLevelsFolderIsRejectedButAnyWldPasses() throws Exception {
        Path dir = TestSupport.samData(tmp.newFolder("emptylevels").toPath(), "tfe");
        Files.delete(dir.resolve("Levels/01_Hatshepsut.wld"));
        DataCheck empty = g.checkData(dir, "auto");
        assertFalse(empty.ok);
        assertTrue(empty.message, empty.message.contains("Levels 資料夾裡沒有 .wld"));
        Files.write(dir.resolve("Levels/Sub.txt"), new byte[] {1});
        assertFalse("非 .wld 不算", g.checkData(dir, "auto").ok);
        Files.write(dir.resolve("Levels/Other_Level.wld"), new byte[] {1});
        assertTrue("Levels 下有別的 .wld 就算過", g.checkData(dir, "auto").ok);
    }

    @Test
    public void levelsFolderIsCheckedForSelectedVariantToo() throws Exception {
        Path dir = TestSupport.samData(tmp.newFolder("tseonly").toPath(), "tse");
        TestSupport.deleteTree(dir.resolve("Levels"));
        DataCheck c = g.checkData(dir, "tse");
        assertFalse(c.ok);
        assertTrue(c.message, c.message.contains("第二次遭遇") && c.message.contains("Levels"));
    }

    // ---- 啟動 ----

    private LaunchContext ctx(Platform pf, Path home, Path data, String variant, boolean windowed, boolean muted)
            throws IOException {
        String exe = SeriousSamGame.exeName(pf);
        TestSupport.samEngineDir(home.resolve("engine"), exe);
        Path tfeExe = g.findExecutable(home.resolve("engine"), pf);
        return new LaunchContext(pf, tfeExe, home, data, DataCheck.ok(variant, ""), windowed, muted);
    }

    @Test
    public void macCommandUsesVariantBinaryPortableCdpathAndScript() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Path data = TestSupport.samData(tmp.newFolder("Serious Sam TSE").toPath(), "tse");
        LaunchContext c = ctx(Platform.MAC_X64, home, data, "tse", true, true);
        List<String> cmd = g.command(c);
        assertEquals(home.resolve("engine/x64/SamTSE/Bin/SeriousSam").toString(), cmd.get(0));
        assertEquals("+portable", cmd.get(1));
        assertEquals("+cdpath", cmd.get(2));
        assertEquals("資料夾含空白也是一個參數，結尾補分隔符", data.toAbsolutePath() + File.separator, cmd.get(3));
        assertEquals("+script", cmd.get(4));
        assertEquals("Scripts\\" + SeriousSamGame.LAUNCH_SCRIPT, cmd.get(5));
        assertEquals(6, cmd.size());
    }

    @Test
    public void windowsCommandHasNoPortableFlagAndUsesTfeBinary() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Path data = TestSupport.samData(tmp.newFolder("tfe").toPath(), "tfe");
        LaunchContext c = ctx(Platform.WINDOWS_X64, home, data, "tfe", true, false);
        List<String> cmd = g.command(c);
        assertEquals(home.resolve("engine/x64/SamTFE/Bin/SeriousSam.exe").toString(), cmd.get(0));
        assertFalse(cmd.contains("+portable"));
        assertEquals("+cdpath", cmd.get(1));
    }

    // ---- macOS 函式庫搜尋路徑（#1707）----

    @Test
    public void macEnvironmentPointsDyldAtBinForBothVariants() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Path data = tmp.newFolder("data").toPath();
        for (String variant : new String[] {"tfe", "tse"}) {
            LaunchContext c = ctx(Platform.MAC_X64, home, data, variant, true, true);
            String bin = home.resolve("engine/x64/" + ("tse".equals(variant) ? "SamTSE" : "SamTFE") + "/Bin")
                    .toAbsolutePath().toString();
            Map<String, String> env = g.environment(c, new LinkedHashMap<>());
            assertEquals(variant, bin, env.get("DYLD_LIBRARY_PATH"));
            String fb = env.get("DYLD_FALLBACK_LIBRARY_PATH");
            assertTrue(fb, fb.contains("/usr/local/lib"));
            assertTrue(fb, fb.endsWith("/usr/lib"));
            assertFalse("不能含另一套的 Bin", env.get("DYLD_LIBRARY_PATH").contains(
                    "tse".equals(variant) ? "SamTFE" : "SamTSE"));
        }
    }

    @Test
    public void macEnvironmentKeepsExistingValuesAndAddsDylibSubdirs() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Path data = tmp.newFolder("data").toPath();
        LaunchContext c = ctx(Platform.MAC_X64, home, data, "tfe", true, true);
        Path bin = home.resolve("engine/x64/SamTFE/Bin").toAbsolutePath();
        Files.createDirectories(bin.resolve("Debug"));
        Files.write(bin.resolve("Debug/libEngine.dylib"), new byte[] {1});
        Files.createDirectories(bin.resolve("empty"));
        Map<String, String> inherited = new LinkedHashMap<>();
        inherited.put("DYLD_LIBRARY_PATH", "/opt/mine:/opt/other");
        inherited.put("DYLD_FALLBACK_LIBRARY_PATH", "/opt/fallback");
        inherited.put("HOME", "/Users/x");
        SeriousSamGame withLibs = new SeriousSamGame(List.of(Paths.get("/usr/local/opt/sdl2/lib")));
        Map<String, String> env = withLibs.environment(c, inherited);
        assertEquals(bin + ":" + bin.resolve("Debug") + ":/opt/mine:/opt/other", env.get("DYLD_LIBRARY_PATH"));
        assertEquals("/opt/fallback:" + Paths.get("/usr/local/opt/sdl2/lib") + ":/usr/local/lib:/usr/lib",
                env.get("DYLD_FALLBACK_LIBRARY_PATH"));
        assertEquals("不改動傳進來的環境", "/opt/fallback", inherited.get("DYLD_FALLBACK_LIBRARY_PATH"));
    }

    @Test
    public void macFallbackKeepsDyldDefaultsWhenNothingInherited() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = ctx(Platform.MAC_X64, home, tmp.newFolder("data").toPath(), "tfe", true, true);
        Map<String, String> inherited = new LinkedHashMap<>();
        inherited.put("HOME", "/Users/x");
        Map<String, String> env = g.environment(c, inherited);
        assertEquals("/Users/x/lib:/usr/local/lib:/usr/lib", env.get("DYLD_FALLBACK_LIBRARY_PATH"));
    }

    @Test
    public void windowsHasNoExtraEnvironment() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = ctx(Platform.WINDOWS_X64, home, tmp.newFolder("data").toPath(), "tfe", true, true);
        assertTrue(g.environment(c, new LinkedHashMap<>()).isEmpty());
    }

    @Test
    public void prepareWritesWindowedMuteScriptAndRestoresVolumeOnce() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Path data = TestSupport.samData(tmp.newFolder("tfe").toPath(), "tfe");
        Path root = home.resolve("engine/x64/SamTFE");
        Path script = root.resolve("Scripts").resolve(SeriousSamGame.LAUNCH_SCRIPT);

        g.prepare(ctx(Platform.MAC_X64, home, data, "tfe", true, true));
        String s = new String(Files.readAllBytes(script), StandardCharsets.UTF_8);
        assertTrue(s, s.contains("sam_bFullScreen = 0;"));
        assertTrue(s, s.contains("snd_fSoundVolume = 0.0;") && s.contains("snd_fMusicVolume = 0.0;"));
        assertTrue(Files.isDirectory(root.resolve("SaveGame")));

        g.prepare(ctx(Platform.MAC_X64, home, data, "tfe", false, false));
        s = new String(Files.readAllBytes(script), StandardCharsets.UTF_8);
        assertTrue(s, s.contains("sam_bFullScreen = 1;"));
        assertTrue("上次靜音過，這次調回來", s.contains("snd_fSoundVolume = 1.0;"));

        g.prepare(ctx(Platform.MAC_X64, home, data, "tfe", true, false));
        s = new String(Files.readAllBytes(script), StandardCharsets.UTF_8);
        assertFalse("使用者自己調的音量不再改", s.contains("snd_fSoundVolume"));
        assertFalse("TSE 不受影響", Files.exists(home.resolve("engine/x64/SamTSE/Scripts").resolve(SeriousSamGame.LAUNCH_SCRIPT)));
    }

    @Test
    public void prepareFailsClearlyWhenEngineMissing() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = new LaunchContext(Platform.MAC_X64, home.resolve("x"), home, tmp.getRoot().toPath(),
                DataCheck.ok("tse", ""), true, true);
        try {
            g.prepare(c);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("重新下載引擎"));
        }
    }

    // ---- macOS 函式庫 ----

    @Test
    public void macPreflightReportsMissingLibrariesWithBrewHint() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = ctx(Platform.MAC_X64, home, tmp.getRoot().toPath(), "tfe", true, true);
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("otool", cmd -> new CommandRunner.Result(0, cmd.get(2) + ":\n"
                + "\t/usr/local/opt/sdl2/lib/libSDL2-2.0.0.dylib (compatibility version 3001.0.0)\n"
                + "\t@rpath/libEngine.dylib (compatibility version 0.0.0)\n"
                + "\t/usr/lib/libc++.1.dylib (compatibility version 1.0.0)\n"
                + "\t/System/Library/Frameworks/OpenGL.framework/Versions/A/OpenGL (compatibility version 1.0.0)\n"));
        List<String> problems = new SeriousSamGame(List.of(tmp.newFolder("nolibs").toPath())).preflight(c, runner);
        assertEquals(1, problems.size());
        String p = problems.get(0);
        assertTrue(p, p.contains("SDL2") && p.contains("libogg") && p.contains("libvorbis"));
        assertTrue(p, p.contains("brew install sdl2 libogg libvorbis"));
        assertTrue("看了執行檔與 libEngine", runner.commands.size() == 2);
        assertEquals(home.resolve("engine/x64/SamTFE/Bin/SeriousSam").toString(), runner.commands.get(0).get(2));
    }

    @Test
    public void macPreflightPassesWhenHomebrewLibsPresent() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = ctx(Platform.MAC_X64, home, tmp.getRoot().toPath(), "tse", true, true);
        Path lib = tmp.newFolder("usr-local-lib").toPath();
        for (String n : SeriousSamGame.MAC_LIBS.keySet()) {
            Files.write(lib.resolve(n), new byte[] {1});
        }
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("otool", cmd -> new CommandRunner.Result(0, cmd.get(2) + ":\n"
                + "\t/usr/local/opt/sdl2/lib/libSDL2-2.0.0.dylib (compatibility version 3001.0.0)\n"));
        assertEquals(List.of(), new SeriousSamGame(List.of(lib)).preflight(c, runner));
    }

    @Test
    public void macPreflightStillChecksWithoutOtoolAndFlagsExtraLinkedLibrary() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = ctx(Platform.MAC_X64, home, tmp.getRoot().toPath(), "tfe", true, true);
        Path lib = tmp.newFolder("lib").toPath();
        for (String n : SeriousSamGame.MAC_LIBS.keySet()) {
            Files.write(lib.resolve(n), new byte[] {1});
        }
        TestSupport.FakeRunner noOtool = new TestSupport.FakeRunner();
        noOtool.handlers.put("otool", cmd -> {
            throw new IOException("No such file");
        });
        assertEquals("otool 不在也照樣檢查三個函式庫", List.of(), new SeriousSamGame(List.of(lib)).preflight(c, noOtool));

        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("otool", cmd -> new CommandRunner.Result(0, cmd.get(2) + ":\n"
                + "\t/usr/local/opt/zlib-ng/lib/libz-ng.2.dylib (compatibility version 2.0.0)\n"));
        List<String> problems = new SeriousSamGame(List.of(lib)).preflight(c, runner);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0), problems.get(0).contains("libz-ng.2.dylib"));
    }

    /** Windows 一般帳號建不了符號連結，那邊略過連結測試。 */
    private void assumeSymlinks() throws IOException {
        Path probe = tmp.newFolder("symlink-probe").toPath();
        Path target = probe.resolve("t");
        Files.write(target, new byte[] {1});
        try {
            Files.createSymbolicLink(probe.resolve("l"), target);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            org.junit.Assume.assumeNoException(e);
        }
    }

    private static void touch(Path p) throws IOException {
        Files.createDirectories(p.getParent());
        Files.write(p, new byte[] {1});
    }

    @Test
    public void macPreflightListsEveryMissingFileAndWhereItLooked() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = ctx(Platform.MAC_X64, home, tmp.getRoot().toPath(), "tfe", true, true);
        Path lib = tmp.newFolder("only-sdl").toPath();
        touch(lib.resolve("libSDL2-2.0.0.dylib"));
        List<String> problems = new SeriousSamGame(List.of(lib)).preflight(c, new TestSupport.FakeRunner());
        assertEquals(1, problems.size());
        String p = problems.get(0);
        assertFalse(p, p.contains("libSDL2-2.0.0.dylib"));
        assertTrue(p, p.contains("libogg.0.dylib") && p.contains("libvorbis.0.dylib")
                && p.contains("libvorbisfile.3.dylib"));
        assertTrue("列出找過的位置", p.contains(lib.toString()) && p.contains(home.toString())
                && p.contains("Bin"));
        assertTrue(p, p.contains("brew install sdl2 libogg libvorbis"));

        Path none = tmp.newFolder("none").toPath();
        String all = new SeriousSamGame(List.of(none)).preflight(c, new TestSupport.FakeRunner()).get(0);
        assertTrue(all, all.contains("libSDL2-2.0.0.dylib（SDL2）"));
    }

    @Test
    public void macPreflightFindsLibrariesInPluginFolderOrBin() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = ctx(Platform.MAC_X64, home, tmp.getRoot().toPath(), "tfe", true, true);
        Path bin = home.resolve("engine/x64/SamTFE/Bin");
        touch(home.resolve("libSDL2-2.0.0.dylib"));
        touch(home.resolve("lib/libogg.0.dylib"));
        touch(bin.resolve("libvorbis.0.dylib"));
        touch(bin.resolve("libvorbisfile.3.dylib"));
        assertEquals(List.of(), new SeriousSamGame(List.of()).preflight(c, new TestSupport.FakeRunner()));
    }

    @Test
    public void macEnvironmentAddsFoundLibraryDirsAfterBinAndBeforeInherited() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = ctx(Platform.MAC_X64, home, tmp.getRoot().toPath(), "tfe", true, true);
        Path bin = home.resolve("engine/x64/SamTFE/Bin").toAbsolutePath();
        Path brew = tmp.newFolder("brew-lib").toPath();
        Path empty = tmp.newFolder("empty-lib").toPath();
        touch(brew.resolve("libvorbisfile.3.dylib"));
        Map<String, String> inherited = new LinkedHashMap<>();
        inherited.put("DYLD_LIBRARY_PATH", "/opt/mine");
        Map<String, String> env = new SeriousSamGame(List.of(empty, brew)).environment(c, inherited);
        assertEquals(bin + ":" + brew + ":/opt/mine", env.get("DYLD_LIBRARY_PATH"));
        assertEquals("原值不被改", "/opt/mine", inherited.get("DYLD_LIBRARY_PATH"));
    }

    @Test
    public void prepareLinksVorbisfileIntoBinForBothVariants() throws Exception {
        assumeSymlinks();
        Path home = tmp.newFolder("home").toPath();
        Path data = tmp.newFolder("data").toPath();
        Path lib = tmp.newFolder("brew").toPath();
        touch(lib.resolve("libvorbisfile.3.dylib"));
        SeriousSamGame game = new SeriousSamGame(List.of(lib));
        for (String variant : new String[] {"tfe", "tse"}) {
            game.prepare(ctx(Platform.MAC_X64, home, data, variant, true, true));
            Path link = home.resolve("engine/x64/" + ("tse".equals(variant) ? "SamTSE" : "SamTFE")
                    + "/Bin/libvorbisfile.dylib");
            assertTrue(variant, Files.isSymbolicLink(link));
            assertEquals(variant, lib.resolve("libvorbisfile.3.dylib").toAbsolutePath(), Files.readSymbolicLink(link));
            assertTrue("連結指到存在的檔案", Files.exists(link));
        }
    }

    @Test
    public void prepareKeepsExistingVorbisfileAndPrefersUnversionedName() throws Exception {
        assumeSymlinks();
        Path home = tmp.newFolder("home").toPath();
        Path data = tmp.newFolder("data").toPath();
        Path lib = tmp.newFolder("brew").toPath();
        touch(lib.resolve("libvorbisfile.3.dylib"));
        touch(lib.resolve("libvorbisfile.dylib"));
        SeriousSamGame game = new SeriousSamGame(List.of(lib));
        LaunchContext c = ctx(Platform.MAC_X64, home, data, "tfe", true, true);
        Path link = home.resolve("engine/x64/SamTFE/Bin/libvorbisfile.dylib");
        game.prepare(c);
        assertEquals(lib.resolve("libvorbisfile.dylib").toAbsolutePath(), Files.readSymbolicLink(link));

        // 已經有的（例如使用者自己放的真檔）不能被蓋掉
        Files.delete(link);
        Files.write(link, new byte[] {7});
        game.prepare(c);
        assertFalse(Files.isSymbolicLink(link));
        assertEquals(1, Files.readAllBytes(link).length);

        // 壞掉的連結（指到已不存在的檔）會被換成新的
        Files.delete(link);
        Files.createSymbolicLink(link, home.resolve("gone.dylib"));
        game.prepare(c);
        assertTrue(Files.exists(link));
    }

    @Test
    public void prepareDoesNotLinkWhenNoVorbisfileOrNotMac() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        Path data = tmp.newFolder("data").toPath();
        new SeriousSamGame(List.of(tmp.newFolder("empty").toPath()))
                .prepare(ctx(Platform.MAC_X64, home, data, "tfe", true, true));
        Path link = home.resolve("engine/x64/SamTFE/Bin/libvorbisfile.dylib");
        assertFalse(Files.exists(link, java.nio.file.LinkOption.NOFOLLOW_LINKS));

        Path lib = tmp.newFolder("brew").toPath();
        touch(lib.resolve("libvorbisfile.3.dylib"));
        Path home2 = tmp.newFolder("home2").toPath();
        new SeriousSamGame(List.of(lib)).prepare(ctx(Platform.WINDOWS_X64, home2, data, "tfe", true, true));
        assertFalse(Files.exists(home2.resolve("engine/x64/SamTFE/Bin/libvorbisfile.dylib"),
                java.nio.file.LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    public void windowsHasNoLibraryPreflight() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        LaunchContext c = ctx(Platform.WINDOWS_X64, home, tmp.getRoot().toPath(), "tfe", true, true);
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        assertEquals(List.of(), new SeriousSamGame(List.of()).preflight(c, runner));
        assertTrue(runner.commands.isEmpty());
    }

    // ---- 存檔 ----

    @Test
    public void onlySaveGameIsSyncedNeverGro() {
        assertTrue(g.isSaveFile("Player0/Quick/SaveGame0000.sav"));
        assertTrue(g.isSaveFile("Player0/SaveGame0001.sav"));
        assertTrue(g.isSaveFile("Player1/LevelsVisited.txt"));
        assertFalse(g.isSaveFile("Player0/1_00c.gro"));
        assertFalse(g.isSaveFile("SE1_00.GRO"));
        assertFalse(g.isSaveFile(".DS_Store"));
        assertFalse(g.isSaveFile("Player0/.hidden"));
        assertFalse(g.isSaveFile("../Players/Player0.plr"));
        assertFalse(g.isSaveFile(""));
        assertFalse(g.isSaveFile(null));
    }

    @Test
    public void saveDirAndCloudSlotFollowVariant() throws Exception {
        Path home = tmp.newFolder("home").toPath();
        assertEquals("引擎還沒裝也有固定位置", home.resolve("engine/SamTFE/SaveGame"), g.saveDir(home, "tfe"));
        TestSupport.samEngineDir(home.resolve("engine"), "SeriousSam");
        assertEquals(home.resolve("engine/x64/SamTFE/SaveGame"), g.saveDir(home, "tfe"));
        assertEquals(home.resolve("engine/x64/SamTSE/SaveGame"), g.saveDir(home, "tse"));
        assertEquals("native-serioussam-tfe", g.cloudSlot("tfe"));
        assertEquals("native-serioussam-tse", g.cloudSlot("tse"));
        assertNull(g.cloudSlot(""));
        assertNull(g.cloudSlot("auto"));
    }

    @Test
    public void saveBundleOfSaveGameSkipsGroFiles() throws Exception {
        Path saves = tmp.newFolder("SaveGame").toPath();
        Files.createDirectories(saves.resolve("Player0/Quick"));
        Files.write(saves.resolve("Player0/Quick/SaveGame0000.sav"), "save".getBytes());
        Files.write(saves.resolve("Player0/stray.gro"), "PK".getBytes());
        byte[] zip = SaveBundle.bundle(saves, g::isSaveFile);
        Path restored = tmp.newFolder("restored").toPath();
        List<String> names = SaveBundle.restore(zip, restored, g::isSaveFile, tmp.newFolder("bk").toPath());
        assertEquals(List.of("Player0/Quick/SaveGame0000.sav"), names);
        assertFalse(Files.exists(restored.resolve("Player0/stray.gro")));
    }

    // ---- 安裝 ----

    @Test
    public void installsWindows7zAndKeepsSavesOnReinstall() throws Exception {
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(SeriousSamGame.REPO), TestSupport.fixture("serioussamclassic-1.10.7.json"));
        byte[] archive = Files.readAllBytes(TestSupport.samEngine7z(tmp.getRoot().toPath().resolve("e.7z"), "SeriousSam.exe"));
        net.files.put(BASE + SeriousSamGame.WIN64_ASSET, archive);
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, net, runner);
        Path exe = in.install(g, Net.NO_PROGRESS);
        Path engine = root.resolve("serioussam/engine");
        assertEquals(engine.resolve("x64/SamTFE/Bin/SeriousSam.exe"), exe);
        assertTrue(Files.isRegularFile(engine.resolve("x64/SamTSE/Bin/SeriousSam.exe")));
        assertEquals("1.10.7", in.installedVersion(g));
        assertFalse(runner.ran("xattr"));
        assertFalse("不用外部 7-Zip", runner.ran("7z"));

        // 玩過一陣子：有存檔、改過玩家設定
        Path save = engine.resolve("x64/SamTSE/SaveGame/Player0/Quick/SaveGame0000.sav");
        Files.createDirectories(save.getParent());
        Files.write(save, "progress".getBytes());
        Files.write(engine.resolve("x64/SamTFE/Players/Player0.plr"), "mine".getBytes());

        in.install(g, Net.NO_PROGRESS);
        assertEquals("progress", new String(Files.readAllBytes(save)));
        assertEquals("mine", new String(Files.readAllBytes(engine.resolve("x64/SamTFE/Players/Player0.plr"))));
        assertTrue(Files.isRegularFile(engine.resolve("x64/SamTFE/Bin/SeriousSam.exe")));
        assertFalse(Files.exists(root.resolve("serioussam/engine.new")));
    }

    @Test
    public void installsMacTarXzWithSystemTarChmodAndQuarantineRemoval() throws Exception {
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(SeriousSamGame.REPO), TestSupport.fixture("serioussamclassic-1.10.7.json"));
        net.files.put(BASE + SeriousSamGame.MAC_ASSET, new byte[] {(byte) 0xFD, '7', 'z', 'X', 'Z'});
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("tar", cmd -> {
            TestSupport.samEngineDir(Paths.get(cmd.get(cmd.indexOf("-C") + 1)), "SeriousSam");
            return new CommandRunner.Result(0, "");
        });
        runner.handlers.put("xattr", cmd -> new CommandRunner.Result(1, "xattr: No such xattr: com.apple.quarantine"));
        EngineInstaller in = new EngineInstaller(root, Platform.MAC_X64, net, runner);
        Path exe = in.install(g, Net.NO_PROGRESS);
        assertEquals(root.resolve("serioussam/engine/x64/SamTFE/Bin/SeriousSam"), exe);
        assertTrue(runner.ran("tar"));
        assertTrue(runner.ran("xattr"));
        assertTrue("沒有隔離標記不算錯", in.notes().isEmpty());
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) {
            assertTrue(Files.isExecutable(exe));
        }
    }

    @Test
    public void fallsBackToBuiltInTarXzWhenSystemTarFails() throws Exception {
        Path archive = tmp.getRoot().toPath().resolve(SeriousSamGame.MAC_ASSET);
        try (java.io.OutputStream f = Files.newOutputStream(archive);
             org.apache.commons.compress.compressors.xz.XZCompressorOutputStream xz =
                     new org.apache.commons.compress.compressors.xz.XZCompressorOutputStream(f);
             org.apache.commons.compress.archivers.tar.TarArchiveOutputStream tar =
                     new org.apache.commons.compress.archivers.tar.TarArchiveOutputStream(xz)) {
            for (String root : new String[] {"x64/SamTFE/", "x64/SamTSE/"}) {
                for (String[] f2 : new String[][] {{"Bin/SeriousSam", "755"}, {"Bin/libEngine.dylib", "644"},
                        {"SE1_10b.gro", "644"}}) {
                    byte[] b = "x".getBytes();
                    org.apache.commons.compress.archivers.tar.TarArchiveEntry e =
                            new org.apache.commons.compress.archivers.tar.TarArchiveEntry(root + f2[0]);
                    e.setSize(b.length);
                    e.setMode(Integer.parseInt(f2[1], 8));
                    tar.putArchiveEntry(e);
                    tar.write(b);
                    tar.closeArchiveEntry();
                }
            }
            org.apache.commons.compress.archivers.tar.TarArchiveEntry link =
                    new org.apache.commons.compress.archivers.tar.TarArchiveEntry("x64/evil",
                            org.apache.commons.compress.archivers.tar.TarConstants.LF_SYMLINK);
            link.setLinkName("/etc/passwd");
            tar.putArchiveEntry(link);
            tar.closeArchiveEntry();
        }
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("tar", cmd -> new CommandRunner.Result(2, "tar: xz: Cannot exec: No such file or directory"));
        EngineInstaller in = new EngineInstaller(root, Platform.MAC_X64, new TestSupport.FakeNet(), runner);
        Path exe = in.installArchive(g, archive, "匯入", archive.getFileName().toString());
        assertEquals(root.resolve("serioussam/engine/x64/SamTFE/Bin/SeriousSam"), exe);
        assertTrue(Files.isRegularFile(root.resolve("serioussam/engine/x64/SamTSE/Bin/libEngine.dylib")));
        assertFalse("捷徑不解", Files.exists(root.resolve("serioussam/engine/x64/evil"), java.nio.file.LinkOption.NOFOLLOW_LINKS));
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) {
            assertTrue(Files.isExecutable(exe));
        }
    }

    @Test
    public void engineNeedsBothGames() throws Exception {
        Path engine = tmp.newFolder("engine").toPath();
        Files.createDirectories(engine.resolve("SamTFE/Bin"));
        Files.write(engine.resolve("SamTFE/Bin/SeriousSam"), new byte[] {1});
        assertNull("只有 TFE 不算裝好", g.findExecutable(engine, Platform.MAC_X64));
        Files.createDirectories(engine.resolve("SamTSE/Bin"));
        Files.write(engine.resolve("SamTSE/Bin/SeriousSam"), new byte[] {1});
        assertEquals(engine.resolve("SamTFE/Bin/SeriousSam"), g.findExecutable(engine, Platform.MAC_X64));
        assertNull("Windows 要 .exe", g.findExecutable(engine, Platform.WINDOWS_X64));
    }

    @Test
    public void un7zBlocksPathTraversal() throws Exception {
        Path bad = tmp.getRoot().toPath().resolve("bad.7z");
        try (org.apache.commons.compress.archivers.sevenz.SevenZOutputFile out =
                     new org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(bad.toFile())) {
            org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry e =
                    new org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry();
            e.setName("../evil.txt");
            out.putArchiveEntry(e);
            out.write("x".getBytes());
            out.closeArchiveEntry();
        }
        Path dest = tmp.newFolder("dest").toPath();
        try {
            Archives.un7z(bad, dest);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("不合法"));
        }
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("evil.txt")));
    }
}
