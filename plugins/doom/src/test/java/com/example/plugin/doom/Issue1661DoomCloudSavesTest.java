package com.example.plugin.doom;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1661 Doom 雲端存檔：打包、zip-slip 防護、離線靜默降級、雲端讀寫不在事件緒。 */
public class Issue1661DoomCloudSavesTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    /** 記錄在哪條執行緒被呼叫的假雲端。 */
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
            return b == null ? null : new Meta(b.length, 1, DoomCloudSaves.sha256(b));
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
            return new Meta(zip.length, 2, DoomCloudSaves.sha256(zip));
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

    @Test
    public void slotNameFollowsWad() {
        assertEquals("doom-freedoom1", DoomCloudSaves.slotFor(Path.of("/x/wads/freedoom1.wad")));
        assertEquals("doom-doom2", DoomCloudSaves.slotFor(Path.of("DOOM2.WAD")));
        assertEquals("doom-my_game_", DoomCloudSaves.slotFor(Path.of("my game!.wad")));
        assertEquals("doom-wad", DoomCloudSaves.slotFor(Path.of("...wad")));
        assertNull(DoomCloudSaves.slotFor(null));
        String longName = DoomCloudSaves.slotFor(Path.of("a".repeat(200) + ".wad"));
        assertTrue(longName.length() <= 64);
        assertTrue(longName.matches("[A-Za-z0-9._-]{1,64}"));
    }

    @Test
    public void bundlesOnlySavesAndConfig() throws Exception {
        Path engine = folder.newFolder("engine").toPath();
        assertNull("沒有存檔不上傳", DoomCloudSaves.bundle(engine));
        Files.writeString(engine.resolve("default.cfg"), "key_up 72");
        assertNull("只有設定檔也不上傳", DoomCloudSaves.bundle(engine));
        Files.writeString(engine.resolve("doomsav0.dsg"), "slot zero");
        Files.writeString(engine.resolve("doomsav5.dsg"), "slot five");
        Files.writeString(engine.resolve(".doomrc"), "unix cfg");
        Files.writeString(engine.resolve("mochadoom.cfg"), "video");
        Files.writeString(engine.resolve("tranmap.dat"), "cache");
        Files.createDirectories(engine.resolve("doomsav9.dsg.dir"));
        byte[] z = DoomCloudSaves.bundle(engine);
        assertEquals(List.of(".doomrc", "default.cfg", "doomsav0.dsg", "doomsav5.dsg"), names(z));
        assertArrayEquals("同樣的檔案打包結果一樣（才能比對有沒有變）", z, DoomCloudSaves.bundle(engine));
    }

    @Test
    public void restoreRejectsUnsafeEntriesWithoutTouchingFiles() throws Exception {
        Path engine = folder.newFolder("engine").toPath();
        Path backups = folder.getRoot().toPath().resolve("backup");
        Files.writeString(engine.resolve("doomsav0.dsg"), "mine");
        for (byte[] bad : new byte[][] {
                zip("../doomsav0.dsg", "evil"),
                zip("sub/doomsav0.dsg", "evil"),
                zip("doomsav1.dsg", "ok", "evil.exe", "x"),
                zip("..\\..\\doomsav0.dsg", "evil"),
                zip("/etc/doomsav0.dsg", "evil"),
                zip(),
                "not a zip".getBytes(StandardCharsets.UTF_8)}) {
            try {
                DoomCloudSaves.restore(bad, engine, backups);
                fail("應該拒絕");
            } catch (IOException expected) {
                // ok
            }
        }
        assertEquals("mine", Files.readString(engine.resolve("doomsav0.dsg")));
        assertFalse(Files.exists(engine.resolve("doomsav1.dsg")));
        assertFalse(Files.exists(folder.getRoot().toPath().resolve("doomsav0.dsg")));
        assertFalse("壞檔不會產生備份", Files.exists(backups));
    }

    @Test
    public void restoreBacksUpLocalFilesFirst() throws Exception {
        Path engine = folder.newFolder("engine").toPath();
        Path backups = folder.getRoot().toPath().resolve("backup");
        Files.writeString(engine.resolve("doomsav0.dsg"), "mine");
        List<String> written = DoomCloudSaves.restore(zip("doomsav0.dsg", "cloud", "doomsav1.dsg", "cloud1"),
                engine, backups);
        assertEquals(List.of("doomsav0.dsg", "doomsav1.dsg"), written);
        assertEquals("cloud", Files.readString(engine.resolve("doomsav0.dsg")));
        try (Stream<Path> s = Files.list(backups)) {
            Path b = s.findFirst().orElseThrow();
            assertEquals("mine", Files.readString(b.resolve("doomsav0.dsg")));
        }
    }

    private DoomPanel panel(Path dir, FakeRemote remote, ExecutorService io) throws Exception {
        DoomPanel[] h = new DoomPanel[1];
        SwingUtilities.invokeAndWait(() -> h[0] = new DoomPanel(dir, PluginSettings.inDir(dir), s -> { },
                remote, io));
        return h[0];
    }

    private static void drain(ExecutorService io) throws Exception {
        io.submit(() -> { }).get(10, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> { });
    }

    private Path withWad(Path dir) throws IOException {
        Files.createDirectories(WadFiles.wadDir(dir));
        Files.write(WadFiles.freedoom(dir), WadAndDownloadTest.fakeWad("IWAD", 64));
        return WadFiles.freedoom(dir);
    }

    @Test
    public void uploadAndDownloadRunOffTheEdt() throws Exception {
        Path dir = folder.newFolder("data").toPath();
        withWad(dir);
        FakeRemote remote = new FakeRemote();
        ExecutorService io = Executors.newSingleThreadExecutor();
        DoomPanel p = panel(dir, remote, io);
        Path engine = p.engineDir();
        Files.createDirectories(engine);
        Files.writeString(engine.resolve("doomsav0.dsg"), "progress");

        SwingUtilities.invokeAndWait(() -> {
            assertTrue(p.uploadButton.isEnabled());
            assertTrue(p.pullButton.isEnabled());
            p.uploadProgress(false);
            assertTrue("按下去立刻進入同步中，不在事件緒等網路", p.syncing());
            assertFalse(p.uploadButton.isEnabled());
        });
        drain(io);
        assertTrue(remote.slots.containsKey("doom-freedoom1"));
        assertEquals(List.of("doomsav0.dsg"), names(remote.slots.get("doom-freedoom1")));
        SwingUtilities.invokeAndWait(() -> assertEquals("進度已上傳到雲端", p.statusLabel.getText()));

        // 自動上傳：本機沒變就不傳
        SwingUtilities.invokeAndWait(() -> p.uploadProgress(true));
        drain(io);
        assertEquals(1, remote.uploads);

        // 別台電腦更新了雲端 → 下載還原（本機先備份）
        remote.slots.put("doom-freedoom1", zip("doomsav0.dsg", "from-laptop"));
        SwingUtilities.invokeAndWait(() -> p.pullProgress(false));
        drain(io);
        assertEquals("from-laptop", Files.readString(engine.resolve("doomsav0.dsg")));
        assertTrue(Files.isDirectory(dir.resolve(DoomCloudSaves.BACKUP_DIR)));
        assertFalse(remote.onEdt.isEmpty());
        assertFalse("所有雲端呼叫都不在事件緒", remote.onEdt.contains(Boolean.TRUE));
        p.shutdown();
    }

    @Test
    public void autoUploadDoesNotOverwriteOtherComputersProgress() throws Exception {
        Path dir = folder.newFolder("data").toPath();
        withWad(dir);
        FakeRemote remote = new FakeRemote();
        ExecutorService io = Executors.newSingleThreadExecutor();
        DoomPanel p = panel(dir, remote, io);
        Files.createDirectories(p.engineDir());
        Files.writeString(p.engineDir().resolve("doomsav0.dsg"), "local");
        SwingUtilities.invokeAndWait(() -> p.uploadProgress(false));
        drain(io);
        remote.slots.put("doom-freedoom1", zip("doomsav0.dsg", "other-pc"));
        Files.writeString(p.engineDir().resolve("doomsav0.dsg"), "local-2");
        SwingUtilities.invokeAndWait(() -> p.uploadProgress(true));
        drain(io);
        assertEquals("other-pc 的進度還在", List.of("doomsav0.dsg"), names(remote.slots.get("doom-freedoom1")));
        assertEquals(1, remote.uploads);
        SwingUtilities.invokeAndWait(() -> assertTrue(p.statusLabel.getText().contains("未自動上傳")));
        p.shutdown();
    }

    @Test
    public void autoPullsWhenLocalHasNoSaves() throws Exception {
        Path dir = folder.newFolder("data").toPath();
        withWad(dir);
        FakeRemote remote = new FakeRemote();
        remote.slots.put("doom-freedoom1", zip("doomsav2.dsg", "cloud", "default.cfg", "keys"));
        ExecutorService io = Executors.newSingleThreadExecutor();
        DoomPanel p = panel(dir, remote, io);
        SwingUtilities.invokeAndWait(p::checkCloud);
        drain(io);
        assertEquals("cloud", Files.readString(p.engineDir().resolve("doomsav2.dsg")));
        // 一分鐘內不再重查
        int calls = remote.onEdt.size();
        SwingUtilities.invokeAndWait(p::checkCloud);
        drain(io);
        assertEquals(calls, remote.onEdt.size());
        p.shutdown();
    }

    @Test
    public void offlineOrCloudOffDegradesQuietly() throws Exception {
        Path dir = folder.newFolder("data").toPath();
        withWad(dir);
        FakeRemote remote = new FakeRemote();
        remote.available = false;
        ExecutorService io = Executors.newSingleThreadExecutor();
        DoomPanel p = panel(dir, remote, io);
        Files.createDirectories(p.engineDir());
        Files.writeString(p.engineDir().resolve("doomsav0.dsg"), "local");
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(p.uploadButton.isEnabled());
            assertFalse(p.pullButton.isEnabled());
            assertEquals(DoomPanel.TIP_CLOUD_OFF, p.uploadButton.getToolTipText());
            p.uploadProgress(true);
            p.checkCloud();
            assertEquals("沒開雲端時自動同步完全不出聲", " ", p.statusLabel.getText());
        });
        drain(io);
        assertTrue(remote.onEdt.isEmpty());

        remote.available = true;
        remote.offline = true;
        SwingUtilities.invokeAndWait(p::checkCloud);
        drain(io);
        SwingUtilities.invokeAndWait(() -> assertEquals("離線時檢查雲端不出聲", " ", p.statusLabel.getText()));
        SwingUtilities.invokeAndWait(() -> p.uploadProgress(false));
        drain(io);
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(p.statusLabel.getText().contains("連不上伺服器"));
            assertFalse(p.syncing());
        });
        assertEquals("local", Files.readString(p.engineDir().resolve("doomsav0.dsg")));
        p.shutdown();
    }

    @Test
    public void oldCoreWithoutCloudApiFallsBackToNone() {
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
        };
        assertFalse(SaveRemote.from(ctx).available());
        assertFalse(SaveRemote.from(null).available());
    }
    @Test
    public void bridgesToCoreCloudSavesByReflection() throws Exception {
        Map<String, byte[]> store = new ConcurrentHashMap<>();
        boolean[] on = {true};
        List<String> accounts = new CopyOnWriteArrayList<>();
        com.example.plugin.CloudSaves core = new com.example.plugin.CloudSaves() {
            @Override
            public boolean isAvailable() {
                return on[0];
            }

            @Override
            public List<com.example.plugin.CloudSaveInfo> list() {
                List<com.example.plugin.CloudSaveInfo> out = new ArrayList<>();
                store.forEach((k, v) -> out.add(new com.example.plugin.CloudSaveInfo(k, v.length, 9, "sha-" + k)));
                return out;
            }

            @Override
            public byte[] download(String slot) {
                return store.get(slot);
            }

            @Override
            public com.example.plugin.CloudSaveInfo upload(String slot, byte[] zip) throws IOException {
                if (zip.length > 100) {
                    throw new IOException("存檔太大");
                }
                store.put(slot, zip);
                return new com.example.plugin.CloudSaveInfo(slot, zip.length, 7, "sha-" + slot);
            }

            @Override
            public boolean delete(String slot) {
                return store.remove(slot) != null;
            }

            @Override
            public com.example.plugin.CloudSaves forAccount(String name) {
                accounts.add(name);
                return this;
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
            public com.example.plugin.CloudSaves cloudSaves() {
                return core;
            }
        };
        SaveRemote r = SaveRemote.from(ctx);
        assertTrue(r.available());
        assertNull(r.info("doom-x"));
        assertNull(r.download("doom-x"));
        SaveRemote.Meta m = r.upload("doom-x", new byte[] {1, 2, 3});
        assertEquals(3, m.sizeBytes);
        assertEquals(7, m.updatedAt);
        assertEquals("sha-doom-x", m.sha256);
        assertEquals("sha-doom-x", r.info("doom-x").sha256);
        assertArrayEquals(new byte[] {1, 2, 3}, r.download("doom-x"));
        try {
            r.upload("doom-x", new byte[200]);
            fail();
        } catch (IOException e) {
            assertEquals("核心的 IOException 原樣傳出", "存檔太大", e.getMessage());
        }
        assertTrue("預設槽不呼叫 forAccount", accounts.isEmpty());
        r.forProfile("小明").download("doom-x");
        assertEquals("存檔槽透過反射傳給主程式", List.of("小明"), accounts);
        on[0] = false;
        assertFalse(r.available());
    }
}
