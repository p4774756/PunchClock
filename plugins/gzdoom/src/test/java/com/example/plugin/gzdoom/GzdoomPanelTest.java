package com.example.plugin.gzdoom;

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
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * #1727 毀滅戰士分頁：匯入 IWAD、下載 Freedoom、第一次啟動自動下載引擎、啟動參數、取消下載、雲端存檔上傳／還原，
 * 以及截圖（target/shots-1727）。
 */
public class GzdoomPanelTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static <T> T onEdt(Callable<T> c) throws Exception {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                out.set(c.call());
            } catch (Exception e) {
                err.set(e);
            }
        });
        if (err.get() != null) {
            throw err.get();
        }
        return out.get();
    }

    private final class Rig {
        final Path dataDir;
        final PluginSettings settings;
        final TestSupport.FakeNet net = new TestSupport.FakeNet();
        final TestSupport.FakeLauncher launcher = new TestSupport.FakeLauncher();
        final TestSupport.FakeRemote remote = new TestSupport.FakeRemote();
        final EngineInstaller installer;
        GzdoomPanel panel;

        Rig(Platform platform) throws IOException {
            dataDir = tmp.newFolder("data").toPath();
            settings = PluginSettings.inDir(dataDir);
            installer = new EngineInstaller(tmp.getRoot().toPath().resolve("home"), platform, net,
                    new TestSupport.FakeRunner());
            net.files.put(EngineInstaller.WINDOWS_ASSET.url, TestSupport.windowsEngineZip());
            net.files.put(EngineInstaller.MAC_ASSET.url, TestSupport.macEngineZip());
            net.files.put(Freedoom.URL, TestSupport.freedoomZip());
        }

        GzdoomPanel build(GzdoomPanel.Background bg, SaveRemote r) throws Exception {
            panel = onEdt(() -> {
                GzdoomPanel p = new GzdoomPanel(dataDir, settings, s -> { }, bg, r, installer, net, launcher);
                p.zone = ZoneId.of("Asia/Taipei");
                p.clock = () -> 1765440000000L; // 2025-12-11
                return p;
            });
            return panel;
        }
    }

    @Test
    public void freshPanelExplainsWhatToDo() throws Exception {
        Rig rig = new Rig(Platform.MAC_X64);
        GzdoomPanel p = rig.build(TestSupport.SYNC, SaveRemote.NONE);
        onEdt(() -> {
            assertNull(p.selectedIwad());
            assertFalse(p.startButton.isEnabled());
            assertTrue(p.engineLabel.plain().contains("尚未下載"));
            assertFalse("平常不顯示取消", p.cancelButton.isVisible());
            assertTrue(p.windowedBox.isSelected());
            assertTrue(p.muteBox.isSelected());
            assertEquals(GzdoomPanel.TIP_CLOUD_OFF, p.cloudHint.plain());
            p.start();
            assertEquals(GzdoomPanel.NO_IWAD_TEXT, p.statusText());
            return null;
        });
    }

    @Test
    public void freedoomThenFirstStartDownloadsEngineAndLaunches() throws Exception {
        Rig rig = new Rig(Platform.WINDOWS_X64);
        GzdoomPanel p = rig.build(TestSupport.SYNC, SaveRemote.NONE);
        onEdt(() -> {
            p.downloadFreedoom();
            assertEquals("freedoom2.wad", p.selectedIwad().getFileName().toString());
            assertEquals(2, p.iwadBox.getItemCount());
            assertTrue(p.statusText().contains("Freedoom"));
            assertTrue(p.startButton.isEnabled());
            p.start();
            return null;
        });
        assertEquals(1, rig.launcher.started.size());
        List<String> cmd = rig.launcher.started.get(0);
        assertTrue(cmd.get(0).endsWith("gzdoom.exe"));
        assertEquals(p.selectedIwad().toAbsolutePath().toString(), cmd.get(cmd.indexOf("-iwad") + 1));
        assertEquals("0", cmd.get(cmd.indexOf("+vid_fullscreen") + 1));
        assertTrue(Files.readString(rig.installer.home().resolve("gzdoom-syshelper.ini")).contains("vid_fullscreen=false"));
        assertTrue(cmd.contains("-nosound"));
        assertTrue(cmd.get(cmd.indexOf("-savedir") + 1).endsWith(Paths.get("saves", "freedoom2").toString()));
        assertTrue(Files.isDirectory(Paths.get(cmd.get(cmd.indexOf("-savedir") + 1))));
        onEdt(() -> {
            assertTrue(p.isRunning());
            assertTrue(p.stopButton.isEnabled());
            assertFalse(p.startButton.isEnabled());
            assertTrue(p.statusText().contains("獨立視窗"));
            return null;
        });
        rig.launcher.last.exit(0);
        waitFor(() -> !onEdt(p::isRunning));
        onEdt(() -> {
            assertEquals("遊戲已結束", p.statusText());
            return null;
        });
    }

    @Test
    public void importsIwadsAndSwitches() throws Exception {
        Rig rig = new Rig(Platform.MAC_X64);
        Path gog = tmp.newFolder("gog").toPath();
        TestSupport.writeWad(gog.resolve("DOOM.WAD"), "IWAD");
        TestSupport.writeWad(gog.resolve("DOOM2.WAD"), "IWAD");
        Path pwad = TestSupport.writeWad(tmp.getRoot().toPath().resolve("mod.wad"), "PWAD");
        GzdoomPanel p = rig.build(TestSupport.SYNC, SaveRemote.NONE);
        onEdt(() -> {
            p.importWads(List.of(pwad));
            assertTrue(p.statusText(), p.statusText().contains("PWAD"));
            assertNull(p.selectedIwad());
            p.importWads(List.of(gog));
            assertEquals(2, p.iwadBox.getItemCount());
            assertEquals("doom.wad", p.selectedIwad().getFileName().toString());
            assertTrue(p.statusText().contains("已匯入 2 組"));
            p.iwadBox.setSelectedIndex(1);
            assertEquals("doom2.wad", rig.settings.getString(GzdoomPanel.KEY_IWAD, ""));
            return null;
        });
        GzdoomPanel again = rig.build(TestSupport.SYNC, SaveRemote.NONE);
        onEdt(() -> {
            assertEquals("記住上次選的遊戲", "doom2.wad", again.selectedIwad().getFileName().toString());
            return null;
        });
    }

    /** 背景工作另開執行緒、結果回到事件緒（跟主程式一樣），才能在下載中按「取消下載」。 */
    private static final GzdoomPanel.Background ASYNC = new GzdoomPanel.Background() {
        @Override
        public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
            Thread t = new Thread(() -> {
                try {
                    T v = work.call();
                    SwingUtilities.invokeLater(() -> onDone.accept(v));
                } catch (Throwable e) {
                    SwingUtilities.invokeLater(() -> onError.accept(e));
                }
            });
            t.setDaemon(true);
            t.start();
        }
    };

    @Test
    public void cancelEngineDownloadFromStartDoesNotLaunch() throws Exception {
        Rig rig = new Rig(Platform.MAC_X64);
        rig.net.files.put(EngineInstaller.MAC_ASSET.url, new byte[2 * 1024 * 1024]);
        rig.net.stallUrl = EngineInstaller.MAC_ASSET.url;
        TestSupport.writeWad(rig.installer.home().resolve(Iwads.DIR).resolve("doom2.wad"), "IWAD");
        GzdoomPanel p = rig.build(ASYNC, SaveRemote.NONE);
        onEdt(() -> {
            p.start(); // 第一次啟動 → 自動下載引擎
            assertTrue(p.isDownloading());
            assertTrue(p.cancelButton.isVisible());
            assertTrue(p.cancelButton.isEnabled());
            assertFalse(p.startButton.isEnabled());
            assertFalse(p.freedoomButton.isEnabled());
            return null;
        });
        assertTrue(rig.net.stalled.await(5, TimeUnit.SECONDS));
        BufferedImage shot = onEdt(() -> {
            assertFalse(p.startButton.isEnabled());
            assertFalse(p.stopButton.isEnabled());
            return render(p, 720, 520);
        });
        save(shot, "gzdoom-downloading.png");
        onEdt(() -> {
            p.cancelButton.doClick();
            assertEquals(GzdoomPanel.CANCELLING_TEXT, p.cancelButton.getText());
            assertFalse("避免重複點", p.cancelButton.isEnabled());
            return null;
        });
        waitFor(() -> onEdt(() -> !p.isDownloading()));
        onEdt(() -> {
            assertEquals(GzdoomPanel.CANCELLED_TEXT, p.statusText());
            assertFalse(p.cancelButton.isVisible());
            assertTrue("按鈕恢復可用", p.startButton.isEnabled());
            assertTrue(p.engineButton.isEnabled());
            assertTrue(p.freedoomButton.isEnabled());
            return null;
        });
        assertTrue("沒有在取消後啟動遊戲", rig.launcher.started.isEmpty());
        assertNull(rig.installer.executable());
        assertFalse("暫存檔清乾淨", Files.exists(rig.installer.downloadsDir()));
    }

    @Test
    public void cancelFreedoomAndDisposeCancels() throws Exception {
        Rig rig = new Rig(Platform.WINDOWS_X64);
        rig.net.files.put(Freedoom.URL, new byte[1024 * 1024]);
        rig.net.stallUrl = Freedoom.URL;
        GzdoomPanel p = rig.build(ASYNC, SaveRemote.NONE);
        onEdt(() -> {
            p.downloadFreedoom();
            return null;
        });
        assertTrue(rig.net.stalled.await(5, TimeUnit.SECONDS));
        onEdt(() -> {
            p.dispose(); // 停用外掛時一併取消
            return null;
        });
        waitFor(() -> rig.net.stallClosed);
        waitFor(() -> !Files.exists(rig.installer.downloadsDir()));
        assertTrue(Iwads.installed(rig.installer.home().resolve(Iwads.DIR)).isEmpty());
    }

    @Test
    public void cloudSavesUploadOnExitAndRestore() throws Exception {
        Rig rig = new Rig(Platform.WINDOWS_X64);
        Path iwad = TestSupport.writeWad(rig.installer.home().resolve(Iwads.DIR).resolve("doom2.wad"), "IWAD");
        Path zip = tmp.getRoot().toPath().resolve("gzdoom-4-14-2-windows.zip");
        Files.write(zip, TestSupport.windowsEngineZip());
        rig.installer.installArchive(zip, "g4.14.2", zip.getFileName().toString());
        GzdoomPanel p = rig.build(TestSupport.SYNC, rig.remote);
        Path saves = Launch.saveDir(rig.installer.home(), iwad);
        onEdt(() -> {
            assertTrue(p.uploadButton.isEnabled());
            assertEquals("存檔一（空）", p.slotLabel(0));
            assertEquals(SlotInfo.EMPTY_TEXT, p.slotSummaryText());
            p.start();
            return null;
        });
        Files.write(saves.resolve("save00.zds"), new byte[] {1, 2, 3});
        Files.write(saves.resolve("save01.zds"), new byte[] {4, 5});
        Files.write(saves.resolve("junk.txt"), new byte[] {6});
        rig.launcher.last.exit(0);
        waitFor(() -> rig.remote.uploads == 1);
        byte[] cloud = rig.remote.store.get(SaveRemote.DEFAULT_PROFILE + "/gzdoom-doom2");
        assertNotNull(cloud);
        assertEquals(List.of("save00.zds", "save01.zds"), SlotInfo.zipNames(cloud, Launch::isSaveFile));
        waitFor(() -> onEdt(() -> p.slotLabel(0).contains("2 檔")));
        onEdt(() -> {
            assertTrue(p.slotSummaryText(), p.slotSummaryText().contains("save00.zds"));
            p.upload(true, iwad); // 沒變就不重傳
            return null;
        });
        assertEquals(1, rig.remote.uploads);

        // 換到存檔二：空的；手動上傳後再刪本機存檔，下載就能還原
        onEdt(() -> {
            p.profileBox.setSelectedIndex(1);
            p.upload(false);
            assertTrue(p.statusText(), p.statusText().contains("存檔二"));
            return null;
        });
        assertNotNull(rig.remote.store.get("slot-2/gzdoom-doom2"));
        Files.delete(saves.resolve("save00.zds"));
        onEdt(() -> {
            p.pull();
            assertTrue(p.statusText(), p.statusText().contains("還原 2 個存檔"));
            return null;
        });
        assertTrue(Files.exists(saves.resolve("save00.zds")));
        assertFalse("雲端不含遊戲資料", new String(cloud, java.nio.charset.StandardCharsets.ISO_8859_1).contains("doom2.wad"));
    }

    @Test
    public void pullRefusedWhileRunning() throws Exception {
        Rig rig = new Rig(Platform.WINDOWS_X64);
        TestSupport.writeWad(rig.installer.home().resolve(Iwads.DIR).resolve("doom.wad"), "IWAD");
        Path zip = tmp.getRoot().toPath().resolve("gzdoom-4-14-2-windows.zip");
        Files.write(zip, TestSupport.windowsEngineZip());
        rig.installer.installArchive(zip, "g4.14.2", zip.getFileName().toString());
        GzdoomPanel p = rig.build(TestSupport.SYNC, rig.remote);
        onEdt(() -> {
            p.start();
            assertFalse(p.pullButton.isEnabled());
            p.pull();
            assertEquals("請先停止遊戲再下載存檔", p.statusText());
            return null;
        });
        rig.launcher.last.exit(0);
    }

    @Test
    public void writesScreenshots() throws Exception {
        Rig rig = new Rig(Platform.MAC_X64);
        TestSupport.writeWad(rig.installer.home().resolve(Iwads.DIR).resolve("doom2.wad"), "IWAD");
        TestSupport.writeWad(rig.installer.home().resolve(Iwads.DIR).resolve("freedoom1.wad"), "IWAD");
        rig.remote.store.put("default/gzdoom-doom2", SaveBundleFixtures.twoSaves());
        rig.remote.times.put("default/gzdoom-doom2", 1765437840000L);
        GzdoomPanel p = rig.build(TestSupport.SYNC, rig.remote);
        save(onEdt(() -> render(p, 720, 520)), "gzdoom-ready.png");
        save(onEdt(() -> render(p, 420, 640)), "gzdoom-narrow.png");
        onEdt(() -> {
            assertTrue(p.slotLabel(0), p.slotLabel(0).contains("2 檔"));
            return null;
        });
    }

    // ---- 小工具 ----

    interface Check {
        boolean ok() throws Exception;
    }

    static void waitFor(Check c) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            SwingUtilities.invokeAndWait(() -> { });
            if (c.ok()) {
                return;
            }
            Thread.sleep(20);
        }
        assertTrue("等太久", c.ok());
    }

    private static void invalidateAll(Container c) {
        c.invalidate();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                invalidateAll((Container) k);
            }
        }
    }

    private static void layout(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layout((Container) k);
            }
        }
    }

    static BufferedImage render(Container p, int w, int h) {
        p.setSize(new Dimension(w, h));
        for (int i = 0; i < 4; i++) {
            invalidateAll(p); // 折行高度依寬度決定，多排幾次才穩定
            p.validate();
            layout(p);
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        p.printAll(g);
        g.dispose();
        return img;
    }

    static void save(BufferedImage img, String name) throws IOException {
        Path dir = Paths.get("target", "shots-1727");
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(name).toFile());
    }
}
