package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1661 DOS 雲端存檔：差異打包（原始遊戲檔不上傳）、5 MB 上限、zip-slip 防護、離線靜默降級、不在事件緒連網。 */
public class Issue1661DosCloudSavesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    static final class FakeRemote implements SaveRemote {
        final Map<String, byte[]> slots = new ConcurrentHashMap<>();
        final List<Boolean> onEdt = new CopyOnWriteArrayList<>();
        volatile boolean available = true;
        volatile boolean offline;
        volatile int uploads;

        private void touch() throws IOException {
            onEdt.add(SwingUtilities.isEventDispatchThread());
            if (offline) {
                throw new IOException("連不上伺服器");
            }
        }

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public Meta info(String slot) throws IOException {
            touch();
            byte[] b = slots.get(slot);
            return b == null ? null : new Meta(b.length, 1, DosCloudSaves.sha256(b));
        }

        @Override
        public byte[] download(String slot) throws IOException {
            touch();
            return slots.get(slot);
        }

        @Override
        public Meta upload(String slot, byte[] zip) throws IOException {
            touch();
            uploads++;
            slots.put(slot, zip);
            return new Meta(zip.length, 2, DosCloudSaves.sha256(zip));
        }
    }

    /** 背景工作真的在另一條執行緒跑，回呼回到事件緒（跟核心 runInBackground 一樣）。 */
    static final class ThreadBackground implements DosPanel.Background {
        final ExecutorService pool = Executors.newSingleThreadExecutor();

        @Override
        public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
            pool.execute(() -> {
                try {
                    T v = work.call();
                    SwingUtilities.invokeLater(() -> {
                        if (onDone != null) {
                            onDone.accept(v);
                        }
                    });
                } catch (Throwable t) {
                    SwingUtilities.invokeLater(() -> {
                        if (onError != null) {
                            onError.accept(t);
                        }
                    });
                }
            });
        }

        void drain() throws Exception {
            pool.submit(() -> { }).get(20, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    static byte[] zip(String... nameAndContent) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            for (int i = 0; i < nameAndContent.length; i += 2) {
                z.putNextEntry(new ZipEntry(nameAndContent[i]));
                z.write(nameAndContent[i + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    static List<String> names(byte[] zip) throws IOException {
        List<String> out = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                out.add(e.getName());
            }
        }
        return out;
    }

    private Path gameZip() throws IOException {
        Path zip = tmp.getRoot().toPath().resolve("Pal Game.zip");
        TestSupport.zip(zip, new String[] {"PAL.EXE", "DATA/MAP.DAT", "SAVE/1.RPG", "README.TXT"},
                new byte[][] {"exe-bytes".getBytes(StandardCharsets.UTF_8), "map".getBytes(StandardCharsets.UTF_8),
                        "orig-save".getBytes(StandardCharsets.UTF_8), "hello".getBytes(StandardCharsets.UTF_8)});
        return zip;
    }

    private static void later(Path p) throws IOException {
        Files.setLastModifiedTime(p, FileTime.fromMillis(System.currentTimeMillis() + 60_000));
    }

    @Test
    public void slotNames() {
        assertEquals("dos-pal_game", DosCloudSaves.slotFor(Path.of("/x/Pal Game.zip")));
        assertEquals("dos-keen4", DosCloudSaves.slotFor(Path.of("/games/KEEN4")));
        assertEquals("dos-game", DosCloudSaves.slotFor(Path.of(".zip")));
        assertNull(DosCloudSaves.slotFor(null));
        assertTrue(DosCloudSaves.slotFor(Path.of("x".repeat(300))).length() <= 64);
    }

    @Test
    public void zipDiffBundlesOnlyNewOrChangedFiles() throws Exception {
        Path zip = gameZip();
        Path work = GameFiles.extractZip(zip, tmp.newFolder("cache").toPath());
        DosCloudSaves.Baseline base = DosCloudSaves.fromZip(zip, work);
        assertNull("剛解壓沒有任何變更", DosCloudSaves.bundle(work, base));

        // 遊戲存檔：改內容、新增；原始檔重寫成一樣的內容（時間變新）不算變更
        Files.writeString(work.resolve("SAVE/1.RPG"), "new-save");
        later(work.resolve("SAVE/1.RPG"));
        Files.writeString(work.resolve("SAVE/2.RPG"), "slot-2");
        Files.writeString(work.resolve("README.TXT"), "hello");
        later(work.resolve("README.TXT"));
        Files.writeString(work.resolve("SETUP.CFG"), "sound=off");

        byte[] z = DosCloudSaves.bundle(work, base);
        assertEquals(List.of("SAVE/1.RPG", "SAVE/2.RPG", "SETUP.CFG"), names(z));
        assertFalse(names(z).contains("PAL.EXE"));
        assertFalse(names(z).contains(GameFiles.DONE_MARKER));
    }

    @Test
    public void folderBaselinePersistsAcrossMounts() throws Exception {
        Path game = tmp.newFolder("KEEN4").toPath();
        Files.writeString(game.resolve("KEEN4E.EXE"), "exe");
        Files.createDirectories(game.resolve("DATA"));
        Files.writeString(game.resolve("DATA/LEVELS.CK4"), "levels");
        Path dataDir = tmp.newFolder("data").toPath();
        Path file = DosCloudSaves.baselineFile(dataDir, game);
        DosCloudSaves.Baseline b = DosCloudSaves.folderBaseline(game, file);
        assertNull(DosCloudSaves.bundle(game, b));
        Files.writeString(game.resolve("SAVEGAM0.CK4"), "save");
        Files.writeString(game.resolve("DATA/LEVELS.CK4"), "levels-patched!");
        // 重新掛載：沿用第一次的基準，之前的存檔不會變成「原始檔」
        DosCloudSaves.Baseline again = DosCloudSaves.folderBaseline(game, file);
        assertEquals(List.of("DATA/LEVELS.CK4", "SAVEGAM0.CK4"), names(DosCloudSaves.bundle(game, again)));
    }

    @Test
    public void capsBundleAtFiveMegabytes() throws Exception {
        Path game = tmp.newFolder("BIG").toPath();
        DosCloudSaves.Baseline b = DosCloudSaves.snapshot(game);
        byte[] noise = new byte[6 * 1024 * 1024];
        new Random(7).nextBytes(noise);
        Files.write(game.resolve("HUGE.SAV"), noise);
        try {
            DosCloudSaves.bundle(game, b);
            fail("應該超過上限");
        } catch (DosCloudSaves.TooLarge e) {
            assertTrue(e.getMessage().contains("5 MB"));
        }
    }

    @Test
    public void restoreRejectsZipSlipWithoutWritingAnything() throws Exception {
        Path game = tmp.newFolder("GAME").toPath();
        Files.writeString(game.resolve("SAVE.DAT"), "mine");
        Path backups = tmp.getRoot().toPath().resolve("backups");
        for (byte[] bad : new byte[][] {
                zip("SAVE.DAT", "ok", "../escape.txt", "evil"),
                zip("..\\..\\escape.txt", "evil"),
                zip("/etc/passwd", "evil"),
                zip("C:/AUTOEXEC.BAT", "evil"),
                zip(),
                "nope".getBytes(StandardCharsets.UTF_8)}) {
            try {
                DosCloudSaves.restore(bad, game, backups);
                fail("應該拒絕");
            } catch (IOException expected) {
                // ok
            }
        }
        assertEquals("mine", Files.readString(game.resolve("SAVE.DAT")));
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("escape.txt")));
        assertFalse(Files.exists(backups));

        List<String> written = DosCloudSaves.restore(zip("SAVE.DAT", "cloud", "SUB/NEW.DAT", "n"), game, backups);
        assertEquals(List.of("SAVE.DAT", "SUB/NEW.DAT"), written);
        assertEquals("cloud", Files.readString(game.resolve("SAVE.DAT")));
        try (Stream<Path> s = Files.list(backups)) {
            assertEquals("mine", Files.readString(s.findFirst().orElseThrow().resolve("SAVE.DAT")));
        }
    }

    private DosPanel panel(Path dataDir, DosPanel.Background bg, SaveRemote remote) throws Exception {
        DosPanel[] h = new DosPanel[1];
        SwingUtilities.invokeAndWait(() -> h[0] = new DosPanel(dataDir, PluginSettings.inDir(dataDir), s -> { }, bg, remote));
        return h[0];
    }

    @Test
    public void panelUploadsDiffAndRestoresOffTheEdt() throws Exception {
        Path zip = gameZip();
        Path dataDir = tmp.newFolder("data").toPath();
        FakeRemote remote = new FakeRemote();
        ThreadBackground bg = new ThreadBackground();
        DosPanel p = panel(dataDir, bg, remote);
        SwingUtilities.invokeAndWait(() -> p.mountZip(zip, false));
        bg.drain();
        Path work = p.mountDir();
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(p.uploadButton.isEnabled());
            p.uploadProgress(false);
        });
        bg.drain();
        SwingUtilities.invokeAndWait(() -> assertEquals("沒有新的進度需要上傳", p.statusText()));
        assertEquals(0, remote.uploads);

        Files.writeString(work.resolve("SAVE/2.RPG"), "slot-2");
        SwingUtilities.invokeAndWait(() -> {
            p.uploadProgress(false);
            assertTrue("按下去立刻進入同步中", p.syncing());
            assertFalse(p.uploadButton.isEnabled());
        });
        bg.drain();
        assertEquals(List.of("SAVE/2.RPG"), names(remote.slots.get("dos-pal_game")));

        // 自動上傳：沒變就不傳
        SwingUtilities.invokeAndWait(() -> p.uploadProgress(true));
        bg.drain();
        assertEquals(1, remote.uploads);

        remote.slots.put("dos-pal_game", zip("SAVE/2.RPG", "laptop", "SAVE/3.RPG", "three"));
        SwingUtilities.invokeAndWait(p::pullProgress);
        bg.drain();
        assertEquals("laptop", Files.readString(work.resolve("SAVE/2.RPG")));
        assertEquals("three", Files.readString(work.resolve("SAVE/3.RPG")));
        SwingUtilities.invokeAndWait(() -> assertTrue(p.statusText().contains("已從雲端還原 2 個檔案")));
        assertFalse(remote.onEdt.isEmpty());
        assertFalse("雲端呼叫都不在事件緒", remote.onEdt.contains(Boolean.TRUE));
        SwingUtilities.invokeAndWait(p::dispose);
    }

    @Test
    public void tooLargeShowsFriendlyStatus() throws Exception {
        Path game = tmp.newFolder("BIG").toPath();
        Path dataDir = tmp.newFolder("data").toPath();
        FakeRemote remote = new FakeRemote();
        DosPanel p = panel(dataDir, TestSupport.SYNC, remote);
        SwingUtilities.invokeAndWait(() -> p.mountFolder(game, false));
        byte[] noise = new byte[6 * 1024 * 1024];
        new Random(3).nextBytes(noise);
        Files.write(game.resolve("HUGE.SAV"), noise);
        SwingUtilities.invokeAndWait(() -> p.uploadProgress(false));
        SwingUtilities.invokeAndWait(() -> assertTrue(p.statusText(), p.statusText().contains("超過雲端上限 5 MB")));
        assertEquals(0, remote.uploads);
        SwingUtilities.invokeAndWait(p::dispose);
    }

    @Test
    public void offlineOrCloudOffDegradesQuietly() throws Exception {
        Path game = tmp.newFolder("GAME").toPath();
        Path dataDir = tmp.newFolder("data").toPath();
        FakeRemote remote = new FakeRemote();
        remote.available = false;
        DosPanel p = panel(dataDir, TestSupport.SYNC, remote);
        SwingUtilities.invokeAndWait(() -> p.mountFolder(game, false));
        Files.writeString(game.resolve("SAVE.DAT"), "x");
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(p.uploadButton.isEnabled());
            assertFalse(p.pullButton.isEnabled());
            String before = p.statusText();
            p.uploadProgress(true);
            assertEquals("沒開雲端時自動上傳不出聲", before, p.statusText());
        });
        assertTrue(remote.onEdt.isEmpty());

        remote.available = true;
        remote.offline = true;
        SwingUtilities.invokeAndWait(() -> {
            p.uploadProgress(true);
            assertTrue(p.statusText().contains("連不上伺服器"));
            assertFalse(p.syncing());
        });
        assertEquals("x", Files.readString(game.resolve("SAVE.DAT")));
        SwingUtilities.invokeAndWait(p::dispose);
    }

    @Test
    public void oldCoreFallsBackToNone() {
        assertFalse(SaveRemote.from(null).available());
    }
}
