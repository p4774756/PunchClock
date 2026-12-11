package com.example.plugin.diablo1;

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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1736 暗黑破壞神 1 分頁（沿用 #1701 經典遊戲的流程）：引擎未下載／已就緒／執行中的狀態、第一次啟動自動下載引擎、停止、結束後自動上傳存檔、下載還原存檔，
 * 以及正常與窄視窗截圖（target/shots-1736；有 /workspace/screenshots-1736 時也寫一份）。
 */
public class Diablo1PanelTest {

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
        for (int i = 0; i < 3; i++) {
            layout(p); // 折行高度依寬度決定，多排幾次才穩定
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        p.printAll(g);
        g.dispose();
        return img;
    }

    static void save(BufferedImage img, String name) throws IOException {
        List<Path> dirs = new ArrayList<>();
        dirs.add(Paths.get("target", "shots-1736"));
        Path keep = Paths.get("/workspace/screenshots-1736");
        if (Files.isDirectory(keep)) {
            dirs.add(keep);
        }
        for (Path d : dirs) {
            Files.createDirectories(d);
            ImageIO.write(img, "png", d.resolve(name).toFile());
        }
    }

    static void assertInside(Container root, Component c) {
        if (c == root) {
            for (Component k : root.getComponents()) {
                assertInside(root, k);
            }
            return;
        }
        if (!c.isVisible() || c.getWidth() == 0) {
            return;
        }
        Rectangle r = SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), root);
        assertTrue(c.getClass().getSimpleName() + " 溢出：" + r + " / " + root.getSize(),
                r.x >= 0 && r.x + r.width <= root.getWidth() + 1);
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                assertInside(root, k);
            }
        }
    }

    final class Rig {
        final Path dataDir;
        final Path root;
        final PluginSettings settings;
        final TestSupport.FakeNet net = new TestSupport.FakeNet();
        final TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        final TestSupport.FakeLauncher launcher = new TestSupport.FakeLauncher();
        final TestSupport.FakeRemote remote = new TestSupport.FakeRemote();
        final List<String> logs = new ArrayList<>();
        final EngineInstaller installer;
        Diablo1Panel panel;

        Rig(Platform platform, SaveRemote cloud) throws Exception {
            dataDir = tmp.newFolder("plugins-data", "diablo1").toPath();
            root = tmp.getRoot().toPath().resolve("classic-games");
            settings = PluginSettings.inDir(dataDir);
            installer = new EngineInstaller(root, platform, net, runner);
            panel = onEdt(() -> new Diablo1Panel(dataDir, settings, logs::add, TestSupport.SYNC,
                    cloud == null ? remote : cloud, installer, net, runner, launcher, GameRegistry.all()));
        }

        Rig(Platform platform) throws Exception {
            this(platform, null);
        }

        Path installMacEngine() throws IOException {
            Path bin = root.resolve("devilutionx/engine/devilutionx.app/Contents/MacOS/devilutionx");
            Files.createDirectories(bin.getParent());
            Files.write(bin, new byte[] {1});
            Files.write(root.resolve("devilutionx/engine/.engine.properties"), "version=1.5.5\n".getBytes());
            return bin;
        }

        Path spawnData() throws IOException {
            return TestSupport.mpq(root.resolve("devilutionx/data/spawn.mpq"), 2 * 1024 * 1024);
        }

        void waitStopped() throws Exception {
            for (int i = 0; i < 200 && onEdt(() -> panel.isRunning()); i++) {
                Thread.sleep(10);
            }
            onEdt(() -> null);
        }
    }

    @Test
    public void freshStateShowsEngineNotDownloadedAndNeedsData() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        onEdt(() -> {
            Diablo1Panel p = r.panel;
            assertEquals(DevilutionXGame.ID, p.game().id());
            assertTrue(p.engineLabel.getText(), p.engineLabel.getText().contains("未下載"));
            assertEquals("下載引擎", p.engineButton.getText());
            assertEquals("選擇 MPQ 資料檔…", p.dataButton.getText());
            assertFalse("平常看不到「取消下載」", p.cancelButton.isVisible());
            assertTrue(p.freeButton.isVisible());
            assertFalse("沒資料不能啟動", p.startButton.isEnabled());
            assertFalse(p.stopButton.isEnabled());
            assertTrue("預設視窗化", p.windowedBox.isSelected());
            assertTrue("預設靜音", p.muteBox.isSelected());
            assertEquals("存檔一", p.profileBox.getSelectedItem());
            assertEquals(Diablo1Panel.IDLE_TEXT, p.statusText());
            save(render(p, 960, 600), "diablo1-fresh.png");
            BufferedImage narrow = render(p, 520, 680);
            assertInside(p, p);
            save(narrow, "diablo1-fresh-narrow.png");
            return null;
        });
    }

    @Test
    public void invalidDataIsExplainedOnStatusLine() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        Path wrong = TestSupport.mpq(tmp.newFolder("x").toPath().resolve("music.mpq"), 2 * 1024 * 1024);
        onEdt(() -> {
            r.panel.setData(wrong);
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("請選擇 DIABDAT.MPQ"));
            assertFalse(r.panel.startButton.isEnabled());
            r.panel.start();
            assertTrue(r.launcher.started.isEmpty());
            return null;
        });
        assertEquals("路徑有記住", wrong.toAbsolutePath().toString(), r.settings.getString("diablo1.data", ""));
    }

    @Test
    public void freeDataDownloadSelectsSpawn() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        byte[] data = new byte[2 * 1024 * 1024];
        data[0] = 'M';
        data[1] = 'P';
        data[2] = 'Q';
        data[3] = 0x1A;
        FreeData real = DevilutionXGame.SPAWN;
        // 測試不連網：把官方網址對到假資料，大小與校驗碼不符時一定要拒收
        r.net.files.put(real.urls.get(0), data);
        onEdt(() -> {
            r.panel.downloadFreeData();
            assertTrue(r.panel.statusText(), r.panel.statusText().startsWith("下載" + real.label + "失敗"));
            assertEquals("", r.settings.getString("diablo1.data", ""));
            return null;
        });
    }

    @Test
    public void firstStartDownloadsEngineThenLaunchesWithIniAndStops() throws Exception {
        Rig r = new Rig(Platform.WINDOWS_X64);
        r.net.texts.put(GithubReleases.latestApiUrl(DevilutionXGame.REPO), TestSupport.fixture("devilutionx-1.5.5.json"));
        r.net.files.put("https://github.com/diasurgical/DevilutionX/releases/download/1.5.5/devilutionx-windows-x86_64.zip",
                TestSupport.devilutionxWindowsZip());
        Path full = TestSupport.mpq(tmp.newFolder("Diablo").toPath().resolve("DIABDAT.MPQ"), 2 * 1024 * 1024);
        onEdt(() -> {
            r.panel.setData(full);
            assertTrue(r.panel.startButton.isEnabled());
            r.panel.start();
            return null;
        });
        assertEquals(1, r.launcher.started.size());
        List<String> cmd = r.launcher.started.get(0);
        assertEquals(r.root.resolve("devilutionx/engine/devilutionx.exe").toString(), cmd.get(0));
        assertTrue(cmd.contains("--diablo"));
        assertEquals(full.getParent().toString(), cmd.get(cmd.indexOf("--data-dir") + 1));
        IniFile ini = IniFile.load(r.root.resolve("devilutionx/config/diablo.ini"));
        assertEquals("0", ini.get("Graphics", "Fullscreen"));
        assertEquals("-1600", ini.get("Audio", "Sound Volume"));
        onEdt(() -> {
            assertTrue(r.panel.isRunning());
            assertTrue(r.panel.stopButton.isEnabled());
            assertFalse(r.panel.startButton.isEnabled());
            assertFalse("執行中不能重新下載引擎", r.panel.engineButton.isEnabled());
            assertFalse("執行中不能下載存檔蓋掉", r.panel.pullButton.isEnabled());
            assertTrue(r.panel.headerState.getText().contains("執行中"));
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("獨立視窗"));
            r.panel.stop();
            return null;
        });
        r.waitStopped();
        onEdt(() -> {
            assertTrue(r.launcher.last.destroyed);
            assertFalse(r.panel.isRunning());
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("遊戲已停止")
                    || r.panel.statusText().contains("存檔"));
            assertTrue(r.panel.startButton.isEnabled());
            return null;
        });
    }

    @Test
    public void exitAutoUploadsChangedSavesButNeverOverwritesNewerCloud() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        r.installMacEngine();
        Path spawn = r.spawnData();
        Path saves = r.root.resolve("devilutionx/saves");
        onEdt(() -> {
            r.panel.setData(spawn);
            r.panel.start();
            return null;
        });
        assertTrue(r.launcher.started.get(0).contains("--spawn"));
        Files.write(saves.resolve("spawn_0.sv"), "lvl1".getBytes());
        r.launcher.last.exit(0);
        r.waitStopped();
        onEdt(() -> null);
        assertEquals(1, r.remote.uploads);
        assertNotNull(r.remote.store.get("default/native-devilutionx"));
        onEdt(() -> {
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("已上傳到「存檔一」"));
            return null;
        });

        // 沒變：不重傳
        onEdt(() -> {
            r.panel.start();
            return null;
        });
        r.launcher.last.exit(0);
        r.waitStopped();
        onEdt(() -> null);
        assertEquals(1, r.remote.uploads);

        // 別台電腦更新了雲端，本機也有新進度：不自動覆蓋
        r.remote.store.put("default/native-devilutionx", TestSupport.zip(new String[] {"spawn_0.sv"},
                new byte[][] {"other-pc".getBytes()}));
        onEdt(() -> {
            r.panel.start();
            return null;
        });
        Files.write(saves.resolve("spawn_0.sv"), "lvl2".getBytes());
        r.launcher.last.exit(0);
        r.waitStopped();
        onEdt(() -> {
            assertEquals(1, r.remote.uploads);
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("未自動上傳"));
            return null;
        });
    }

    @Test
    public void slotsMapToSeparateCloudProfilesAndPullRestores() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        Path saves = r.root.resolve("devilutionx/saves");
        Files.createDirectories(saves);
        Files.write(saves.resolve("single_0.sv"), "mine".getBytes());
        onEdt(() -> {
            r.panel.profileBox.setSelectedIndex(2);
            assertEquals("slot-3", r.panel.profileName());
            r.panel.upload(false);
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("「存檔三」"));
            return null;
        });
        assertNotNull(r.remote.store.get("slot-3/native-devilutionx"));
        assertEquals("slot-3", r.settings.getString(Diablo1Panel.KEY_PROFILE, ""));

        r.remote.store.put("slot-2/native-devilutionx", TestSupport.zip(new String[] {"single_0.sv", "x.exe"},
                new byte[][] {"from-cloud".getBytes(), "no".getBytes()}));
        onEdt(() -> {
            r.panel.profileBox.setSelectedIndex(1);
            r.panel.pull();
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("還原 1 個存檔"));
            r.panel.profileBox.setSelectedIndex(3);
            r.panel.pull();
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("還沒有"));
            return null;
        });
        assertEquals("from-cloud", new String(Files.readAllBytes(saves.resolve("single_0.sv"))));
        assertFalse(Files.exists(saves.resolve("x.exe")));
        assertTrue("覆蓋前有備份", Files.isDirectory(r.dataDir.resolve("save-backups/diablo1")));
        assertEquals(1, Diablo1Panel.slotIndex("slot-2"));
        assertEquals(0, Diablo1Panel.slotIndex("亂填"));
    }

    @Test
    public void cloudOffDisablesSyncQuietly() throws Exception {
        Rig r = new Rig(Platform.MAC_X64, SaveRemote.NONE);
        onEdt(() -> {
            assertFalse(r.panel.uploadButton.isEnabled());
            assertFalse(r.panel.pullButton.isEnabled());
            assertEquals(Diablo1Panel.TIP_CLOUD_OFF, r.panel.cloudHint.getText());
            String before = r.panel.statusText();
            r.panel.upload(true);
            assertEquals("自動上傳在沒開雲端時不出聲", before, r.panel.statusText());
            return null;
        });
    }

    @Test
    public void unsupportedPlatformIsExplained() throws Exception {
        Rig r = new Rig(Platform.LINUX_X64);
        onEdt(() -> {
            assertTrue(r.panel.engineLabel.getText(), r.panel.engineLabel.getText().contains("目前不支援"));
            assertFalse(r.panel.engineButton.isEnabled());
            assertFalse(r.panel.startButton.isEnabled());
            return null;
        });
    }

    @Test
    public void launchFailureIsShownNotThrown() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        r.installMacEngine();
        Path spawn = r.spawnData();
        GameProcess.Launcher broken = (c, w, l) -> {
            throw new IOException("權限不足");
        };
        Diablo1Panel p = onEdt(() -> new Diablo1Panel(r.dataDir, r.settings, s -> { }, TestSupport.SYNC,
                r.remote, r.installer, r.net, r.runner, broken, GameRegistry.all()));
        onEdt(() -> {
            p.setData(spawn);
            p.start();
            assertTrue(p.statusText(), p.statusText().contains("無法啟動：權限不足"));
            assertFalse(p.isRunning());
            assertTrue(p.startButton.isEnabled());
            return null;
        });
    }

    @Test
    public void readyAndRunningScreenshots() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        r.installMacEngine();
        Path spawn = r.spawnData();
        onEdt(() -> {
            r.panel.setData(spawn);
            assertTrue(r.panel.engineLabel.getText(), r.panel.engineLabel.getText().contains("DevilutionX 1.5.5：已就緒"));
            assertEquals("重新下載", r.panel.engineButton.getText());
            assertTrue(r.panel.dataLabel.getText(), r.panel.dataLabel.getText().startsWith("免費試玩版資料：spawn.mpq"));
            save(render(r.panel, 960, 600), "diablo1-ready.png");
            r.panel.start();
            assertTrue(r.panel.isRunning());
            save(render(r.panel, 960, 600), "diablo1-running.png");
            BufferedImage narrow = render(r.panel, 520, 680);
            assertInside(r.panel, r.panel);
            save(narrow, "diablo1-running-narrow.png");
            return null;
        });
        r.launcher.last.exit(0);
        r.waitStopped();
    }

    // ---- #1736 取消下載 ----

    private static final String WIN_URL =
            "https://github.com/diasurgical/DevilutionX/releases/download/1.5.5/devilutionx-windows-x86_64.zip";

    @Test
    public void cancelFreeDataDownloadShowsButtonUnlocksAndCleansUp() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        FreeData spawn = DevilutionXGame.SPAWN;
        AtomicReference<String> during = new AtomicReference<>();
        r.net.hooks.put(spawn.urls.get(0), (target, c) -> {
            Diablo1Panel p = r.panel;
            assertTrue("下載中出現「取消下載」", p.cancelButton.isVisible());
            assertTrue(p.cancelButton.isEnabled());
            assertEquals(Diablo1Panel.CANCEL_TEXT, p.cancelButton.getText());
            assertTrue(p.isDownloading());
            assertFalse("下載中其他按鈕鎖住", p.freeButton.isEnabled());
            Files.createDirectories(target.getParent());
            Files.write(target, new byte[] {1, 2, 3}); // 下載到一半的暫存檔
            BufferedImage shot = render(p, 960, 600);
            assertInside(p, p);
            try {
                save(shot, "diablo1-downloading.png");
                save(render(p, 520, 680), "diablo1-downloading-narrow.png");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            p.cancelDownload();
            during.set(p.cancelButton.getText() + "|" + p.cancelButton.isEnabled());
            c.check();
        });
        onEdt(() -> {
            r.panel.downloadFreeData();
            return null;
        });
        assertEquals("按下後改成「取消中…」並停用", Diablo1Panel.CANCELLING_TEXT + "|false", during.get());
        assertEquals("不再試下一個備援網址", List.of(spawn.urls.get(0)), r.net.requested);
        Path tmpFile = r.root.resolve("devilutionx/data/" + spawn.fileName + ".download");
        assertFalse("未完成暫存檔已刪", Files.exists(tmpFile));
        assertFalse(Files.exists(r.root.resolve("devilutionx/data/" + spawn.fileName)));
        onEdt(() -> {
            Diablo1Panel p = r.panel;
            assertEquals(Diablo1Panel.CANCELLED_TEXT, p.statusText());
            assertFalse("結束後藏起來", p.cancelButton.isVisible());
            assertEquals(Diablo1Panel.CANCEL_TEXT, p.cancelButton.getText());
            assertFalse(p.isDownloading());
            assertTrue("按鈕恢復可用", p.freeButton.isEnabled());
            assertTrue(p.dataButton.isEnabled());
            assertTrue(p.engineButton.isEnabled());
            assertEquals("", r.settings.getString("diablo1.data", ""));
            return null;
        });
    }

    @Test
    public void cancelAutoEngineDownloadFromStartNeverLaunches() throws Exception {
        Rig r = new Rig(Platform.WINDOWS_X64);
        r.net.texts.put(GithubReleases.latestApiUrl(DevilutionXGame.REPO), TestSupport.fixture("devilutionx-1.5.5.json"));
        r.net.files.put(WIN_URL, TestSupport.devilutionxWindowsZip());
        r.net.hooks.put(WIN_URL, (target, c) -> {
            assertTrue(r.panel.cancelButton.isVisible());
            Files.createDirectories(target.getParent());
            Files.write(target, new byte[] {9});
            r.panel.cancelButton.doClick(); // 使用者真的按按鈕
            c.check();
        });
        Path full = TestSupport.mpq(tmp.newFolder("Diablo").toPath().resolve("DIABDAT.MPQ"), 2 * 1024 * 1024);
        onEdt(() -> {
            r.panel.setData(full);
            r.panel.start(); // 第一次啟動 → 自動下載引擎
            return null;
        });
        assertTrue("取消後不會啟動遊戲", r.launcher.started.isEmpty());
        assertFalse(Files.exists(r.root.resolve("devilutionx/.downloads")));
        assertFalse(Files.exists(r.root.resolve("devilutionx/engine")));
        onEdt(() -> {
            assertEquals(Diablo1Panel.CANCELLED_TEXT, r.panel.statusText());
            assertFalse(r.panel.cancelButton.isVisible());
            assertTrue("可以再按啟動", r.panel.startButton.isEnabled());
            assertFalse(r.panel.isRunning());
            return null;
        });
        assertTrue(r.logs.toString(), r.logs.stream().anyMatch(l -> l.contains("已取消下載")));

        // 不取消時同一個流程照常下載並啟動
        r.net.hooks.clear();
        onEdt(() -> {
            r.panel.start();
            return null;
        });
        assertEquals(1, r.launcher.started.size());
        r.launcher.last.exit(0);
        r.waitStopped();
    }

    @Test
    public void disposeDuringDownloadCancelsIt() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        FreeData spawn = DevilutionXGame.SPAWN;
        AtomicReference<Boolean> cancelled = new AtomicReference<>();
        r.net.hooks.put(spawn.urls.get(0), (target, c) -> {
            r.panel.dispose(); // 下載中停用外掛
            cancelled.set(c.isCancelled());
            c.check();
        });
        onEdt(() -> {
            r.panel.downloadFreeData();
            return null;
        });
        assertEquals(Boolean.TRUE, cancelled.get());
        assertEquals(1, r.net.requested.size());
    }

    @Test
    public void cancelButtonWithoutDownloadDoesNothing() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        onEdt(() -> {
            r.panel.cancelDownload();
            assertEquals(Diablo1Panel.IDLE_TEXT, r.panel.statusText());
            assertFalse(r.panel.cancelButton.isVisible());
            return null;
        });
    }

    // ---- #1736 MPQ 偵測與地獄火 ----

    @Test
    public void choosingHellfireMpqUsesDiabdatAndLaunchesHellfire() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        r.installMacEngine();
        Path dir = tmp.newFolder("Diablo Hellfire").toPath();
        Path full = TestSupport.mpq(dir.resolve("DIABDAT.MPQ"), 2 * 1024 * 1024);
        Path hf = TestSupport.mpq(dir.resolve("hellfire.mpq"), 2 * 1024 * 1024);
        onEdt(() -> {
            r.panel.setData(hf);
            assertEquals("記住的是 DIABDAT.MPQ", full.toAbsolutePath().toString(),
                    r.settings.getString("diablo1.data", ""));
            assertEquals("版本自動切到地獄火", "地獄火 Hellfire", r.panel.variantBox.getSelectedItem());
            assertEquals(DevilutionXGame.VARIANT_HELLFIRE, r.settings.getString("diablo1.variant", ""));
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("地獄火"));
            assertTrue(r.panel.startButton.isEnabled());
            r.panel.start();
            return null;
        });
        List<String> cmd = r.launcher.started.get(0);
        assertTrue(cmd.toString(), cmd.contains("--hellfire"));
        assertFalse(cmd.contains("--diablo"));
        assertEquals(dir.toString(), cmd.get(cmd.indexOf("--data-dir") + 1));
        r.launcher.last.exit(0);
        r.waitStopped();
        onEdt(() -> {
            r.panel.variantBox.setSelectedIndex(1); // 改回原版
            r.panel.start();
            return null;
        });
        assertTrue(r.launcher.started.get(1).contains("--diablo"));
        r.launcher.last.exit(0);
        r.waitStopped();
    }

    @Test
    public void previouslyDownloadedSpawnIsPickedUpAutomatically() throws Exception {
        Path root = tmp.getRoot().toPath().resolve("classic-games");
        // 以前用「經典遊戲」外掛下載過試玩版（同一個資料夾）
        Path spawn = TestSupport.mpq(root.resolve("devilutionx/data/spawn.mpq"), 2 * 1024 * 1024);
        Rig r = new Rig(Platform.MAC_X64);
        onEdt(() -> {
            assertEquals(spawn.toAbsolutePath().toString(), r.settings.getString("diablo1.data", ""));
            assertTrue(r.panel.dataLabel.getText(), r.panel.dataLabel.getText().startsWith("免費試玩版資料"));
            assertEquals("不跳任何訊息", Diablo1Panel.IDLE_TEXT, r.panel.statusText());
            return null;
        });
    }
}
