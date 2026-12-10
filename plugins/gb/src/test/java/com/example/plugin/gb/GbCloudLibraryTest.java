package com.example.plugin.gb;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1668 GB 外掛接私人雲端遊戲庫（平台 gb）：快取命中不重抓、副檔名保留、離線改列快取、上傳刪除、反射橋接。 */
public class GbCloudLibraryTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    static final class FakeGames implements GameRemote {
        final Map<String, byte[]> files = new ConcurrentHashMap<>();
        final Map<String, String> exts = new ConcurrentHashMap<>();
        final Map<String, String> names = new ConcurrentHashMap<>();
        final List<String> calls = new CopyOnWriteArrayList<>();
        volatile boolean offline;

        private void record(String call) throws IOException {
            calls.add(call);
            if (offline) {
                throw new IOException("連不上");
            }
        }

        @Override
        public boolean available() {
            return true;
        }

        Game game(String id) {
            byte[] b = files.get(id);
            return new Game(id, names.getOrDefault(id, id), exts.getOrDefault(id, "gb"), b.length, TestRoms.sha(b), 1);
        }

        @Override
        public List<Game> list() throws IOException {
            record("list");
            List<Game> out = new ArrayList<>();
            for (String id : files.keySet()) {
                out.add(game(id));
            }
            return out;
        }

        @Override
        public Game download(String id, Path target, BiConsumer<Long, Long> progress) throws IOException {
            record("download:" + id);
            byte[] b = files.get(id);
            if (b == null) {
                return null;
            }
            Files.createDirectories(target.getParent());
            Files.write(target, b);
            return game(id);
        }

        @Override
        public Game upload(String id, String name, Path source, BiConsumer<Long, Long> progress) throws IOException {
            record("upload:" + id);
            files.put(id, Files.readAllBytes(source));
            names.put(id, name);
            String f = source.getFileName().toString();
            exts.put(id, f.substring(f.lastIndexOf('.') + 1).toLowerCase());
            return game(id);
        }

        @Override
        public boolean delete(String id) throws IOException {
            record("delete:" + id);
            return files.remove(id) != null;
        }
    }

    private GbPanel panel(Path dataDir, GameRemote games) throws Exception {
        GbPanel[] h = new GbPanel[1];
        SwingUtilities.invokeAndWait(() -> h[0] = new GbPanel(dataDir, PluginSettings.inDir(dataDir), s -> { },
                TestRoms.SYNC, SaveRemote.NONE, games));
        return h[0];
    }

    @Test
    public void cacheHitOpensWithoutDownloadAndKeepsExtension() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        FakeGames games = new FakeGames();
        byte[] rom = TestRoms.romOnly("CRYSTAL", true);
        games.files.put("crystal", rom);
        games.exts.put("crystal", "gbc");
        games.names.put("crystal", "水晶版");
        Path cache = GbCloudGames.cacheFile(dataDir, "crystal", "gbc");
        assertTrue(cache.getFileName().toString().endsWith("crystal.gbc"));
        TestRoms.write(cache, rom);
        GbPanel p = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            assertTrue(p.libraryOnline());
            assertEquals("水晶版", p.selectedGame().name);
            p.openFromCloud();
            assertTrue(p.libraryStatusText(), p.libraryStatusText().contains("本機已是最新版"));
            assertNotNull(p.engine());
            assertTrue(p.engine().cartridge().isGbc());
            assertEquals("crystal", p.romKey());
            p.dispose();
        });
        assertEquals(List.of("list"), games.calls);
    }

    @Test
    public void staleCacheDownloadsThenOfflineListsCache() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        FakeGames games = new FakeGames();
        byte[] fresh = TestRoms.romOnly("NEW", false);
        games.files.put("tetris", fresh);
        TestRoms.write(GbCloudGames.cacheFile(dataDir, "tetris", "gb"), TestRoms.romOnly("OLD", false));
        GbPanel p = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            p.openFromCloud();
            assertNotNull(p.engine());
            p.dispose();
        });
        assertEquals(List.of("list", "download:tetris"), games.calls);
        assertEquals(TestRoms.sha(fresh), GbCloudGames.sha256(GbCloudGames.cacheFile(dataDir, "tetris", "gb")));

        games.offline = true;
        GbPanel off = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            off.refreshLibrary();
            assertFalse(off.libraryOnline());
            assertEquals(GbPanel.LIBRARY_OFFLINE, off.libraryStatusText());
            assertEquals("tetris", off.selectedGame().id);
            assertTrue(off.cloudOpenButton.isEnabled());
            assertFalse(off.cloudDeleteButton.isEnabled());
            off.openFromCloud();
            assertNotNull("離線也能開本機快取", off.engine());
            off.dispose();
        });
    }

    @Test
    public void uploadThenTwoClickDelete() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        FakeGames games = new FakeGames();
        Path rom = TestRoms.write(tmp.getRoot().toPath().resolve("My Game.gbc"), TestRoms.romOnly("MINE", true));
        GbPanel p = panel(dataDir, games);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            assertTrue(p.libraryStatusText().contains("還沒有遊戲"));
            p.openRom(rom, false);
            assertTrue(p.cloudUploadButton.isEnabled());
            p.uploadCurrentRom();
            assertEquals("my_game", p.selectedGame().id);
            assertEquals("My Game", p.selectedGame().name);
            p.deleteSelected();
            assertEquals("確定刪除？", p.cloudDeleteButton.getText());
        });
        assertTrue(Files.isRegularFile(GbCloudGames.cacheFile(dataDir, "my_game", "gbc")));
        assertFalse(games.calls.contains("delete:my_game"));
        SwingUtilities.invokeAndWait(() -> {
            p.deleteSelected();
            assertNull(p.selectedGame());
            assertEquals("刪除", p.cloudDeleteButton.getText());
            p.dispose();
        });
        assertEquals(List.of("list", "upload:my_game", "delete:my_game"), games.calls);
        assertTrue(GbCloudGames.cachedGames(dataDir).isEmpty());
    }

    @Test
    public void cacheFileRejectsBadIdsAndCachedIdOnlyInsideCache() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        assertEquals("abc", GbCloudGames.cachedId(dataDir, GbCloudGames.cacheFile(dataDir, "abc", "zip")));
        assertNull(GbCloudGames.cachedId(dataDir, tmp.getRoot().toPath().resolve("abc.gb")));
        assertEquals("gb", GbCloudGames.normExt("exe"));
        try {
            GbCloudGames.cacheFile(dataDir, "../x", "gb");
            org.junit.Assert.fail();
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void coreBridgeUsesGbPlatform() throws Exception {
        List<String> seen = new CopyOnWriteArrayList<>();
        com.example.plugin.CloudGames core = new com.example.plugin.CloudGames() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public List<com.example.plugin.CloudGameInfo> list(String platform) {
                seen.add("list:" + platform);
                return List.of(new com.example.plugin.CloudGameInfo("x", "某遊戲", "gbc", 3, "ab", 5));
            }

            @Override
            public com.example.plugin.CloudGameInfo download(String platform, String id, Path target,
                                                             BiConsumer<Long, Long> progress) {
                seen.add("download:" + platform + "/" + id);
                return null;
            }

            @Override
            public com.example.plugin.CloudGameInfo upload(String platform, String id, String name, Path source,
                                                           BiConsumer<Long, Long> progress) {
                seen.add("upload:" + platform + "/" + id);
                return new com.example.plugin.CloudGameInfo(id, name, "gb", 3, "cd", 6);
            }

            @Override
            public boolean delete(String platform, String id) {
                seen.add("delete:" + platform + "/" + id);
                return true;
            }
        };
        com.example.plugin.PluginContext ctx = new com.example.plugin.PluginContext() {
            @Override
            public java.awt.Window owner() {
                return null;
            }

            @Override
            public void log(String message) {
            }

            @Override
            public void showTab(String tabId) {
            }

            @Override
            public void showCloudSettings() {
            }

            @Override
            public com.example.plugin.CloudGames cloudGames() {
                return core;
            }
        };
        GameRemote r = GameRemote.from(ctx);
        assertTrue(r.available());
        assertEquals("gbc", r.list().get(0).ext);
        assertNull(r.download("x", tmp.getRoot().toPath().resolve("x.gb"), null));
        assertEquals("cd", r.upload("x", "名", tmp.getRoot().toPath().resolve("x.gb"), null).sha256);
        assertTrue(r.delete("x"));
        assertEquals(List.of("list:gb", "download:gb/x", "upload:gb/x", "delete:gb/x"), seen);
        assertFalse(GameRemote.from(null).available());
    }
}
