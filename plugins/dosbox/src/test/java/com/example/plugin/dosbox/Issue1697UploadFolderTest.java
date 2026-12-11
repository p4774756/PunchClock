package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1697 雲端遊戲庫可以直接上傳已掛載的本機資料夾：背景打包 ZIP、略過系統雜檔、沿用大小上限、用完清掉暫存檔。 */
public class Issue1697UploadFolderTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 記錄上傳的來源檔案與內容（上傳當下就讀，因為暫存檔事後會被刪）。 */
    static final class RecordingGames implements GameRemote {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final List<Path> sources = new CopyOnWriteArrayList<>();
        final List<Set<String>> entries = new CopyOnWriteArrayList<>();
        final List<Boolean> onEdt = new CopyOnWriteArrayList<>();
        volatile boolean fail;

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public List<Game> list() {
            return new ArrayList<>();
        }

        @Override
        public Game download(String id, Path target, BiConsumer<Long, Long> progress) {
            return null;
        }

        @Override
        public Game upload(String id, String name, Path source, BiConsumer<Long, Long> progress) throws IOException {
            calls.add("upload:" + id + ":" + name);
            onEdt.add(SwingUtilities.isEventDispatchThread());
            sources.add(source);
            if (fail) {
                throw new IOException("連不上");
            }
            Set<String> names = new TreeSet<>();
            try (ZipFile z = new ZipFile(source.toFile())) {
                z.stream().map(ZipEntry::getName).forEach(names::add);
            }
            entries.add(names);
            return new Game(id, name, "zip", Files.size(source), "ab", 1);
        }

        @Override
        public boolean delete(String id) {
            return false;
        }
    }

    private DosPanel panel(Path dataDir, GameRemote games) throws Exception {
        DosPanel[] h = new DosPanel[1];
        SwingUtilities.invokeAndWait(() -> h[0] = new DosPanel(dataDir, PluginSettings.inDir(dataDir), s -> { },
                TestSupport.SYNC, SaveRemote.NONE, games));
        return h[0];
    }

    private Path gameFolder(String name) throws IOException {
        Path d = tmp.getRoot().toPath().resolve(name);
        Files.createDirectories(d.resolve("DATA/SUB"));
        Files.createDirectories(d.resolve("__MACOSX"));
        Files.write(d.resolve("GAME.COM"), TestSupport.helloCom("HI"));
        Files.write(d.resolve("DATA/MAP.DAT"), new byte[] {1, 2, 3});
        Files.write(d.resolve("DATA/SUB/DEEP.TXT"), "deep".getBytes(StandardCharsets.UTF_8));
        Files.write(d.resolve(".DS_Store"), new byte[] {9});
        Files.write(d.resolve("Thumbs.db"), new byte[] {9});
        Files.write(d.resolve("DATA/.DS_Store"), new byte[] {9});
        Files.write(d.resolve("DATA/._MAP.DAT"), new byte[] {9});
        Files.write(d.resolve("__MACOSX/junk"), new byte[] {9});
        return d;
    }

    private static Set<String> entryNames(Path zip) throws IOException {
        Set<String> names = new TreeSet<>();
        try (ZipFile z = new ZipFile(zip.toFile())) {
            z.stream().map(ZipEntry::getName).forEach(names::add);
        }
        return names;
    }

    @Test
    public void zipFolderPacksNestedFilesAndSkipsJunk() throws Exception {
        Path d = gameFolder("Pal");
        Path zip = tmp.getRoot().toPath().resolve("out.zip");
        int n = GameFiles.zipFolder(d, zip, GameFiles.MAX_UPLOAD_BYTES);
        assertEquals(3, n);
        assertEquals(Set.of("GAME.COM", "DATA/MAP.DAT", "DATA/SUB/DEEP.TXT"), entryNames(zip));
        // 打包出來的 ZIP 可以原樣解壓回去
        Path out = GameFiles.extractZip(zip, tmp.newFolder("cache").toPath());
        assertTrue(Files.isRegularFile(out.resolve("DATA/SUB/DEEP.TXT")));
    }

    @Test
    public void zipFolderIsDeterministicAndSkipsItself() throws Exception {
        Path d = gameFolder("Pal");
        Path a = d.resolve("self.zip"); // 輸出檔就放在資料夾裡也不能把自己打進去
        GameFiles.zipFolder(d, a, GameFiles.MAX_UPLOAD_BYTES);
        assertFalse(entryNames(a).contains("self.zip"));
        Path b = tmp.getRoot().toPath().resolve("b.zip");
        Files.delete(a);
        GameFiles.zipFolder(d, b, GameFiles.MAX_UPLOAD_BYTES);
        GameFiles.zipFolder(d, a, GameFiles.MAX_UPLOAD_BYTES);
        assertEquals(entryNames(b), entryNames(a));
        assertEquals(Set.of("GAME.COM", "DATA/MAP.DAT", "DATA/SUB/DEEP.TXT"), entryNames(b));
    }

    @Test
    public void zipFolderRejectsMissingAndEmptyAndJunkOnly() throws Exception {
        Path zip = tmp.getRoot().toPath().resolve("x.zip");
        try {
            GameFiles.zipFolder(tmp.getRoot().toPath().resolve("nope"), zip, 1024);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("找不到資料夾"));
        }
        Path empty = tmp.newFolder("empty").toPath();
        try {
            GameFiles.zipFolder(empty, zip, 1024);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("沒有可上傳"));
        }
        Path junk = tmp.newFolder("junk").toPath();
        Files.write(junk.resolve(".DS_Store"), new byte[] {1});
        Files.write(junk.resolve("THUMBS.DB"), new byte[] {1});
        try {
            GameFiles.zipFolder(junk, zip, 1024);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("沒有可上傳"));
        }
        assertFalse("失敗不留半成品", Files.exists(zip));
    }

    @Test
    public void zipFolderStopsAtSizeLimit() throws Exception {
        Path d = tmp.newFolder("big").toPath();
        byte[] noise = new byte[64 * 1024];
        new java.util.Random(1).nextBytes(noise); // 亂數壓不掉
        try (OutputStream os = Files.newOutputStream(d.resolve("BIG.DAT"))) {
            for (int i = 0; i < 4; i++) {
                os.write(noise);
            }
        }
        Path zip = tmp.getRoot().toPath().resolve("big.zip");
        try {
            GameFiles.zipFolder(d, zip, 100 * 1024);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("超過單款上限"));
        }
        assertFalse(Files.exists(zip));
    }

    @Test
    public void isJunkRecognisesSystemFiles() {
        for (String n : new String[] {".DS_Store", "__MACOSX", "Thumbs.db", "desktop.ini", "._foo", GameFiles.DONE_MARKER}) {
            assertTrue(n, GameFiles.isJunk(n));
        }
        for (String n : new String[] {"GAME.EXE", "DATA", "readme.txt"}) {
            assertFalse(n, GameFiles.isJunk(n));
        }
    }

    @Test
    public void uploadButtonEnabledForMountedFolderAndZip() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        RecordingGames games = new RecordingGames();
        Path d = gameFolder("Pal");
        DosPanel p = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            assertNull(p.currentUploadSource());
            assertFalse(p.cloudUploadButton.isEnabled());
            assertEquals("上傳目前遊戲", p.cloudUploadButton.getText());
            p.mountFolder(d, false);
            assertEquals(d, p.currentUploadSource());
            assertTrue(p.cloudUploadButton.isEnabled());
        });
        Path zip = tmp.getRoot().toPath().resolve("Zip Game.zip");
        TestSupport.zip(zip, new String[] {"HELLO.COM"}, new byte[][] {TestSupport.helloCom("Z")});
        SwingUtilities.invokeAndWait(() -> {
            p.mountZip(zip, false);
            assertEquals(zip, p.currentUploadSource());
            assertTrue(p.cloudUploadButton.isEnabled());
            p.dispose();
        });
    }

    @Test
    public void uploadingFolderPacksUploadsAndCleansTempZip() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        RecordingGames games = new RecordingGames();
        Path d = gameFolder("Pal");
        DosPanel p = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            p.mountFolder(d, false);
            p.uploadCurrentGame();
        });
        assertEquals(List.of("upload:pal:Pal"), games.calls);
        assertEquals(List.of(Set.of("GAME.COM", "DATA/MAP.DAT", "DATA/SUB/DEEP.TXT")), games.entries);
        Path tmpZip = games.sources.get(0);
        assertFalse("暫存 ZIP 要清掉", Files.exists(tmpZip));
        try (Stream<Path> s = Files.list(dataDir)) {
            assertEquals(0, s.filter(f -> f.getFileName().toString().startsWith("upload-")).count());
        }
        // 上傳的檔案也進了本機快取，清單刷新
        assertTrue(Files.isRegularFile(DosCloudGames.cacheFile(dataDir, "pal")));
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("pal", p.selectedGame().id);
            assertEquals("Pal", p.selectedGame().name);
            assertTrue(p.libraryStatusText(), p.libraryStatusText().startsWith("已上傳 Pal"));
            assertFalse(p.libraryBusy());
            assertTrue(p.cloudUploadButton.isEnabled());
            p.dispose();
        });
    }

    @Test
    public void failedUploadStillCleansTempZipAndReportsQuietly() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        RecordingGames games = new RecordingGames();
        games.fail = true;
        Path d = gameFolder("Pal");
        DosPanel p = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            p.mountFolder(d, false);
            p.uploadCurrentGame();
            assertTrue(p.libraryStatusText(), p.libraryStatusText().startsWith("上傳失敗：連不上"));
            assertFalse(p.libraryBusy());
            p.dispose();
        });
        assertFalse(Files.exists(games.sources.get(0)));
        assertFalse(Files.exists(DosCloudGames.cacheFile(dataDir, "pal")));
    }

    @Test
    public void emptyFolderGuardShowsStatusWithoutUploading() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        RecordingGames games = new RecordingGames();
        Path empty = tmp.newFolder("Empty").toPath();
        DosPanel p = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            p.mountFolder(empty, false);
            p.uploadCurrentGame();
            assertTrue(p.libraryStatusText(), p.libraryStatusText().contains("沒有可上傳的檔案"));
            assertFalse(p.libraryBusy());
            p.dispose();
        });
        assertTrue(games.calls.isEmpty());
        try (Stream<Path> s = Files.list(dataDir)) {
            assertEquals(0, s.filter(f -> f.getFileName().toString().startsWith("upload-")).count());
        }
    }

    @Test
    public void folderRemovedAfterMountReportsMissing() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        RecordingGames games = new RecordingGames();
        Path d = gameFolder("Gone");
        DosPanel p = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            p.mountFolder(d, false);
        });
        GameFiles.deleteTree(d);
        SwingUtilities.invokeAndWait(() -> {
            assertNull(p.currentUploadSource()); // 資料夾不見了就不能傳
            p.uploadCurrentGame();
            assertTrue(p.libraryStatusText(), p.libraryStatusText().contains("找不到 Gone"));
            assertFalse(p.libraryBusy());
            p.dispose();
        });
        assertTrue(games.calls.isEmpty());
    }

    @Test
    public void folderGameNameUsesFolderName() {
        assertEquals("Pal", DosPanel.folderGameName(java.nio.file.Paths.get("/x/y/Pal")));
        assertEquals("遊戲", DosPanel.folderGameName(java.nio.file.Paths.get("/")));
        assertNotNull(DosPanel.folderGameName(java.nio.file.Paths.get("rel")));
    }

    private static void layout(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layout((Container) k);
            }
        }
    }

    private static void render(DosPanel p, int w, int h, String name) throws IOException {
        p.setSize(new Dimension(w, h));
        layout(p);
        layout(p);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        p.printAll(g);
        g.dispose();
        Path d = java.nio.file.Paths.get("target", "shots-1697");
        Files.createDirectories(d);
        ImageIO.write(img, "png", d.resolve(name).toFile());
        Rectangle r = javax.swing.SwingUtilities.convertRectangle(p.cloudUploadButton.getParent(),
                p.cloudUploadButton.getBounds(), p);
        assertTrue("上傳按鈕溢出：" + r, r.x >= 0 && r.x + r.width <= w);
        assertTrue("按鈕文字被截斷", p.cloudUploadButton.getWidth() >= p.cloudUploadButton.getPreferredSize().width);
    }

    /** 截圖到 target/shots-1697：一般寬度與窄視窗，遊戲庫列掛載資料夾後可上傳。 */
    @Test
    public void screenshotsLibraryPageWideAndNarrow() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        RecordingGames games = new RecordingGames();
        Path d = gameFolder("Pal");
        DosPanel p = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            try {
                p.refreshLibrary();
                p.mountFolder(d, false);
                assertTrue(p.cloudUploadButton.isEnabled());
                render(p, 900, 560, "library-folder-wide.png");
                render(p, 520, 560, "library-folder-narrow.png");
                p.uploadCurrentGame();
                render(p, 900, 560, "library-after-upload.png");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            } finally {
                p.dispose();
            }
        });
    }
}
