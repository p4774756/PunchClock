package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import com.example.plugin.PluginTheme;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DosDemoCatalogTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void zip(Path out, String[][] entries) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(out))) {
            for (String[] e : entries) {
                zos.putNextEntry(new ZipEntry(e[0]));
                zos.write(e[1].getBytes(StandardCharsets.US_ASCII));
                zos.closeEntry();
            }
        }
    }

    private static String sha(Path p) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest(Files.readAllBytes(p))) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @Test
    public void catalogHasFourOfficialDemosWithPinnedUrlsAndHashes() {
        List<DosDemoCatalog.Demo> demos = DosDemoCatalog.demos();
        assertEquals(4, demos.size());
        assertEquals("doom-shareware", demos.get(0).id());
        assertEquals("DOOM.EXE", demos.get(0).mainExecutable());
        assertEquals("DUKE3D.EXE", demos.get(1).mainExecutable());
        assertEquals("war2.exe", demos.get(2).mainExecutable());
        assertEquals("C&C.EXE", demos.get(3).mainExecutable());
        for (DosDemoCatalog.Demo d : demos) {
            assertTrue(d.downloadUrl().startsWith(
                    "https://github.com/p4774756/PunchClock/releases/download/dos-demos-v1/"));
            assertTrue(d.downloadUrl().endsWith(d.id() + ".zip"));
            assertTrue(d.sha256().matches("[0-9a-f]{64}"));
            assertTrue(d.sizeBytes() > 0);
            assertTrue(d.title().contains("免費試玩"));
            assertFalse(d.title().contains("打卡"));
            assertNotNull(DosDemoCatalog.byId(d.id()));
        }
    }

    @Test
    public void warcraftDemoDefaultsToWar2EvenWhenUvconfigSortsFirst() throws Exception {
        Path dir = tmp.newFolder("wc2").toPath();
        for (String n : new String[]{"install.exe", "setup.exe", "uvconfig.exe", "war2.exe", "war2edit.exe"}) {
            Files.write(dir.resolve(n), new byte[0]);
        }
        List<String> exes = DosboxConfigHelper.findExecutables(dir, DosGamePreset.detect(dir));
        assertEquals("war2.exe", exes.get(0));
        assertTrue(exes.indexOf("uvconfig.exe") > exes.indexOf("war2.exe"));
        assertEquals(DosGamePreset.WARCRAFT2, DosGamePreset.detect(dir));
    }

    @Test
    public void utilityExecutablesAreDeprioritizedForOtherDemos() throws Exception {
        Path cc = tmp.newFolder("cc").toPath();
        for (String n : new String[]{"C&C.EXE", "SETUP.EXE", "RUNGAME.EXE", "_SETUP.EXE", "README.EXE"}) {
            Files.write(cc.resolve(n), new byte[0]);
        }
        assertEquals("C&C.EXE", DosboxConfigHelper.findExecutables(cc, DosGamePreset.detect(cc)).get(0));
        assertEquals(DosGamePreset.COMMAND_AND_CONQUER, DosGamePreset.detect(cc));

        Path doom = tmp.newFolder("doom").toPath();
        for (String n : new String[]{"DM.EXE", "DOOM.EXE", "SETUP.EXE", "DWANGO.EXE"}) {
            Files.write(doom.resolve(n), new byte[0]);
        }
        Files.write(doom.resolve("DOOM1.WAD"), new byte[0]);
        assertEquals("DOOM.EXE", DosboxConfigHelper.findExecutables(doom, DosGamePreset.detect(doom)).get(0));

        Path generic = tmp.newFolder("generic").toPath();
        Files.write(generic.resolve("UVCONFIG.EXE"), new byte[0]);
        Files.write(generic.resolve("ZZGAME.EXE"), new byte[0]);
        assertEquals("ZZGAME.EXE", DosboxConfigHelper.findExecutables(generic, DosGamePreset.GENERIC).get(0));
    }

    @Test
    public void zipSlipEntriesAreRejected() throws Exception {
        Path bad = tmp.newFile("bad.zip").toPath();
        zip(bad, new String[][]{{ "../evil.txt", "x" }});
        Path target = tmp.newFolder("out").toPath();
        try {
            DosDemoInstaller.extractZipSafely(bad, target);
            fail("should reject zip slip");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("不安全"));
        }
        assertFalse(Files.exists(target.getParent().resolve("evil.txt")));

        Path abs = tmp.newFile("abs.zip").toPath();
        zip(abs, new String[][]{{ "/tmp/evil2.txt", "x" }});
        try {
            DosDemoInstaller.extractZipSafely(abs, target);
            fail("should reject absolute path");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("不安全"));
        }

        Path nested = tmp.newFile("nested.zip").toPath();
        zip(nested, new String[][]{{ "sub/../../evil3.txt", "x" }, { "ok/readme.txt", "y" }});
        try {
            DosDemoInstaller.extractZipSafely(nested, target);
            fail("should reject nested zip slip");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("不安全"));
        }
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("evil3.txt")));
    }

    @Test
    public void downloadExtractCacheAndDeleteFlow() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        Path source = tmp.newFile("doom.zip").toPath();
        zip(source, new String[][]{{ "DOOM.EXE", "exe" }, { "SETUP.EXE", "s" }, { "DM.EXE", "d" }, { "DOOM1.WAD", "w" }, { "docs/readme.txt", "r" }});
        DosDemoCatalog.Demo base = DosDemoCatalog.byId("doom-shareware");
        DosDemoCatalog.Demo demo = new DosDemoCatalog.Demo(base.id(), base.title(), base.assetName(),
                sha(source), Files.size(source), base.mainExecutable(), base.preset());

        AtomicInteger calls = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        DosDemoInstaller installer = new DosDemoInstaller(dataDir, (url, target, listener) -> {
            calls.incrementAndGet();
            assertEquals(demo.downloadUrl(), url);
            started.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            if (listener != null) {
                listener.onDownloadProgress(100, Files.size(source), Files.size(source));
            }
        });

        assertFalse(installer.isDownloaded(demo));
        DosGameEntry before = DosDemoCatalog.entryFor(dataDir, demo);
        assertTrue(before.isBuiltInDemo());
        assertEquals("DOOM.EXE", before.launchOptions().get(0).primaryCommand());

        AtomicInteger extracted = new AtomicInteger();
        Thread t = new Thread(() -> {
            try {
                installer.ensureInstalled(demo, new DosDemoInstaller.ProgressListener() {
                    @Override public void onDownloadProgress(int p, long d, long total) { }
                    @Override public void onExtracting() { extracted.incrementAndGet(); }
                });
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        t.start();
        assertTrue(started.await(10, TimeUnit.SECONDS));
        assertTrue(installer.isDownloading(demo));
        try {
            installer.ensureInstalled(demo, null);
            fail("duplicate download should be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("正在下載中"));
        }
        release.countDown();
        t.join(10000);

        assertEquals(1, calls.get());
        assertEquals(1, extracted.get());
        assertTrue(installer.isDownloaded(demo));
        Path cache = DosDemoCatalog.cacheDir(dataDir, demo);
        assertTrue(Files.isRegularFile(cache.resolve("DOOM.EXE")));
        assertTrue(Files.isRegularFile(cache.resolve("docs/readme.txt")));
        assertFalse(installer.isDownloading(demo));

        DosGameEntry after = DosDemoCatalog.entryFor(dataDir, demo);
        assertEquals("DOOM.EXE", after.launchOptions().get(0).primaryCommand());

        // 已下載時不再下載
        installer.ensureInstalled(demo, null);
        assertEquals(1, calls.get());

        // 沒有留下暫存檔
        try (java.util.stream.Stream<Path> s = Files.list(DosDemoCatalog.cacheRoot(dataDir))) {
            assertEquals(1, s.count());
        }

        assertTrue(installer.deleteDownloaded(demo));
        assertFalse(installer.isDownloaded(demo));
        assertFalse(installer.deleteDownloaded(demo));
    }

    @Test
    public void singleOuterFolderZipIsFlattenedAndBadHashFails() throws Exception {
        Path dataDir = tmp.newFolder("data2").toPath();
        Path source = tmp.newFile("wc2.zip").toPath();
        zip(source, new String[][]{{ "warcraft2-demo/war2.exe", "exe" }, { "warcraft2-demo/uvconfig.exe", "u" }, { "warcraft2-demo/DIG.INI", "d" }});
        DosDemoCatalog.Demo base = DosDemoCatalog.byId("warcraft2-demo");
        DosDemoCatalog.Demo good = new DosDemoCatalog.Demo(base.id(), base.title(), base.assetName(),
                sha(source), Files.size(source), base.mainExecutable(), base.preset());
        DosDemoInstaller installer = new DosDemoInstaller(dataDir, (url, target, l) -> Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING));
        installer.ensureInstalled(good, null);
        Path cache = DosDemoCatalog.cacheDir(dataDir, good);
        assertTrue(Files.isRegularFile(cache.resolve("war2.exe")));
        assertEquals("war2.exe", DosDemoCatalog.entryFor(dataDir, good).launchOptions().get(0).primaryCommand());
        installer.deleteDownloaded(good);

        DosDemoCatalog.Demo bad = new DosDemoCatalog.Demo(base.id(), base.title(), base.assetName(),
                "0".repeat(64), Files.size(source), base.mainExecutable(), base.preset());
        try {
            installer.ensureInstalled(bad, null);
            fail("hash mismatch should fail");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("驗證失敗"));
        }
        assertFalse(Files.exists(cache));
        assertFalse(installer.isDownloading(bad));
    }

    @Test
    public void networkErrorLeavesNoCache() throws Exception {
        Path dataDir = tmp.newFolder("data3").toPath();
        DosDemoCatalog.Demo demo = DosDemoCatalog.byId("cc-dos-demo");
        DosDemoInstaller installer = new DosDemoInstaller(dataDir, (url, target, l) -> {
            throw new java.net.UnknownHostException("github.com");
        });
        try {
            installer.ensureInstalled(demo, null);
            fail("network error expected");
        } catch (java.net.UnknownHostException expected) {
            // ok
        }
        assertFalse(installer.isDownloaded(demo));
        assertEquals("無法連線到下載伺服器", DosboxPanel.friendlyDownloadError(new java.net.UnknownHostException("x")));
    }

    @Test
    public void panelListsBuiltInDemosFirstAndKeepsThemOnRemove() throws Exception {
        Path dataDir = tmp.newFolder("panel-data").toPath();
        Path custom = tmp.newFolder("custom-game").toPath();
        Files.write(custom.resolve("PLAY.EXE"), new byte[0]);
        PluginSettings settings = PluginSettings.inDir(dataDir);
        settings.putString(DosboxSettingsKeys.SAVED_DIRS, custom.toString());

        final DosboxPanel[] holder = new DosboxPanel[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new DosboxPanel(settings, dataDir, PluginTheme.fromUIManager(), null));
        DosboxPanel panel = holder[0];
        JTable table = panel.gameTableForTest();
        assertEquals(5, table.getRowCount());
        assertEquals("毀滅戰士 DOOM（免費試玩）", table.getValueAt(0, 0));
        assertEquals("魔獸爭霸 II（免費試玩）", table.getValueAt(2, 0));
        assertEquals("war2.exe", table.getValueAt(2, 2));
        assertTrue(String.valueOf(table.getValueAt(0, 3)).startsWith("免費試玩（點開始遊玩自動下載"));
        assertEquals(custom.toAbsolutePath().normalize().toString(), table.getValueAt(4, 3));

        // 移除未下載的內建試玩：保留在清單並提示
        SwingUtilities.invokeAndWait(() -> {
            table.setRowSelectionInterval(0, 0);
            panel.removeSelectedForTest();
        });
        assertEquals(5, table.getRowCount());
        assertTrue(panel.statusTextForTest().contains("不能從清單移除"));
        assertFalse(settings.getString(DosboxSettingsKeys.SAVED_DIRS, "").contains("dosbox-demos"));
        SwingUtilities.invokeAndWait(panel::shutdown);
    }
}
