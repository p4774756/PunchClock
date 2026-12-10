package com.example.plugin.gb;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1668 面板：預設靜音、點畫面才開始、分頁隱藏自動暫停並寫回 .sav、雲端存檔槽 gb-&lt;romKey&gt;、離線不出錯。 */
public class GbPanelTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 假的雲端存檔槽。 */
    static final class FakeSaves implements SaveRemote {
        final Map<String, byte[]> slots = new ConcurrentHashMap<>();
        final List<String> calls = new CopyOnWriteArrayList<>();
        volatile boolean offline;
        volatile String profile = "default";

        @Override
        public boolean available() {
            return true;
        }

        private void check(String call) throws IOException {
            calls.add(call);
            if (offline) {
                throw new IOException("連不上");
            }
        }

        @Override
        public Meta info(String slot) throws IOException {
            check("info:" + slot);
            byte[] b = slots.get(profile + "/" + slot);
            return b == null ? null : new Meta(b.length, 1, GbCloudSaves.sha256(b));
        }

        @Override
        public byte[] download(String slot) throws IOException {
            check("download:" + slot);
            return slots.get(profile + "/" + slot);
        }

        @Override
        public Meta upload(String slot, byte[] zip) throws IOException {
            check("upload:" + slot);
            slots.put(profile + "/" + slot, zip);
            return new Meta(zip.length, 2, GbCloudSaves.sha256(zip));
        }

        @Override
        public SaveRemote forProfile(String name) {
            profile = SaveRemote.profileKey(name);
            return this;
        }
    }

    private GbPanel panel(Path dataDir, SaveRemote saves) throws Exception {
        GbPanel[] h = new GbPanel[1];
        SwingUtilities.invokeAndWait(() -> h[0] = new GbPanel(dataDir, PluginSettings.inDir(dataDir), s -> { },
                TestRoms.SYNC, saves, GameRemote.NONE));
        return h[0];
    }

    private static void waitFor(java.util.function.BooleanSupplier cond) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (!cond.getAsBoolean() && System.currentTimeMillis() < end) {
            Thread.sleep(10);
        }
    }

    @Test
    public void loadsPausedThenClickResumesAndHidePausesAndFlushes() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        Path rom = TestRoms.write(tmp.getRoot().toPath().resolve("Sram Test.gb"),
                TestRoms.sramWriter("SRAMTEST", false, 0x5A));
        GbPanel p = panel(dataDir, SaveRemote.NONE);
        SwingUtilities.invokeAndWait(() -> {
            assertFalse("預設靜音", p.soundBox.isSelected());
            assertFalse(p.sound().enabled());
            assertFalse(p.uploadButton.isEnabled());
            assertFalse(p.libraryLabel.isShowing());
            p.openRom(rom, true);
            assertNotNull(p.engine());
            assertEquals("sram_test", p.romKey());
            assertTrue("沒點畫面前不會自己跑", p.engine().isPaused());
            assertTrue(p.statusText(), p.statusText().contains("點畫面開始"));
            p.resumeFromClick();
            assertFalse(p.engine().isPaused());
        });
        waitFor(() -> p.battery() != null && p.battery().isDirty());
        SwingUtilities.invokeAndWait(() -> {
            p.hostPause("分頁不在前景，已暫停");
            assertTrue(p.engine().isPaused());
            assertTrue(p.isHostPaused());
        });
        Path sav = GbCloudSaves.savFile(dataDir, "sram_test");
        waitFor(() -> Files.isRegularFile(sav));
        assertEquals(0x5A, Files.readAllBytes(sav)[0] & 0xff);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("繼續", p.pauseButton.getText());
            p.togglePause();             // 暫停中按 P＝繼續
            assertFalse(p.engine().isPaused());
            p.togglePause();
            assertTrue(p.engine().isPaused());
            assertTrue(p.isUserPaused());
            GbEngine e = p.engine();
            p.dispose();
            assertNull(p.engine());
            assertFalse(e.isAlive());
        });
        // 記得上次的 ROM，下次開面板可直接點畫面繼續
        GbPanel again = panel(dataDir, SaveRemote.NONE);
        SwingUtilities.invokeAndWait(() -> {
            assertNull(again.engine());
            assertTrue(again.sourceLabel.getText().contains("Sram Test.gb"));
            again.resumeFromClick();
            assertNotNull(again.engine());
            assertFalse(again.engine().isPaused());
            again.dispose();
        });
    }

    @Test
    public void cloudSaveUsesGbSlotAndRestoresWithBackup() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        Path rom = TestRoms.write(tmp.getRoot().toPath().resolve("Zelda DX.gbc"),
                TestRoms.sramWriter("ZELDA", true, 0x11));
        FakeSaves saves = new FakeSaves();
        GbPanel p = panel(dataDir, saves);
        SwingUtilities.invokeAndWait(() -> {
            p.openRom(rom, false);
            p.resumeFromClick();
        });
        waitFor(() -> p.battery().isDirty());
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(p.uploadButton.isEnabled());
            assertFalse("執行中不能下載", p.pullButton.isEnabled());
            p.uploadProgress(false);
            assertTrue(p.statusText(), p.statusText().contains("已上傳"));
        });
        assertEquals(List.of("upload:gb-zelda_dx"), saves.calls);
        byte[] zip = saves.slots.get("default/gb-zelda_dx");
        assertEquals(0x11, GbCloudSaves.extract(zip)[0] & 0xff);

        // 別台電腦改了雲端存檔 → 結束後下載蓋回本機，原檔先備份
        byte[] other = new byte[0x2000];
        other[0] = 0x77;
        Path otherSav = TestRoms.write(tmp.getRoot().toPath().resolve("o/zelda_dx.sav"), other);
        saves.slots.put("default/gb-zelda_dx", GbCloudSaves.bundle(otherSav, "zelda_dx"));
        SwingUtilities.invokeAndWait(() -> {
            p.stopGame(true);
            assertTrue(p.pullButton.isEnabled());
            p.pullProgress();
            assertTrue(p.statusText(), p.statusText().contains("已從雲端還原"));
        });
        Path sav = GbCloudSaves.savFile(dataDir, "zelda_dx");
        assertArrayEquals(other, Files.readAllBytes(sav));
        try (java.util.stream.Stream<Path> s = Files.list(dataDir.resolve(GbCloudSaves.BACKUP_DIR))) {
            assertEquals(1, s.count());
        }

        // 換存檔槽：上傳到 profile/slot
        SwingUtilities.invokeAndWait(() -> {
            p.profileField.setText("小明");
            p.profileChanged();
            p.uploadProgress(false);
        });
        assertTrue(saves.slots.containsKey(SaveRemote.profileKey("小明") + "/gb-zelda_dx"));
        SwingUtilities.invokeAndWait(p::dispose);
    }

    @Test
    public void offlineCloudFailsQuietlyInStatusOnly() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        Path rom = TestRoms.write(tmp.getRoot().toPath().resolve("off.gb"), TestRoms.sramWriter("OFF", false, 1));
        FakeSaves saves = new FakeSaves();
        saves.offline = true;
        GbPanel p = panel(dataDir, saves);
        SwingUtilities.invokeAndWait(() -> {
            p.openRom(rom, false);
            p.resumeFromClick();
        });
        waitFor(() -> p.battery().isDirty());
        SwingUtilities.invokeAndWait(() -> {
            p.uploadProgress(false);
            assertTrue(p.statusText(), p.statusText().contains("雲端同步失敗"));
            assertFalse(p.syncing());
            assertTrue(p.uploadButton.isEnabled());
            // 遊戲照跑
            assertFalse(p.engine().isPaused());
            p.dispose();
        });
        // 本機存檔照樣寫回
        assertTrue(Files.isRegularFile(GbCloudSaves.savFile(dataDir, "off")));
    }

    @Test
    public void noCloudMeansButtonsDisabledAndNoCalls() throws Exception {
        Path dataDir = tmp.newFolder("data").toPath();
        GbPanel p = panel(dataDir, SaveRemote.NONE);
        SwingUtilities.invokeAndWait(() -> {
            p.uploadProgress(false);
            assertTrue(p.statusText().contains("請先開啟"));
            assertFalse(p.uploadButton.isEnabled());
            assertFalse(p.pullButton.isEnabled());
            assertFalse(p.profileField.isEnabled());
            assertEquals(GbPanel.TIP_CLOUD_OFF, p.uploadButton.getToolTipText());
            p.dispose();
        });
    }

    @Test
    public void cloudSaveBundleRoundTripAndZipSlip() throws Exception {
        Path root = tmp.getRoot().toPath();
        assertEquals("gb-tetris", GbCloudSaves.slotFor("tetris"));
        assertTrue(GbCloudSaves.slotFor("x".repeat(100)).length() <= 64);
        assertNull(GbCloudSaves.bundle(root.resolve("none.sav"), "none"));
        byte[] data = {1, 2, 3};
        Path sav = TestRoms.write(root.resolve("a.sav"), data);
        assertArrayEquals(data, GbCloudSaves.extract(GbCloudSaves.bundle(sav, "a")));
        Path evil = TestRoms.zip(root.resolve("evil.zip"), new String[] {"../../x.sav"}, new byte[][] {data});
        try {
            GbCloudSaves.extract(Files.readAllBytes(evil));
            org.junit.Assert.fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("不安全"));
        }
        Path empty = TestRoms.zip(root.resolve("empty.zip"), new String[] {"a.txt"}, new byte[][] {data});
        try {
            GbCloudSaves.extract(Files.readAllBytes(empty));
            org.junit.Assert.fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("沒有 .sav"));
        }
    }
}
