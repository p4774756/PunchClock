package com.example.plugin.classicgames;

import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 《小朋友齊打交 2》（OpenLF2）：發行檔對應、原版安裝檔檢查、啟動參數、雲端存檔路徑、各平台安裝方式。 */
public class OpenLF2GameTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final OpenLF2Game g = new OpenLF2Game();

    /** 做一個指定大小的假安裝檔（稀疏檔，不佔空間）。 */
    static Path installer(Path file, long size) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "rw")) {
            f.setLength(size);
        }
        return file;
    }

    @Test
    public void registeredAfterDiabloAndSeriousSam() {
        List<NativeGameDescriptor> all = GameRegistry.all();
        assertEquals(3, all.size());
        assertEquals(OpenLF2Game.ID, all.get(2).id());
        assertTrue(GameRegistry.byId("lf2") instanceof OpenLF2Game);
        assertEquals("小朋友齊打交 2", g.title());
        assertEquals(12345, g.networkPort());
        assertFalse(g.hasWindowOptions());
        assertEquals("native-openlf2", g.cloudSlot());
    }

    @Test
    public void picksTheRightV120AssetForEachPlatform() throws Exception {
        GithubReleases.Release r = GithubReleases.parse(TestSupport.fixture("openlf2-1.2.0.json"));
        assertEquals("v1.2.0", r.tag);
        Map<Platform, String> want = Map.of(
                Platform.MAC_X64, "OpenLF2-macos-x64.app.zip",
                Platform.MAC_ARM64, "OpenLF2-macos-arm64.app.zip",
                Platform.WINDOWS_X64, "OpenLF2-Windows-x64.exe",
                Platform.WINDOWS_X86, "OpenLF2-Windows-x86.exe",
                Platform.LINUX_X64, "OpenLF2-x86_64.AppImage");
        for (Map.Entry<Platform, String> e : want.entrySet()) {
            ReleaseAsset a = GithubReleases.pickAsset(r.assets, g.assetPatterns(e.getKey()));
            assertNotNull(e.getKey().toString(), a);
            assertEquals(e.getValue(), a.name);
            assertEquals("https://github.com/OpenLF2/OpenLF2/releases/download/v1.2.0/" + e.getValue(), a.url);
            assertEquals("API 被擋時的固定檔名一致", e.getValue(), g.fallbackAssetName(e.getKey()));
        }
        assertTrue(g.assetPatterns(Platform.OTHER).isEmpty());
        assertNull(g.fallbackAssetName(Platform.OTHER));

        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(OpenLF2Game.REPO), TestSupport.fixture("openlf2-1.2.0.json"));
        GithubReleases.Pick p = GithubReleases.resolve(g, Platform.MAC_X64, net);
        assertEquals("v1.2.0", p.tag);
        assertEquals("OpenLF2-macos-x64.app.zip", p.asset.name);
        GithubReleases.Pick f = GithubReleases.resolve(g, Platform.WINDOWS_X64, new TestSupport.FakeNet());
        assertEquals("https://github.com/OpenLF2/OpenLF2/releases/latest/download/OpenLF2-Windows-x64.exe", f.asset.url);
    }

    @Test
    public void acceptsBothOriginalInstallersByNameAndSize() throws Exception {
        Path dir = tmp.newFolder("lf2").toPath();
        Path main = installer(dir.resolve("LF2_v2.0a.exe"), OpenLF2Game.INSTALLER_SIZE);
        Path alt = installer(tmp.newFolder("alt").toPath().resolve("LF2_V20A_SETUP.EXE"), OpenLF2Game.ALT_INSTALLER_SIZE);
        DataCheck ok = g.checkData(main);
        assertTrue(ok.toString(), ok.ok);
        assertEquals(OpenLF2Game.VARIANT_ORIGINAL, ok.variant);
        assertTrue("大小寫不同也接受", g.checkData(alt).ok);

        assertFalse(g.checkData(null).ok);
        assertEquals(g.dataEmptyText(), g.checkData(null).message);
        assertTrue(g.checkData(dir.resolve("missing.exe")).message.startsWith("找不到安裝檔"));
        Path wrongName = installer(dir.resolve("lf2.exe"), OpenLF2Game.INSTALLER_SIZE);
        assertTrue(g.checkData(wrongName).message.contains("不用解壓縮"));
        Path partial = installer(tmp.newFolder("p").toPath().resolve("LF2_v2.0a.exe"), 1234);
        DataCheck bad = g.checkData(partial);
        assertFalse(bad.ok);
        assertTrue(bad.message, bad.message.contains("大小不對") && bad.message.contains("29586263"));
    }

    @Test
    public void findsInstallerInAFolderPreferringMainName() throws Exception {
        Path dir = tmp.newFolder("downloads").toPath();
        assertNull(OpenLF2Game.findInstaller(dir));
        installer(dir.resolve("lf2_v20a_Setup.exe"), OpenLF2Game.ALT_INSTALLER_SIZE);
        assertEquals("lf2_v20a_Setup.exe", OpenLF2Game.findInstaller(dir).getFileName().toString());
        installer(dir.resolve("LF2_v2.0a.exe"), OpenLF2Game.INSTALLER_SIZE);
        assertEquals("LF2_v2.0a.exe", OpenLF2Game.findInstaller(dir).getFileName().toString());
        assertNull(OpenLF2Game.findInstaller(null));
    }

    @Test
    public void freeInstallerDownloadIsVerified() {
        FreeData f = g.freeData();
        assertEquals("LF2_v2.0a.exe", f.fileName);
        assertEquals(29_586_263L, f.size);
        assertEquals("540c485547e234b0d09595f54d067aafd7176092c308aca61868f3cbc03030e1", f.sha256);
        assertEquals("下載免費原版安裝檔", f.buttonText);
        assertTrue(f.urls.get(0).startsWith("https://lf2.net/"));
        assertEquals("舊遊戲沿用原本的按鈕文字", "下載免費試玩版資料", new DevilutionXGame().freeData().buttonText);
    }

    @Test
    public void commandUsesConfigDirInstallerAndCustomPortOnlyWhenChanged() throws Exception {
        Path home = tmp.newFolder("openlf2").toPath();
        Path exe = home.resolve("engine/openlf2.app/Contents/MacOS/openlf2");
        Path data = installer(home.resolve("data/LF2_v2.0a.exe"), OpenLF2Game.INSTALLER_SIZE);
        DataCheck c = g.checkData(data);
        LaunchContext def = new LaunchContext(Platform.MAC_X64, exe, home, data, c, true, true, 12345);
        assertEquals(List.of(exe.toString(), "--config-dir", home.resolve("config").toString(),
                "--installer", data.toAbsolutePath().toString()), g.command(def));
        LaunchContext custom = new LaunchContext(Platform.MAC_X64, exe, home, data, c, true, true, 23456);
        List<String> cmd = g.command(custom);
        assertEquals(List.of("--port", "23456"), cmd.subList(cmd.size() - 2, cmd.size()));
        g.prepare(def);
        assertTrue(Files.isDirectory(home.resolve("config/recording")));
    }

    @Test
    public void cloudSavesOnlyConfigAndRecordings() throws Exception {
        Path home = tmp.newFolder("openlf2").toPath();
        Path cfg = g.saveDir(home);
        assertEquals(home.resolve("config"), cfg);
        assertEquals(cfg, g.saveDir(home, OpenLF2Game.VARIANT_ORIGINAL));
        assertTrue(g.isSaveFile("config.json"));
        assertTrue(g.isSaveFile("recording/2026-12-11 match.lfr"));
        assertTrue(g.isSaveFile("recording/A.LFR"));
        assertFalse(g.isSaveFile("config.json.tmp"));
        assertFalse(g.isSaveFile("LF2_v2.0a.exe"));
        assertFalse(g.isSaveFile("recording/sub/x.lfr"));
        assertFalse(g.isSaveFile("recording/.hidden.lfr"));
        assertFalse(g.isSaveFile("recording/notes.txt"));
        assertFalse(g.isSaveFile(null));

        Files.createDirectories(cfg.resolve("recording"));
        Files.write(cfg.resolve("config.json"), "{\"controls\":{}}".getBytes(StandardCharsets.UTF_8));
        Files.write(cfg.resolve("recording/r1.lfr"), new byte[] {1, 2, 3});
        Files.write(cfg.resolve("recording/readme.txt"), new byte[] {9});
        installer(cfg.resolve("LF2_v2.0a.exe"), 4096); // 就算安裝檔放在這裡也不上傳
        byte[] zip = SaveBundle.bundle(cfg, g::isSaveFile);
        assertEquals(List.of("config.json", "recording/r1.lfr"), SlotInfo.zipNames(zip, g::isSaveFile));

        Path other = tmp.newFolder("other").toPath().resolve("config");
        List<String> restored = SaveBundle.restore(zip, other, g::isSaveFile, tmp.newFolder("bk").toPath());
        assertEquals(2, restored.size());
        assertTrue(Files.isRegularFile(other.resolve("recording/r1.lfr")));
    }

    @Test
    public void macOs12IsFlaggedBecauseOfficialBuildNeedsMacOs13() throws Exception {
        assertNotNull(g.platformNote(Platform.MAC_X64, "12.7.6"));
        assertTrue(g.platformNote(Platform.MAC_X64, "12.7.6").contains("macOS 13 以上"));
        assertTrue(g.platformNote(Platform.MAC_X64, "12.7.6").contains("12.7.6"));
        assertNotNull("Java 舊相容模式回報 10.16", g.platformNote(Platform.MAC_X64, "10.16"));
        assertNull(g.platformNote(Platform.MAC_X64, "13.0"));
        assertNull(g.platformNote(Platform.MAC_ARM64, "15.2"));
        assertNull("看不懂版本號就不擋", g.platformNote(Platform.MAC_X64, "?"));
        assertNull(g.platformNote(Platform.WINDOWS_X64, "10.0"));

        Path home = tmp.newFolder("h").toPath();
        LaunchContext ctx = new LaunchContext(Platform.MAC_X64, home.resolve("x"), home, home.resolve("d"),
                DataCheck.ok("original", ""), true, true, 12345);
        TestSupport.FakeRunner old = new TestSupport.FakeRunner();
        old.handlers.put("sw_vers", cmd -> new CommandRunner.Result(0, "12.7.6\n"));
        List<String> problems = g.preflight(ctx, old);
        assertEquals(1, problems.size());
        assertEquals("OpenLF2 官方 macOS 版需要 macOS 13 以上（這台是 12.7.6），請改在 Windows 或 macOS 13 以上的電腦玩",
                problems.get(0));
        TestSupport.FakeRunner ok = new TestSupport.FakeRunner();
        ok.handlers.put("sw_vers", cmd -> new CommandRunner.Result(0, "14.5\n"));
        assertTrue(g.preflight(ctx, ok).isEmpty());
        LaunchContext win = new LaunchContext(Platform.WINDOWS_X64, home.resolve("x"), home, home.resolve("d"),
                DataCheck.ok("original", ""), true, true, 12345);
        assertTrue(g.preflight(win, old).isEmpty());
        assertFalse("Windows 不跑 sw_vers", old.commands.size() > 1);
    }

    // ---- 安裝 ----

    /** 做一個像官方 OpenLF2-macos-x64.app.zip 的 ZIP：最上層 openlf2.app、Frameworks 裡有符號連結。 */
    static byte[] macAppZip(Path tmpFile) throws IOException {
        try (ZipArchiveOutputStream z = new ZipArchiveOutputStream(tmpFile.toFile())) {
            dir(z, "openlf2.app/");
            dir(z, "openlf2.app/Contents/");
            dir(z, "openlf2.app/Contents/MacOS/");
            dir(z, "openlf2.app/Contents/Frameworks/");
            file(z, "openlf2.app/Contents/MacOS/openlf2", "MACHO", 0755);
            file(z, "openlf2.app/Contents/Frameworks/libSDL3_ttf.0.2.2.dylib", "DYLIB", 0755);
            file(z, "openlf2.app/Contents/Info.plist", "<plist/>", 0644);
            link(z, "openlf2.app/Contents/Frameworks/libSDL3_ttf.0.dylib", "libSDL3_ttf.0.2.2.dylib");
            link(z, "openlf2.app/Contents/Frameworks/libSDL3_ttf.dylib", "libSDL3_ttf.0.dylib");
        }
        return Files.readAllBytes(tmpFile);
    }

    private static void dir(ZipArchiveOutputStream z, String name) throws IOException {
        ZipArchiveEntry e = new ZipArchiveEntry(name);
        e.setUnixMode(UnixStat.DIR_FLAG | 0755);
        z.putArchiveEntry(e);
        z.closeArchiveEntry();
    }

    private static void file(ZipArchiveOutputStream z, String name, String content, int mode) throws IOException {
        ZipArchiveEntry e = new ZipArchiveEntry(name);
        e.setUnixMode(UnixStat.FILE_FLAG | mode);
        z.putArchiveEntry(e);
        z.write(content.getBytes(StandardCharsets.UTF_8));
        z.closeArchiveEntry();
    }

    private static void link(ZipArchiveOutputStream z, String name, String target) throws IOException {
        ZipArchiveEntry e = new ZipArchiveEntry(name);
        e.setUnixMode(UnixStat.LINK_FLAG | 0777);
        z.putArchiveEntry(e);
        z.write(target.getBytes(StandardCharsets.UTF_8));
        z.closeArchiveEntry();
    }

    @Test
    public void macAppZipKeepsBundleAndSymlinksWhenDittoIsMissing() throws Exception {
        Path zip = tmp.getRoot().toPath().resolve("OpenLF2-macos-x64.app.zip");
        macAppZip(zip);
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("ditto", cmd -> new CommandRunner.Result(127, "ditto: not found"));
        Path root = tmp.newFolder("classic-games").toPath();
        EngineInstaller inst = new EngineInstaller(root, Platform.MAC_X64, new TestSupport.FakeNet(), runner);
        Path exe = inst.installArchive(g, zip, "v1.2.0", zip.getFileName().toString());
        assertEquals(root.resolve("openlf2/engine/openlf2.app/Contents/MacOS/openlf2"), exe);
        assertTrue(Files.isExecutable(exe));
        Path fw = exe.getParent().getParent().resolve("Frameworks");
        assertTrue(Files.isSymbolicLink(fw.resolve("libSDL3_ttf.0.dylib")));
        assertEquals("DYLIB", new String(Files.readAllBytes(fw.resolve("libSDL3_ttf.dylib")), StandardCharsets.UTF_8));
        assertTrue("先試系統 ditto", runner.ran("ditto"));
        assertTrue("解除隔離標記", runner.ran("xattr"));
        assertEquals("v1.2.0", inst.installedVersion(g));
        assertEquals(exe, inst.executable(g));
    }

    @Test
    public void unzipKeepLinksRejectsLinksEscapingTheFolder() throws Exception {
        Path zip = tmp.getRoot().toPath().resolve("evil.zip");
        try (ZipArchiveOutputStream z = new ZipArchiveOutputStream(zip.toFile())) {
            link(z, "a.app/Contents/x.dylib", "../../../../etc/passwd");
        }
        try {
            Archives.unzipKeepLinks(zip, tmp.newFolder("out").toPath());
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("連結不合法"));
        }
    }

    @Test
    public void windowsInnoInstallerRunsSilentlyIntoPluginFolder() throws Exception {
        Path exe = tmp.getRoot().toPath().resolve("OpenLF2-Windows-x64.exe");
        Files.write(exe, new byte[] {'M', 'Z'});
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put(exe.toString(), cmd -> {
            String dirArg = cmd.stream().filter(a -> a.startsWith("/DIR=")).findFirst().orElseThrow();
            Path dir = Paths.get(dirArg.substring(5));
            Files.createDirectories(dir.resolve("scripts"));
            Files.write(dir.resolve("openlf2.exe"), new byte[] {1});
            return new CommandRunner.Result(0, "");
        });
        Path root = tmp.newFolder("classic-games").toPath();
        EngineInstaller inst = new EngineInstaller(root, Platform.WINDOWS_X64, new TestSupport.FakeNet(), runner);
        Path installed = inst.installArchive(g, exe, "v1.2.0", exe.getFileName().toString());
        assertEquals(root.resolve("openlf2/engine/openlf2.exe"), installed);
        List<String> cmd = runner.commands.get(0);
        assertTrue(cmd.containsAll(List.of("/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CURRENTUSER",
                "/MERGETASKS=!desktopicon,!associate,!downloadlf2")));
        assertTrue("不自動開遊戲（Inno 的 postinstall 在靜默模式略過）", cmd.contains("/VERYSILENT"));

        TestSupport.FakeRunner failing = new TestSupport.FakeRunner();
        failing.handlers.put(exe.toString(), c -> new CommandRunner.Result(5, "access denied"));
        EngineInstaller bad = new EngineInstaller(tmp.newFolder("r2").toPath(), Platform.WINDOWS_X64,
                new TestSupport.FakeNet(), failing);
        try {
            bad.installArchive(g, exe, "v1.2.0", "x");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("結束碼 5") && e.getMessage().contains("access denied"));
        }
        EngineInstaller mac = new EngineInstaller(tmp.newFolder("r3").toPath(), Platform.MAC_X64,
                new TestSupport.FakeNet(), runner);
        try {
            mac.installArchive(g, exe, "v1.2.0", "x");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("只能在 Windows"));
        }
    }

    @Test
    public void linuxAppImageIsCopiedAndMadeExecutable() throws Exception {
        Path app = tmp.getRoot().toPath().resolve("OpenLF2-x86_64.AppImage");
        Files.write(app, new byte[] {0x7f, 'E', 'L', 'F'});
        Path root = tmp.newFolder("classic-games").toPath();
        EngineInstaller inst = new EngineInstaller(root, Platform.LINUX_X64, new TestSupport.FakeNet(),
                new TestSupport.FakeRunner());
        Path exe = inst.installArchive(g, app, "v1.2.0", "OpenLF2-x86_64.AppImage");
        assertEquals("OpenLF2-x86_64.AppImage", exe.getFileName().toString());
        assertTrue(Files.isExecutable(exe));
    }

    @Test
    public void downloadInstallsFromReleaseApi() throws Exception {
        Path zipFile = tmp.getRoot().toPath().resolve("built.zip");
        byte[] zip = macAppZip(zipFile);
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(OpenLF2Game.REPO), TestSupport.fixture("openlf2-1.2.0.json"));
        net.files.put("https://github.com/OpenLF2/OpenLF2/releases/download/v1.2.0/OpenLF2-macos-arm64.app.zip", zip);
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("ditto", cmd -> new CommandRunner.Result(1, "no"));
        EngineInstaller inst = new EngineInstaller(tmp.newFolder("cg").toPath(), Platform.MAC_ARM64, net, runner);
        Path exe = inst.install(g, (d, t) -> { });
        assertEquals("openlf2", exe.getFileName().toString());
        assertEquals("v1.2.0", inst.installedVersion(g));
    }
}
