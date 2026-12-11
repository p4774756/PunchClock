package com.example.plugin.dosbox;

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
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1665 DOS 模擬器的私人雲端遊戲庫：快取 sha256 命中不重抓、離線靜默改列本機快取、連網都在背景執行緒。 */
public class Issue1665CloudGameLibraryTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 記錄每次呼叫與是否在事件緒的假雲端。 */
    static final class FakeGames implements GameRemote {
        final Map<String, byte[]> files = new ConcurrentHashMap<>();
        final Map<String, String> names = new ConcurrentHashMap<>();
        final List<String> calls = new CopyOnWriteArrayList<>();
        final List<Boolean> onEdt = new CopyOnWriteArrayList<>();
        volatile boolean offline;
        volatile boolean available = true;

        private void record(String call) throws IOException {
            calls.add(call);
            onEdt.add(SwingUtilities.isEventDispatchThread());
            if (offline) {
                throw new IOException("連不上");
            }
        }

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public List<Game> list() throws IOException {
            record("list");
            List<Game> out = new ArrayList<>();
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                out.add(game(e.getKey()));
            }
            return out;
        }

        Game game(String id) {
            byte[] b = files.get(id);
            return new Game(id, names.getOrDefault(id, id), "zip", b.length, sha(b), 1);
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
            if (progress != null) {
                progress.accept((long) b.length, (long) b.length);
            }
            return game(id);
        }

        @Override
        public Game upload(String id, String name, Path source, BiConsumer<Long, Long> progress) throws IOException {
            record("upload:" + id);
            files.put(id, Files.readAllBytes(source));
            names.put(id, name);
            return game(id);
        }

        @Override
        public boolean delete(String id) throws IOException {
            record("delete:" + id);
            names.remove(id);
            return files.remove(id) != null;
        }
    }

    static String sha(byte[] b) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : h) {
                sb.append(String.format("%02x", x));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] gameZip(Path dir, String msg) throws IOException {
        Path z = dir.resolve("tmp-" + System.nanoTime() + ".zip");
        TestSupport.zip(z, new String[] {"HELLO.COM"}, new byte[][] {TestSupport.helloCom(msg)});
        byte[] b = Files.readAllBytes(z);
        Files.delete(z);
        return b;
    }

    private DosPanel panel(Path dataDir, GameRemote games, DosPanel.Background bg) throws Exception {
        DosPanel[] h = new DosPanel[1];
        SwingUtilities.invokeAndWait(() -> h[0] = new DosPanel(dataDir, PluginSettings.inDir(dataDir), s -> { },
                bg, SaveRemote.NONE, games));
        return h[0];
    }

    @Test
    public void cacheHitMountsWithoutDownloading() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        FakeGames games = new FakeGames();
        byte[] zip = gameZip(tmp.getRoot().toPath(), "HI");
        games.files.put("hello", zip);
        games.names.put("hello", "哈囉");
        // 本機快取已經是同一份
        Path cache = DosCloudGames.cacheFile(dataDir, "hello");
        Files.createDirectories(cache.getParent());
        Files.write(cache, zip);

        DosPanel p = panel(dataDir, games, TestSupport.SYNC);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            assertTrue(p.libraryOnline());
            assertEquals("哈囉", p.selectedGame().name);
            p.openFromCloud();
        });
        assertEquals(List.of("list"), games.calls);
        SwingUtilities.invokeAndWait(() -> {
            assertNotNull(p.mountDir());
            assertTrue(p.programs().contains("HELLO.COM"));
            assertTrue(p.libraryStatusText(), p.libraryStatusText().contains("本機已是最新版"));
            p.dispose();
        });
    }

    @Test
    public void staleCacheIsRedownloaded() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        FakeGames games = new FakeGames();
        byte[] fresh = gameZip(tmp.getRoot().toPath(), "NEW");
        games.files.put("hello", fresh);
        Path cache = DosCloudGames.cacheFile(dataDir, "hello");
        Files.createDirectories(cache.getParent());
        Files.write(cache, gameZip(tmp.getRoot().toPath(), "OLD"));

        DosPanel p = panel(dataDir, games, TestSupport.SYNC);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            p.openFromCloud();
        });
        assertEquals(List.of("list", "download:hello"), games.calls);
        assertEquals(sha(fresh), DosCloudGames.sha256(cache));
        SwingUtilities.invokeAndWait(() -> {
            assertNotNull(p.mountDir());
            p.dispose();
        });
    }

    @Test
    public void offlineFallsBackToLocalCacheQuietly() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        FakeGames games = new FakeGames();
        byte[] zip = gameZip(tmp.getRoot().toPath(), "HI");
        Path cache = DosCloudGames.cacheFile(dataDir, "hello");
        Files.createDirectories(cache.getParent());
        Files.write(cache, zip);
        DosCloudGames.remember(dataDir, new GameRemote.Game("hello", "哈囉", "zip", zip.length, sha(zip), 1));
        games.offline = true;

        DosPanel p = panel(dataDir, games, TestSupport.SYNC);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            assertFalse(p.libraryOnline());
            assertEquals(DosPanel.LIBRARY_OFFLINE, p.libraryStatusText());
            assertEquals("哈囉", p.selectedGame().name);
            assertFalse(p.cloudUploadButton.isEnabled());
            assertFalse(p.cloudDeleteButton.isEnabled());
            assertTrue(p.cloudOpenButton.isEnabled());
            p.openFromCloud();
        });
        assertEquals(List.of("list"), games.calls); // 離線時不再嘗試下載
        SwingUtilities.invokeAndWait(() -> {
            assertNotNull(p.mountDir());
            p.dispose();
        });
    }

    @Test
    public void libraryHiddenWithoutCloudConnection() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        FakeGames games = new FakeGames();
        games.available = false;
        DosPanel p = panel(dataDir, games, TestSupport.SYNC);
        DosPanel old = panel(tmp.newFolder("data2").toPath(), GameRemote.NONE, TestSupport.SYNC);
        SwingUtilities.invokeAndWait(() -> {
            p.refreshLibrary();
            assertFalse(p.cloudOpenButton.isEnabled());
            assertFalse(p.libraryLabel.getParent().isVisible());
            assertFalse(old.libraryLabel.getParent().isVisible());
            p.dispose();
            old.dispose();
        });
        assertTrue(games.calls.isEmpty());
        // 舊主程式（沒有 API）時 from() 也是不能用
        assertFalse(GameRemote.from(null).available());
    }

    @Test
    public void uploadDeleteRoundTripRunsOffEdt() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        FakeGames games = new FakeGames();
        Path zip = tmp.getRoot().toPath().resolve("Pal Game.zip");
        TestSupport.zip(zip, new String[] {"HELLO.COM"}, new byte[][] {TestSupport.helloCom("PAL")});

        CountDownLatch[] pending = {null};
        DosPanel.Background threaded = new DosPanel.Background() {
            @Override
            public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
                CountDownLatch l = pending[0];
                Thread t = new Thread(() -> {
                    assertFalse(SwingUtilities.isEventDispatchThread());
                    try {
                        T v = work.call();
                        SwingUtilities.invokeLater(() -> {
                            if (onDone != null) {
                                onDone.accept(v);
                            }
                            if (l != null) {
                                l.countDown();
                            }
                        });
                    } catch (Throwable e) {
                        SwingUtilities.invokeLater(() -> {
                            if (onError != null) {
                                onError.accept(e);
                            }
                            if (l != null) {
                                l.countDown();
                            }
                        });
                    }
                });
                t.start();
            }
        };
        DosPanel p = panel(dataDir, games, threaded);
        // refresh
        runAndWait(pending, p::refreshLibrary);
        // 掛上 ZIP（解壓也在背景）
        runAndWait(pending, () -> p.mountZip(zip, false));
        SwingUtilities.invokeAndWait(() -> assertTrue(p.cloudUploadButton.isEnabled()));
        runAndWait(pending, p::uploadCurrentGame);
        assertTrue(games.files.containsKey("pal_game"));
        assertEquals("Pal Game", games.names.get("pal_game"));
        // 上傳的檔案也進了快取
        assertTrue(Files.isRegularFile(DosCloudGames.cacheFile(dataDir, "pal_game")));
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("pal_game", p.selectedGame().id);
            assertFalse(p.libraryBusy());
            // 第一次按刪除只是確認，不呼叫雲端
            p.deleteSelected();
            assertEquals("確定刪除？", p.cloudDeleteButton.getText());
        });
        assertFalse(games.calls.contains("delete:pal_game"));
        runAndWait(pending, p::deleteSelected);
        assertFalse(games.files.containsKey("pal_game"));
        SwingUtilities.invokeAndWait(() -> {
            assertNull(p.selectedGame());
            p.dispose();
        });
        assertEquals(List.of("list", "upload:pal_game", "delete:pal_game"), games.calls);
        for (Boolean edt : games.onEdt) {
            assertFalse("雲端呼叫不能在事件緒", edt);
        }
    }

    private static void runAndWait(CountDownLatch[] pending, Runnable action) throws Exception {
        CountDownLatch l = new CountDownLatch(1);
        pending[0] = l;
        SwingUtilities.invokeAndWait(action);
        assertTrue("背景工作逾時", l.await(20, TimeUnit.SECONDS));
        pending[0] = null;
        SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    public void suggestIdMatchesCoreRules() {
        assertEquals("pal", GameRemote.suggestId("PAL.ZIP"));
        assertEquals("pal_game", GameRemote.suggestId("Pal Game.zip"));
        assertTrue(GameRemote.suggestId("仙劍.zip").startsWith("g-"));
        assertTrue(DosCloudGames.isValidId(GameRemote.suggestId("../../x.zip")));
    }

    @Test
    public void cachedIdOnlyForFilesInCacheDir() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        assertEquals("abc", DosCloudGames.cachedId(dataDir, DosCloudGames.cacheFile(dataDir, "abc")));
        assertNull(DosCloudGames.cachedId(dataDir, tmp.getRoot().toPath().resolve("abc.zip")));
        try {
            DosCloudGames.cacheFile(dataDir, "../x");
            org.junit.Assert.fail();
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void coreBridgeUsesPluginApiByReflection() throws Exception {
        Path dl = tmp.getRoot().toPath().resolve("dl/x.zip");
        List<String> seen = new CopyOnWriteArrayList<>();
        com.example.plugin.CloudGames core = new com.example.plugin.CloudGames() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public List<com.example.plugin.CloudGameInfo> list(String platform) {
                seen.add("list:" + platform);
                return List.of(new com.example.plugin.CloudGameInfo("x", "某遊戲", "zip", 3, "ab", 5));
            }

            @Override
            public com.example.plugin.CloudGameInfo download(String platform, String id, Path target,
                                                             BiConsumer<Long, Long> progress) throws IOException {
                seen.add("download:" + platform + "/" + id);
                return id.equals("x") ? new com.example.plugin.CloudGameInfo(id, "某遊戲", "zip", 3, "ab", 5) : null;
            }

            @Override
            public com.example.plugin.CloudGameInfo upload(String platform, String id, String name, Path source,
                                                           BiConsumer<Long, Long> progress) {
                seen.add("upload:" + platform + "/" + id + "/" + name);
                return new com.example.plugin.CloudGameInfo(id, name, "zip", 3, "cd", 6);
            }

            @Override
            public boolean delete(String platform, String id) throws IOException {
                throw new IOException("連不上");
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
        assertEquals("某遊戲", r.list().get(0).name);
        assertEquals("ab", r.download("x", dl, null).sha256);
        assertNull(r.download("y", dl, null));
        assertEquals("cd", r.upload("x", "名", dl, null).sha256);
        try {
            r.delete("x");
            org.junit.Assert.fail();
        } catch (IOException e) {
            assertEquals("連不上", e.getMessage());
        }
        assertEquals(List.of("list:dos", "download:dos/x", "download:dos/y", "upload:dos/x/名"), seen);
    }
}
