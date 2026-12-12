package com.example.plugin.openra;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 安裝 OpenRA：Windows 解 zip、macOS 靜默掛載 dmg 複製三個 .app 並一定卸載（#1759）。 */
public class EngineInstallerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final OpenRaGame g = new OpenRaGame();

    @Test
    public void windowsPortableZipInstallsAndKeepsSupportDir() throws Exception {
        Path root = tmp.newFolder("root").toPath();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        String url = g.fallbackAssetName(Platform.WINDOWS_X64);
        net.files.put(url, TestSupport.zip(new String[] {"RedAlert.exe", "TiberianDawn.exe", "Dune2000.exe",
                "OpenRA.Game.dll", "mods/ra/mod.yaml"}, new byte[][] {{1}, {2}, {3}, {4}, {5}}));
        EngineInstaller inst = new EngineInstaller(root, Platform.WINDOWS_X64, net, new TestSupport.FakeRunner());
        Path save = root.resolve("openra/support/Saves/ra/release-20250330/a.orasav");
        Files.createDirectories(save.getParent());
        Files.write(save, new byte[] {9});
        Path exe = inst.install(g, Net.NO_PROGRESS);
        assertEquals(root.resolve("openra/engine/RedAlert.exe"), exe);
        assertEquals("release-20250330", inst.installedVersion(g));
        assertTrue(Files.isRegularFile(root.resolve("openra/engine/mods/ra/mod.yaml")));
        assertTrue("存檔在引擎資料夾外，重新下載不受影響", Files.isRegularFile(save));
        assertFalse("下載暫存清掉", Files.exists(root.resolve("openra/.downloads")));
    }

    @Test
    public void macDmgIsMountedQuietlyCopiedAndDetached() throws Exception {
        Path root = tmp.newFolder("root").toPath();
        Path dmg = tmp.newFile("OpenRA-release-20250330.dmg").toPath();
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("hdiutil", cmd -> {
            if (cmd.get(1).equals("attach")) {
                Path mount = java.nio.file.Paths.get(cmd.get(cmd.indexOf("-mountpoint") + 1));
                for (String app : new String[] {"OpenRA - Red Alert.app", "OpenRA - Tiberian Dawn.app",
                        "OpenRA - Dune 2000.app"}) {
                    Path bin = Files.createDirectories(mount.resolve(app).resolve("Contents/MacOS"));
                    Files.write(bin.resolve("Launcher"), new byte[] {1});
                }
                Files.createDirectories(mount.resolve("Applications"));
            }
            return new CommandRunner.Result(0, "");
        });
        runner.handlers.put("ditto", cmd -> {
            copyTree(java.nio.file.Paths.get(cmd.get(1)), java.nio.file.Paths.get(cmd.get(2)));
            return new CommandRunner.Result(0, "");
        });
        EngineInstaller inst = new EngineInstaller(root, Platform.MAC_X64, new TestSupport.FakeNet(), runner);
        Path exe = inst.installArchive(g, dmg, "release-20250330", dmg.getFileName().toString());
        assertEquals(root.resolve("openra/engine/OpenRA - Red Alert.app/Contents/MacOS/Launcher"), exe);
        assertNotNull(OpenRaGame.executable(root.resolve("openra/engine"), Platform.MAC_X64, "d2k"));
        List<String> attach = runner.commands.get(0);
        assertEquals("hdiutil", attach.get(0));
        assertTrue("不顯示在 Finder", attach.contains("-nobrowse"));
        assertTrue(attach.contains("-readonly"));
        assertTrue(attach.contains("-noautoopen"));
        long ditto = runner.commands.stream().filter(c -> c.get(0).equals("ditto")).count();
        assertEquals("只複製 .app（不含 Applications 捷徑）", 3, ditto);
        assertTrue(runner.commands.stream().anyMatch(c -> c.get(0).equals("hdiutil") && c.get(1).equals("detach")));
        assertTrue(runner.ran("xattr"));
    }

    @Test
    public void macDmgAlwaysDetachesOnCopyFailure() throws Exception {
        Path root = tmp.newFolder("root").toPath();
        Path dmg = tmp.newFile("x.dmg").toPath();
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        runner.handlers.put("hdiutil", cmd -> {
            if (cmd.get(1).equals("attach")) {
                Path mount = java.nio.file.Paths.get(cmd.get(cmd.indexOf("-mountpoint") + 1));
                Files.createDirectories(mount.resolve("OpenRA - Red Alert.app"));
            }
            return new CommandRunner.Result(0, "");
        });
        runner.handlers.put("ditto", cmd -> new CommandRunner.Result(1, "No space left on device"));
        EngineInstaller inst = new EngineInstaller(root, Platform.MAC_X64, new TestSupport.FakeNet(), runner);
        try {
            inst.installArchive(g, dmg, "x", "x.dmg");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("No space left"));
        }
        assertTrue(runner.commands.stream().anyMatch(c -> c.get(0).equals("hdiutil") && c.get(1).equals("detach")));
        assertFalse("沒裝好不留半套引擎", Files.exists(root.resolve("openra/engine")));
    }

    @Test
    public void dmgRejectedOffMac() throws Exception {
        Path dmg = tmp.newFile("y.dmg").toPath();
        EngineInstaller inst = new EngineInstaller(tmp.newFolder("r").toPath(), Platform.WINDOWS_X64,
                new TestSupport.FakeNet(), new TestSupport.FakeRunner());
        try {
            inst.installArchive(g, dmg, "x", "y.dmg");
            fail();
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("macOS"));
        }
    }

    static void copyTree(Path from, Path to) throws IOException {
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
