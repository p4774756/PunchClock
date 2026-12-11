package com.example.plugin.diablo1;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 引擎下載安裝：Windows ZIP、macOS DMG（hdiutil／ditto／xattr 用假指令驗證）、失敗不弄壞舊引擎。 */
public class EngineInstallerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final DevilutionXGame g = new DevilutionXGame();

    @Test
    public void defaultRootSitsNextToPluginsData() {
        Path home = tmp.getRoot().toPath().toAbsolutePath().resolve(".punchclock");
        Path data = home.resolve("plugins-data").resolve("diablo1");
        assertEquals(home.resolve("classic-games"), EngineInstaller.defaultRoot(data));
        assertEquals(Paths.get(System.getProperty("user.home"), ".punchclock", "classic-games"),
                EngineInstaller.defaultRoot(Paths.get("/tmp/other")));
    }

    @Test
    public void installsWindowsZipFromLatestRelease() throws Exception {
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(DevilutionXGame.REPO), TestSupport.fixture("devilutionx-1.5.5.json"));
        net.files.put("https://github.com/diasurgical/DevilutionX/releases/download/1.5.5/devilutionx-windows-x86_64.zip",
                TestSupport.devilutionxWindowsZip());
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, net, runner);
        assertEquals(null, in.executable(g));
        Path exe = in.install(g, Net.NO_PROGRESS);
        assertEquals(root.resolve("devilutionx/engine/devilutionx.exe"), exe);
        assertTrue("拿掉最上層 devilutionx/", Files.isRegularFile(root.resolve("devilutionx/engine/SDL2.dll")));
        assertEquals("1.5.5", in.installedVersion(g));
        assertEquals(exe, in.executable(g));
        assertFalse("Windows 不跑 xattr", runner.ran("xattr"));
        assertFalse("下載暫存已清掉", Files.exists(root.resolve("devilutionx/.downloads/devilutionx-windows-x86_64.zip")));
        assertFalse(Files.exists(root.resolve("devilutionx/engine.new")));
    }

    @Test
    public void installsMacDmgWithHdiutilDittoAndRemovesQuarantine() throws Exception {
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(DevilutionXGame.REPO), TestSupport.fixture("devilutionx-1.5.5.json"));
        net.files.put("https://github.com/diasurgical/DevilutionX/releases/download/1.5.5/devilutionx-macOS-universal.dmg",
                new byte[] {1, 2, 3});
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("hdiutil", cmd -> {
            if (cmd.get(1).equals("attach")) {
                Path mount = Paths.get(cmd.get(cmd.indexOf("-mountpoint") + 1));
                // 跟官方 Universal DMG 一樣：devilutionX.app（大寫 X）＋ Applications 捷徑資料夾
                Path bin = mount.resolve("devilutionX.app/Contents/MacOS/devilutionX");
                Files.createDirectories(bin.getParent());
                Files.write(bin, new byte[] {7});
                Files.createDirectories(mount.resolve("devilutionX.app/Contents/Resources"));
                Files.write(mount.resolve("devilutionX.app/Contents/Resources/devilutionx.mpq"), new byte[] {8});
                Files.createDirectories(mount.resolve("Applications"));
            } else if (cmd.get(1).equals("detach")) {
                Archives.deleteTree(Paths.get(cmd.get(2)).resolve("devilutionX.app"));
                Archives.deleteTree(Paths.get(cmd.get(2)).resolve("Applications"));
            }
            return new CommandRunner.Result(0, "");
        });
        runner.handlers.put("ditto", cmd -> {
            copyTree(Paths.get(cmd.get(1)), Paths.get(cmd.get(2)));
            return new CommandRunner.Result(0, "");
        });
        runner.handlers.put("xattr", cmd -> new CommandRunner.Result(1, "xattr: No such xattr: com.apple.quarantine"));
        EngineInstaller in = new EngineInstaller(root, Platform.MAC_X64, net, runner);
        Path exe = in.install(g, Net.NO_PROGRESS);
        assertEquals(root.resolve("devilutionx/engine/devilutionX.app/Contents/MacOS/devilutionX"), exe);
        assertTrue(Files.isRegularFile(root.resolve("devilutionx/engine/devilutionX.app/Contents/Resources/devilutionx.mpq")));
        assertFalse("不複製 Applications 捷徑", Files.exists(root.resolve("devilutionx/engine/Applications")));
        List<String> attach = runner.commands.get(0);
        assertEquals(List.of("hdiutil", "attach", "-nobrowse", "-readonly", "-noautoopen"), attach.subList(0, 5));
        assertTrue(runner.ran("ditto"));
        boolean detached = false;
        boolean xattr = false;
        for (List<String> c : runner.commands) {
            detached |= c.get(0).equals("hdiutil") && c.get(1).equals("detach");
            if (c.get(0).equals("xattr")) {
                xattr = true;
                assertEquals(List.of("xattr", "-dr", "com.apple.quarantine"), c.subList(0, 3));
            }
        }
        assertTrue("一定要卸載 DMG", detached);
        assertTrue(xattr);
        assertTrue("沒有隔離標記不算問題", in.notes().isEmpty());
        try {
            assertTrue(Files.getPosixFilePermissions(exe).contains(PosixFilePermission.OWNER_EXECUTE));
        } catch (UnsupportedOperationException ignored) {
            // Windows 檔案系統
        }
    }

    @Test
    public void dmgIsDetachedEvenWhenNoAppInside() throws Exception {
        Path root = tmp.newFolder("cg").toPath();
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        EngineInstaller in = new EngineInstaller(root, Platform.MAC_X64, new TestSupport.FakeNet(), runner);
        Path dmg = tmp.newFile("x.dmg").toPath();
        try {
            in.installArchive(g, dmg, "1", "x.dmg");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("找不到應用程式"));
        }
        assertEquals("detach", runner.commands.get(runner.commands.size() - 1).get(1));
        assertFalse(Files.exists(root.resolve("devilutionx/engine.new")));
    }

    @Test
    public void failedInstallKeepsOldEngine() throws Exception {
        Path root = tmp.newFolder("cg").toPath();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, new TestSupport.FakeNet(),
                new TestSupport.FakeRunner());
        Path good = tmp.newFile("good.zip").toPath();
        Files.write(good, TestSupport.devilutionxWindowsZip());
        Path exe = in.installArchive(g, good, "1.5.5", "good.zip");
        Path bad = tmp.newFile("bad.zip").toPath();
        Files.write(bad, TestSupport.zip(new String[] {"readme.txt"}, new byte[][] {"x".getBytes()}));
        try {
            in.installArchive(g, bad, "9.9.9", "bad.zip");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("找不到"));
        }
        assertTrue(Files.isRegularFile(exe));
        assertEquals("1.5.5", in.installedVersion(g));
        try {
            in.installArchive(g, tmp.newFile("x.rar").toPath(), "1", "x.rar");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("不支援"));
        }
    }

    @Test
    public void zipSlipIsRejected() throws Exception {
        Path root = tmp.newFolder("cg").toPath();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, new TestSupport.FakeNet(),
                new TestSupport.FakeRunner());
        Path evil = tmp.newFile("evil.zip").toPath();
        Files.write(evil, TestSupport.zip(new String[] {"../../evil.exe", "devilutionx.exe"},
                new byte[][] {"x".getBytes(), "y".getBytes()}));
        try {
            in.installArchive(g, evil, "1", "evil.zip");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("不合法"));
        }
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("evil.exe")));
    }

    // ---- #1736 取消下載 ----

    private static final String WIN_URL =
            "https://github.com/diasurgical/DevilutionX/releases/download/1.5.5/devilutionx-windows-x86_64.zip";

    @Test
    public void cancelDuringEngineDownloadCleansTempFilesAndKeepsOldEngine() throws Exception {
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(DevilutionXGame.REPO), TestSupport.fixture("devilutionx-1.5.5.json"));
        net.files.put(WIN_URL, TestSupport.devilutionxWindowsZip());
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, net, new TestSupport.FakeRunner());
        Path old = in.install(g, Net.NO_PROGRESS);
        Files.write(root.resolve("devilutionx/engine/keep.txt"), "old".getBytes());

        DownloadCancel cancel = new DownloadCancel();
        net.hooks.put(WIN_URL, (target, c) -> {
            Files.createDirectories(target.getParent());
            Files.write(target, new byte[] {1, 2, 3}); // 下載到一半
            Files.write(target.resolveSibling(target.getFileName() + ".part"), new byte[] {1});
            c.cancel(); // 使用者按下「取消下載」
            c.check();
        });
        try {
            in.install(g, Net.NO_PROGRESS, cancel);
            fail("應該被取消");
        } catch (DownloadCancel.Cancelled expected) {
            assertTrue(DownloadCancel.isCancel(expected));
        }
        assertFalse("暫存壓縮檔已刪", Files.exists(root.resolve("devilutionx/.downloads/devilutionx-windows-x86_64.zip")));
        assertFalse("暫存 .part 已刪",
                Files.exists(root.resolve("devilutionx/.downloads/devilutionx-windows-x86_64.zip.part")));
        assertFalse("空的 .downloads 也清掉", Files.exists(root.resolve("devilutionx/.downloads")));
        assertFalse(Files.exists(root.resolve("devilutionx/engine.new")));
        assertEquals("舊引擎照常可用", old, in.executable(g));
        assertTrue(Files.isRegularFile(root.resolve("devilutionx/engine/keep.txt")));
    }

    @Test
    public void alreadyCancelledNeverTouchesTheNetwork() throws Exception {
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, net, new TestSupport.FakeRunner());
        DownloadCancel cancel = new DownloadCancel();
        cancel.cancel();
        try {
            in.install(g, Net.NO_PROGRESS, cancel);
            fail();
        } catch (DownloadCancel.Cancelled expected) {
            assertTrue(net.requested.isEmpty());
        }
    }

    @Test
    public void onlyZipAndDmgAreAccepted() throws Exception {
        Path root = tmp.newFolder("cg").toPath();
        EngineInstaller in = new EngineInstaller(root, Platform.MAC_X64, new TestSupport.FakeNet(),
                new TestSupport.FakeRunner());
        try {
            in.installArchive(g, tmp.newFile("engine.tar.xz").toPath(), "匯入", "engine.tar.xz");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("不支援的檔案格式"));
        }
        EngineInstaller win = new EngineInstaller(root, Platform.WINDOWS_X64, new TestSupport.FakeNet(),
                new TestSupport.FakeRunner());
        try {
            win.installArchive(g, tmp.newFile("devilutionx.dmg").toPath(), "匯入", "devilutionx.dmg");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("DMG 只能在 macOS"));
        }
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (java.util.stream.Stream<Path> s = Files.walk(from)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Path t = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(t);
                } else {
                    Files.createDirectories(t.getParent());
                    Files.copy(p, t);
                }
            }
        }
    }
}
