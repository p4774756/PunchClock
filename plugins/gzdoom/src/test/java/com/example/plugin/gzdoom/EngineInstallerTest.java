package com.example.plugin.gzdoom;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1727 GZDoom 引擎：Release 資產挑選、Windows／macOS 解壓與執行檔、匯入、下載中途取消與暫存清理。 */
public class EngineInstallerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void picksVerifiedReleaseAssets() {
        ReleaseAsset win = EngineInstaller.assetFor(Platform.WINDOWS_X64);
        assertEquals("gzdoom-4-14-2-windows.zip", win.name);
        assertEquals("https://github.com/ZDoom/gzdoom/releases/download/g4.14.2/gzdoom-4-14-2-windows.zip", win.url);
        ReleaseAsset mac = EngineInstaller.assetFor(Platform.MAC_X64);
        assertEquals("gzdoom-4-14-2-macos.zip", mac.name);
        assertEquals("https://github.com/ZDoom/gzdoom/releases/download/g4.14.2/gzdoom-4-14-2-macos.zip", mac.url);
        assertEquals("Universal：Apple 晶片也用同一個檔", mac, EngineInstaller.assetFor(Platform.MAC_ARM64));
        assertNull("沒有 32 位元 Windows 版", EngineInstaller.assetFor(Platform.WINDOWS_X86));
        assertNull(EngineInstaller.assetFor(Platform.LINUX_X64));
        assertNull(EngineInstaller.assetFor(Platform.OTHER));
        assertFalse("不要抓到除錯符號檔", win.name.contains("pdb"));
    }

    @Test
    public void detectsIntelMacAndWindows() {
        assertEquals(Platform.MAC_X64, Platform.detect("Mac OS X", "x86_64"));
        assertEquals(Platform.WINDOWS_X64, Platform.detect("Windows 11", "amd64"));
    }

    @Test
    public void defaultHomeSitsNextToPluginData() {
        Path data = tmp.getRoot().toPath().resolve(".punchclock").resolve("plugins-data").resolve("gzdoom");
        assertEquals(tmp.getRoot().toPath().resolve(".punchclock").resolve("classic-games").resolve("gzdoom"),
                EngineInstaller.defaultHome(data));
    }

    private EngineInstaller installer(Platform p, TestSupport.FakeNet net, TestSupport.FakeRunner runner) {
        return new EngineInstaller(tmp.getRoot().toPath().resolve("home"), p, net, runner);
    }

    @Test
    public void installsWindowsZip() throws Exception {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.files.put(EngineInstaller.WINDOWS_ASSET.url, TestSupport.windowsEngineZip());
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        EngineInstaller in = installer(Platform.WINDOWS_X64, net, runner);
        assertNull(in.executable());
        Path exe = in.install(Net.NO_PROGRESS, new Cancel());
        assertEquals(in.engineDir().resolve("gzdoom.exe"), exe);
        assertTrue(Files.isRegularFile(in.engineDir().resolve("fm_banks").resolve("GENMIDI.GS.wopl")));
        assertEquals("g4.14.2", in.installedVersion());
        assertTrue("Windows 不呼叫 xattr／ditto", runner.commands.isEmpty());
        assertFalse("下載的壓縮檔用完就刪", Files.exists(in.downloadsDir()));
        assertFalse(Files.exists(in.home().resolve("engine.new")));
    }

    @Test
    public void installsMacUniversalZipWithoutAppleDoubleJunk() throws Exception {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.files.put(EngineInstaller.MAC_ASSET.url, TestSupport.macEngineZip());
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner(); // ditto 失敗 → 用內建解壓
        EngineInstaller in = installer(Platform.MAC_X64, net, runner);
        Path exe = in.install(Net.NO_PROGRESS, new Cancel());
        assertEquals(in.engineDir().resolve("GZDoom.app").resolve("Contents").resolve("MacOS").resolve("gzdoom"), exe);
        assertTrue("要有執行權限", Files.isExecutable(exe));
        assertFalse(Files.exists(exe.resolveSibling("._gzdoom.pk3")));
        assertTrue(Files.exists(exe.resolveSibling("gzdoom.pk3")));
        assertEquals("ditto", runner.commands.get(0).get(0));
        assertEquals(List.of("xattr", "-dr", "com.apple.quarantine"), runner.commands.get(1).subList(0, 3));
        assertEquals("xattr 失敗只記附註", 1, in.notes().size());
    }

    @Test
    public void unsupportedPlatformExplains() {
        EngineInstaller in = installer(Platform.LINUX_X64, new TestSupport.FakeNet(), new TestSupport.FakeRunner());
        try {
            in.install(Net.NO_PROGRESS, new Cancel());
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Linux x64"));
        }
    }

    @Test
    public void importsLocalZipAndKeepsOldEngineOnBadArchive() throws Exception {
        EngineInstaller in = installer(Platform.WINDOWS_X64, new TestSupport.FakeNet(), new TestSupport.FakeRunner());
        Path zip = tmp.getRoot().toPath().resolve("gzdoom-4-14-2-windows.zip");
        Files.write(zip, TestSupport.windowsEngineZip());
        Path exe = in.installArchive(zip, "匯入", zip.getFileName().toString());
        assertNotNull(exe);
        assertEquals("匯入", in.installedVersion());
        Path bad = tmp.getRoot().toPath().resolve("other.zip");
        Files.write(bad, TestSupport.macEngineZip()); // Windows 上沒有 gzdoom.exe
        try {
            in.installArchive(bad, "x", "other.zip");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("找不到"));
        }
        assertEquals("壞檔案不影響已安裝的引擎", exe, in.executable());
        try {
            in.installArchive(tmp.newFile("engine.7z").toPath(), "x", "engine.7z");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains(".zip"));
        }
    }

    @Test
    public void cancelStopsDownloadAndCleansPartialFiles() throws Exception {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        byte[] big = new byte[2 * 1024 * 1024];
        net.files.put(EngineInstaller.WINDOWS_ASSET.url, big);
        net.stallUrl = EngineInstaller.WINDOWS_ASSET.url;
        EngineInstaller in = installer(Platform.WINDOWS_X64, net, new TestSupport.FakeRunner());
        Cancel cancel = new Cancel();
        AtomicReference<Throwable> err = new AtomicReference<>();
        Thread t = new Thread(() -> {
            try {
                in.install(Net.NO_PROGRESS, cancel);
            } catch (Throwable e) {
                err.set(e);
            }
        });
        t.start();
        assertTrue("下載有開始", net.stalled.await(5, TimeUnit.SECONDS));
        Path part = Net.partFile(in.downloadsDir().resolve(EngineInstaller.WINDOWS_ASSET.name));
        assertTrue("下載中有暫存檔", Files.exists(part));
        cancel.cancel();
        t.join(5000);
        assertFalse("背景工作要馬上結束", t.isAlive());
        assertTrue(String.valueOf(err.get()), err.get() instanceof Cancel.Cancelled);
        assertTrue("串流被關掉", net.stallClosed);
        assertFalse("暫存檔清掉", Files.exists(part));
        assertFalse(Files.exists(in.downloadsDir()));
        assertNull("沒有裝到半套引擎", in.executable());
    }

    @Test
    public void alreadyCancelledNeverConnects() {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.files.put(EngineInstaller.WINDOWS_ASSET.url, new byte[10]);
        EngineInstaller in = installer(Platform.WINDOWS_X64, net, new TestSupport.FakeRunner());
        Cancel c = new Cancel();
        c.cancel();
        try {
            in.install(Net.NO_PROGRESS, c);
            fail();
        } catch (IOException e) {
            assertTrue(e instanceof Cancel.Cancelled);
        }
        assertTrue(net.opened.isEmpty());
    }

    @Test
    public void incompleteDownloadLeavesNothing() throws Exception {
        Net shortNet = url -> new Net.Stream(new java.io.ByteArrayInputStream(new byte[5]), 10);
        Path target = tmp.getRoot().toPath().resolve("d").resolve("x.zip");
        try {
            shortNet.download("https://example.invalid/x.zip", target, Net.NO_PROGRESS, new Cancel());
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("不完整"));
        }
        assertFalse(Files.exists(target));
        assertFalse(Files.exists(Net.partFile(target)));
    }
}
