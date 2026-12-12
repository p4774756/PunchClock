package com.example.plugin.shatteredpd;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 下載官方 JAR：校驗、取消、替換與保留存檔（#1781）。 */
public class EngineInstallerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final ShatteredPdGame g = new ShatteredPdGame(Platform.MAC_X64, java.nio.file.Paths.get("jre"));

    private static final String URL = "https://example.test/ShatteredPD-v9.9.9-Java.jar";

    private TestSupport.FakeNet netWith(byte[] jar, String digest) {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(ShatteredPdGame.REPO), "{\"tag_name\":\"v9.9.9\",\"assets\":["
                + "{\"name\":\"ShatteredPD-v9.9.9-macOS.zip\",\"browser_download_url\":\"https://example.test/mac.zip\",\"size\":1},"
                + "{\"name\":\"ShatteredPD-v9.9.9-Java.jar\",\"browser_download_url\":\"" + URL + "\",\"size\":"
                + jar.length + ",\"digest\":\"" + digest + "\"}]}");
        net.files.put(URL, jar);
        return net;
    }

    @Test
    public void downloadsVerifiesAndInstallsJarKeepingSaves() throws Exception {
        Path root = tmp.newFolder("root").toPath();
        byte[] jar = Files.readAllBytes(TestSupport.spdJar(tmp.newFile("a.jar").toPath()));
        TestSupport.FakeNet net = netWith(jar, "sha256:" + SaveBundle.sha256(jar));
        TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        EngineInstaller inst = new EngineInstaller(root, Platform.MAC_X64, net, runner);
        Path save = g.saveDir(root.resolve("shatteredpd")).resolve("game1/game.dat");
        Files.createDirectories(save.getParent());
        Files.write(save, new byte[] {9});
        Path exe = inst.install(g, Net.NO_PROGRESS);
        assertEquals(root.resolve("shatteredpd/engine/ShatteredPD.jar"), exe);
        assertTrue(java.util.Arrays.equals(jar, Files.readAllBytes(exe)));
        assertEquals("v9.9.9", inst.installedVersion(g));
        assertEquals(exe, inst.executable(g));
        assertTrue("存檔在 engine 外，重新下載不受影響", Files.isRegularFile(save));
        assertFalse("下載暫存清掉", Files.exists(root.resolve("shatteredpd/.downloads")));
        assertTrue("macOS 去隔離標記", runner.ran("xattr"));
        assertEquals("v9.9.9", inst.latest(g, CancelToken.NONE).tag);
    }

    @Test
    public void checksumMismatchIsRejectedAndOldVersionKept() throws Exception {
        Path root = tmp.newFolder("root").toPath();
        byte[] jar = Files.readAllBytes(TestSupport.spdJar(tmp.newFile("a.jar").toPath()));
        EngineInstaller good = new EngineInstaller(root, Platform.MAC_X64,
                netWith(jar, "sha256:" + SaveBundle.sha256(jar)), new TestSupport.FakeRunner());
        good.install(g, Net.NO_PROGRESS);
        EngineInstaller bad = new EngineInstaller(root, Platform.MAC_X64,
                netWith(jar, "sha256:" + "0".repeat(64)), new TestSupport.FakeRunner());
        try {
            bad.install(g, Net.NO_PROGRESS);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("校驗碼不符"));
        }
        assertEquals("舊版照常可用", "v9.9.9", bad.installedVersion(g));
        assertTrue(Files.isRegularFile(root.resolve("shatteredpd/engine/ShatteredPD.jar")));
    }

    @Test
    public void cancelMidDownloadLeavesNothing() throws Exception {
        Path root = tmp.newFolder("root").toPath();
        byte[] jar = Files.readAllBytes(TestSupport.spdJar(tmp.newFile("a.jar").toPath()));
        TestSupport.FakeNet net = netWith(jar, "");
        CancelToken token = new CancelToken();
        net.duringDownload = token::cancel;
        EngineInstaller inst = new EngineInstaller(root, Platform.WINDOWS_X64, net, new TestSupport.FakeRunner());
        try {
            inst.install(g, Net.NO_PROGRESS, token);
            fail();
        } catch (CancelToken.Cancelled expected) {
            // ok
        }
        assertFalse(Files.exists(root.resolve("shatteredpd/engine")));
        for (Path p : net.partials) {
            assertFalse("取消後暫存檔刪掉", Files.exists(p));
        }
        assertFalse(Files.exists(root.resolve("shatteredpd/.downloads")));
    }

    @Test
    public void importingNonGameJarFails() throws Exception {
        Path root = tmp.newFolder("root").toPath();
        Path other = tmp.newFile("other.jar").toPath();
        Files.write(other, TestSupport.zip(new String[] {"x.txt"}, new byte[][] {{1}}));
        EngineInstaller inst = new EngineInstaller(root, Platform.WINDOWS_X64, new TestSupport.FakeNet(),
                new TestSupport.FakeRunner());
        try {
            inst.installArchive(g, other, "匯入", "other.jar");
            fail();
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Shattered Pixel Dungeon"));
        }
        assertFalse(Files.exists(root.resolve("shatteredpd/engine")));
        Path good = TestSupport.spdJar(tmp.newFile("ShatteredPD-v4.0.3-Java.jar").toPath());
        assertEquals(root.resolve("shatteredpd/engine/ShatteredPD.jar"),
                inst.installArchive(g, good, "匯入", good.getFileName().toString()));
    }

    @Test
    public void sizeMismatchIsRejected() throws Exception {
        Path f = tmp.newFile("x.jar").toPath();
        Files.write(f, new byte[] {1, 2, 3});
        try {
            EngineInstaller.verify(new ReleaseAsset("x.jar", "u", 99, ""), f);
            fail();
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("大小不符"));
        }
        EngineInstaller.verify(new ReleaseAsset("x.jar", "u", 3, "sha256:" + SaveBundle.sha256(f)), f);
    }
}
