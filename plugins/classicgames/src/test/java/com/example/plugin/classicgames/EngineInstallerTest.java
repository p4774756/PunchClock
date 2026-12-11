package com.example.plugin.classicgames;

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

/**
 * 引擎下載安裝：ZIP 拿掉最上層資料夾、tar 用系統 tar、失敗不弄壞舊引擎、擋 ../，以及 #1724 取消下載：
 * 中斷後不留下載暫存、不裝半套引擎、舊引擎照常可用。
 */
public class EngineInstallerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final TestSupport.TestGame g = new TestSupport.TestGame();

    private static final String WIN_URL = TestSupport.TestGame.BASE + "testgame-windows-x64.zip";

    private TestSupport.FakeNet windowsRelease() throws IOException {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(TestSupport.TestGame.REPO), TestSupport.testGameRelease());
        net.files.put(WIN_URL, TestSupport.testGameWindowsZip());
        return net;
    }

    @Test
    public void defaultRootSitsNextToPluginsData() {
        Path home = tmp.getRoot().toPath().toAbsolutePath().resolve(".punchclock");
        Path data = home.resolve("plugins-data").resolve("classicgames");
        assertEquals(home.resolve("classic-games"), EngineInstaller.defaultRoot(data));
        assertEquals(Paths.get(System.getProperty("user.home"), ".punchclock", "classic-games"),
                EngineInstaller.defaultRoot(Paths.get("/tmp/other")));
    }

    @Test
    public void installsWindowsZipFromLatestRelease() throws Exception {
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeNet net = windowsRelease();
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, net, runner);
        assertEquals(null, in.executable(g));
        Path exe = in.install(g, Net.NO_PROGRESS);
        assertEquals(root.resolve("testgame/engine/testgame.exe"), exe);
        assertTrue("拿掉最上層 testgame/", Files.isRegularFile(root.resolve("testgame/engine/SDL2.dll")));
        assertEquals("1.0.0", in.installedVersion(g));
        assertEquals(exe, in.executable(g));
        assertFalse("Windows 不跑 xattr", runner.ran("xattr"));
        assertFalse("下載暫存已清掉", Files.exists(root.resolve("testgame/.downloads")));
        assertFalse(Files.exists(root.resolve("testgame/engine.new")));
    }

    @Test
    public void cancelMidDownloadDeletesPartialFilesAndKeepsOldEngine() throws Exception {
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeNet net = windowsRelease();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, net, new TestSupport.FakeRunner());
        Path old = in.install(g, Net.NO_PROGRESS);

        CancelToken token = new CancelToken();
        net.duringDownload = token::cancel;
        net.partials.clear();
        try {
            in.install(g, Net.NO_PROGRESS, token);
            fail("取消後要丟例外");
        } catch (CancelToken.Cancelled expected) {
            assertEquals("已取消下載", expected.getMessage());
        }
        assertEquals(1, net.partials.size());
        assertFalse("下載到一半的暫存檔已刪", Files.exists(net.partials.get(0)));
        assertFalse("下載資料夾不留半成品", Files.exists(root.resolve("testgame/.downloads")));
        assertFalse(Files.exists(root.resolve("testgame/engine.new")));
        assertTrue("舊引擎照常可用", Files.isRegularFile(old));
        assertEquals("1.0.0", in.installedVersion(g));
    }

    @Test
    public void alreadyCancelledNeverTouchesTheNetwork() throws Exception {
        Path root = tmp.newFolder("classic-games").toPath();
        TestSupport.FakeNet net = windowsRelease();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, net, new TestSupport.FakeRunner());
        CancelToken token = new CancelToken();
        token.cancel();
        try {
            in.install(g, Net.NO_PROGRESS, token);
            fail();
        } catch (CancelToken.Cancelled expected) {
            // 預期
        }
        assertTrue(net.requested.isEmpty());
        assertFalse(Files.exists(root.resolve("testgame")));
    }

    @Test
    public void cancelDuringApiCallDoesNotTryFallbackUrl() throws Exception {
        CancelToken token = new CancelToken();
        TestSupport.FakeNet net = new TestSupport.FakeNet() {
            @Override
            public String text(String url) throws IOException {
                requested.add(url);
                token.cancel(); // 等 API 時使用者按了取消，API 剛好也失敗
                throw new IOException("HTTP 403");
            }
        };
        net.files.put(GithubReleases.latestDownloadUrl(TestSupport.TestGame.REPO, "testgame-windows-x64.zip"),
                TestSupport.testGameWindowsZip());
        try {
            GithubReleases.resolve(g, Platform.WINDOWS_X64, net, token);
            fail();
        } catch (CancelToken.Cancelled expected) {
            // 預期
        }
        assertEquals("只問過 API，沒有改試備援網址",
                List.of(GithubReleases.latestApiUrl(TestSupport.TestGame.REPO)), net.requested);

        // 沒取消時 API 失敗才改用備援網址
        TestSupport.FakeNet blocked = new TestSupport.FakeNet();
        GithubReleases.Pick f = GithubReleases.resolve(g, Platform.WINDOWS_X64, blocked, new CancelToken());
        assertEquals("latest", f.tag);
        assertEquals(GithubReleases.latestDownloadUrl(TestSupport.TestGame.REPO, "testgame-windows-x64.zip"),
                f.asset.url);
    }

    @Test
    public void failedInstallKeepsOldEngine() throws Exception {
        Path root = tmp.newFolder("cg").toPath();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, new TestSupport.FakeNet(),
                new TestSupport.FakeRunner());
        Path good = tmp.newFile("good.zip").toPath();
        Files.write(good, TestSupport.testGameWindowsZip());
        Path exe = in.installArchive(g, good, "1.0.0", "good.zip");
        Path bad = tmp.newFile("bad.zip").toPath();
        Files.write(bad, TestSupport.zip(new String[] {"readme.txt"}, new byte[][] {"x".getBytes()}));
        try {
            in.installArchive(g, bad, "9.9.9", "bad.zip");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("找不到"));
        }
        assertTrue(Files.isRegularFile(exe));
        assertEquals("1.0.0", in.installedVersion(g));
        for (String unsupported : new String[] {"x.rar", "x.dmg", "x.exe"}) {
            try {
                in.installArchive(g, tmp.newFile(unsupported).toPath(), "1", unsupported);
                fail(unsupported);
            } catch (IOException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("不支援"));
            }
        }
    }

    @Test
    public void zipSlipIsRejected() throws Exception {
        Path root = tmp.newFolder("cg").toPath();
        EngineInstaller in = new EngineInstaller(root, Platform.WINDOWS_X64, new TestSupport.FakeNet(),
                new TestSupport.FakeRunner());
        Path evil = tmp.newFile("evil.zip").toPath();
        Files.write(evil, TestSupport.zip(new String[] {"../../evil.exe", "testgame.exe"},
                new byte[][] {"x".getBytes(), "y".getBytes()}));
        try {
            in.installArchive(g, evil, "1", "evil.zip");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("不合法"));
        }
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("evil.exe")));
    }

    @Test
    public void tarArchivesUseSystemTarAndRemoveQuarantineOnMac() throws Exception {
        Path root = tmp.newFolder("cg").toPath();
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("tar", cmd -> {
            Path dest = Paths.get(cmd.get(4));
            Path bin = dest.resolve("testgame.app/Contents/MacOS/testgame");
            Files.createDirectories(bin.getParent());
            Files.write(bin, new byte[] {1});
            return new CommandRunner.Result(0, "");
        });
        runner.handlers.put("xattr", cmd -> new CommandRunner.Result(1, "xattr: No such xattr: com.apple.quarantine"));
        EngineInstaller in = new EngineInstaller(root, Platform.MAC_X64, new TestSupport.FakeNet(), runner);
        Path exe = in.installArchive(g, tmp.newFile("engine.tar.xz").toPath(), "匯入", "engine.tar.xz");
        assertNotNull(exe);
        assertEquals("tar", runner.commands.get(0).get(0));
        assertEquals("-xf", runner.commands.get(0).get(1));
        boolean xattr = false;
        for (List<String> c : runner.commands) {
            if (c.get(0).equals("xattr")) {
                xattr = true;
                assertEquals(List.of("xattr", "-dr", "com.apple.quarantine"), c.subList(0, 3));
            }
        }
        assertTrue(xattr);
        assertTrue("沒有隔離標記不算問題", in.notes().isEmpty());
        try {
            assertTrue(Files.getPosixFilePermissions(exe).contains(PosixFilePermission.OWNER_EXECUTE));
        } catch (UnsupportedOperationException ignored) {
            // Windows 檔案系統
        }
    }
}
