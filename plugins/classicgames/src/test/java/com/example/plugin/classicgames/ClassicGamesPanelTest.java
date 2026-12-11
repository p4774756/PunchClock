package com.example.plugin.classicgames;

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
 * 遊戲分頁的共用流程（#1701；#1726 起只有一款遊戲、沒有遊戲清單）：引擎未下載／已就緒／執行中的狀態、第一次啟動自動下載引擎、
 * 下載中「取消下載」（#1724）、停止、結束後自動上傳存檔、下載還原存檔，以及正常與窄視窗截圖
 * （target/shots-1701；有 /workspace/screenshots-1701 時也寫一份）。用 {@link TestSupport.TestGame} 測，不綁《重裝武力》的規則。
 */
public class ClassicGamesPanelTest {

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
        dirs.add(Paths.get("target", "shots-1701"));
        Path keep = Paths.get("/workspace/screenshots-1701");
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
        final TestSupport.TestGame game = new TestSupport.TestGame();
        ClassicGamesPanel panel;

        Rig(Platform platform, SaveRemote cloud) throws Exception {
            dataDir = tmp.newFolder("plugins-data", "classicgames").toPath();
            root = tmp.getRoot().toPath().resolve("classic-games");
            settings = PluginSettings.inDir(dataDir);
            installer = new EngineInstaller(root, platform, net, runner);
            panel = onEdt(() -> new ClassicGamesPanel(dataDir, settings, logs::add, TestSupport.SYNC,
                    cloud == null ? remote : cloud, installer, runner, launcher, game));
        }

        Rig(Platform platform) throws Exception {
            this(platform, null);
        }

        Path installMacEngine() throws IOException {
            Path bin = root.resolve("testgame/engine/testgame.app/Contents/MacOS/testgame");
            Files.createDirectories(bin.getParent());
            Files.write(bin, new byte[] {1});
            Files.write(root.resolve("testgame/engine/.engine.properties"), "version=1.0.0\n".getBytes());
            return bin;
        }

        Path gameData() throws IOException {
            return TestSupport.dataFile(tmp.getRoot().toPath().resolve("Game").resolve("GAME.DAT"), 4096);
        }

        /** 讓第一次啟動能從（假的）官方 Release 下載 Windows 引擎。 */
        void offerWindowsEngine() throws IOException {
            net.texts.put(GithubReleases.latestApiUrl(TestSupport.TestGame.REPO), TestSupport.testGameRelease());
            net.files.put(TestSupport.TestGame.BASE + "testgame-windows-x64.zip", TestSupport.testGameWindowsZip());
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
            ClassicGamesPanel p = r.panel;
            assertEquals(TestSupport.TestGame.ID, p.game().id());
            assertTrue(p.summaryLabel.getText(), p.summaryLabel.getText().startsWith("TestEngine："));
            assertTrue(p.engineLabel.getText(), p.engineLabel.getText().contains("未下載"));
            assertEquals("下載引擎", p.engineButton.getText());
            assertEquals("選擇 GAME.DAT…", p.dataButton.getText());
            assertFalse("沒資料不能啟動", p.startButton.isEnabled());
            assertFalse(p.stopButton.isEnabled());
            assertFalse("平常不顯示取消下載", p.cancelButton.isVisible());
            assertTrue("預設視窗化", p.windowedBox.isSelected());
            assertTrue("預設靜音", p.muteBox.isSelected());
            assertEquals("存檔一", p.profileBox.getSelectedItem());
            assertEquals(ClassicGamesPanel.IDLE_TEXT, p.statusText());
            assertFalse("沒有遊戲清單", containsList(p));
            save(render(p, 960, 600), "classicgames-fresh.png");
            BufferedImage narrow = render(p, 520, 680);
            assertInside(p, p);
            save(narrow, "classicgames-fresh-narrow.png");
            return null;
        });
    }

    private static boolean containsList(Container c) {
        for (Component k : c.getComponents()) {
            if (k instanceof javax.swing.JList || k instanceof Container && containsList((Container) k)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void invalidDataIsExplainedOnStatusLine() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        Path wrong = TestSupport.dataFile(tmp.newFolder("x").toPath().resolve("other.dat"), 4096);
        onEdt(() -> {
            r.panel.setData(wrong);
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("請選擇 GAME.DAT"));
            assertFalse(r.panel.startButton.isEnabled());
            r.panel.start();
            assertTrue(r.launcher.started.isEmpty());
            return null;
        });
        assertEquals("路徑有記住", wrong.toAbsolutePath().toString(), r.settings.getString("testgame.data", ""));
    }

    @Test
    public void firstStartDownloadsEngineThenLaunchesAndStops() throws Exception {
        Rig r = new Rig(Platform.WINDOWS_X64);
        r.offerWindowsEngine();
        Path data = r.gameData();
        onEdt(() -> {
            r.panel.setData(data);
            assertTrue(r.panel.startButton.isEnabled());
            r.panel.start();
            return null;
        });
        assertEquals(1, r.launcher.started.size());
        List<String> cmd = r.launcher.started.get(0);
        assertEquals(r.root.resolve("testgame/engine/testgame.exe").toString(), cmd.get(0));
        assertEquals(data.toString(), cmd.get(cmd.indexOf("--data") + 1));
        onEdt(() -> {
            assertFalse("下載完就收起取消下載", r.panel.cancelButton.isVisible());
            assertFalse(r.panel.isDownloading());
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

    /** #1724：下載中顯示「取消下載」，按下去中斷下載、清掉暫存檔、解鎖按鈕，原本要接著啟動的也不啟動。 */
    @Test
    public void cancelDuringFirstStartDownloadUnlocksAndNeverLaunches() throws Exception {
        Rig r = new Rig(Platform.WINDOWS_X64);
        r.offerWindowsEngine();
        Path data = r.gameData();
        List<String> seen = new ArrayList<>();
        r.net.duringDownload = () -> {
            ClassicGamesPanel p = r.panel;
            assertTrue("下載中顯示取消下載", p.cancelButton.isVisible());
            assertTrue(p.cancelButton.isEnabled());
            assertEquals(ClassicGamesPanel.CANCEL_TEXT, p.cancelButton.getText());
            assertFalse("下載中其他按鈕鎖住", p.engineButton.isEnabled());
            assertFalse(p.startButton.isEnabled());
            assertTrue("暫存檔還在寫", Files.exists(r.net.partials.get(0)));
            try {
                save(render(p, 960, 600), "classicgames-downloading.png");
                BufferedImage narrow = render(p, 520, 680);
                assertInside(p, p);
                save(narrow, "classicgames-downloading-narrow.png");
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            p.cancelButton.doClick();
            seen.add(p.cancelButton.getText());
            seen.add(String.valueOf(p.cancelButton.isEnabled()));
        };
        onEdt(() -> {
            r.panel.setData(data);
            r.panel.start();
            return null;
        });
        assertEquals("按下後改成取消中並停用", List.of(ClassicGamesPanel.CANCELLING_TEXT, "false"), seen);
        assertTrue("不會錯誤啟動遊戲", r.launcher.started.isEmpty());
        onEdt(() -> {
            ClassicGamesPanel p = r.panel;
            assertEquals(ClassicGamesPanel.CANCELLED_TEXT, p.statusText());
            assertFalse(p.cancelButton.isVisible());
            assertFalse(p.isDownloading());
            assertTrue("解除忙碌：可以再下載", p.engineButton.isEnabled());
            assertTrue(p.importButton.isEnabled());
            assertTrue(p.dataButton.isEnabled());
            assertTrue("引擎還沒裝，按啟動會再下載", p.startButton.isEnabled());
            assertTrue(p.engineLabel.getText(), p.engineLabel.getText().contains("未下載"));
            assertFalse(p.isRunning());
            return null;
        });
        assertFalse("暫存檔已刪", Files.exists(r.net.partials.get(0)));
        assertFalse("下載資料夾不留半成品", Files.exists(r.root.resolve("testgame/.downloads")));
        assertFalse(Files.exists(r.root.resolve("testgame/engine")));
        assertTrue(r.logs.toString(), r.logs.stream().anyMatch(l -> l.contains("已取消下載")));

        // 取消後再按一次就能正常下載並啟動
        r.net.duringDownload = null;
        onEdt(() -> {
            r.panel.start();
            return null;
        });
        assertEquals(1, r.launcher.started.size());
        r.launcher.last.exit(0);
        r.waitStopped();
    }

    @Test
    public void cancelWhileCheckingLatestVersionSkipsFallbackDownload() throws Exception {
        Rig r = new Rig(Platform.WINDOWS_X64);
        r.net.files.put(GithubReleases.latestDownloadUrl(TestSupport.TestGame.REPO, "testgame-windows-x64.zip"),
                TestSupport.testGameWindowsZip());
        Net slowApi = new Net() {
            @Override
            public String text(String url) throws IOException {
                r.panel.cancelDownload(); // 等 GitHub API 回應時按下取消
                throw new IOException("HTTP 403");
            }

            @Override
            public void download(String url, Path target, Progress progress, CancelToken cancel) throws IOException {
                r.net.download(url, target, progress, cancel);
            }
        };
        EngineInstaller in = new EngineInstaller(r.root, Platform.WINDOWS_X64, slowApi, r.runner);
        ClassicGamesPanel p = onEdt(() -> new ClassicGamesPanel(r.dataDir, r.settings, s -> { }, TestSupport.SYNC,
                r.remote, in, r.runner, r.launcher, r.game));
        r.panel = p;
        onEdt(() -> {
            p.downloadEngine(false);
            assertEquals(ClassicGamesPanel.CANCELLED_TEXT, p.statusText());
            assertTrue(p.engineButton.isEnabled());
            return null;
        });
        assertTrue("取消後不再改試備援網址：" + r.net.requested, r.net.requested.isEmpty());
    }

    @Test
    public void disposeDuringDownloadCancelsIt() throws Exception {
        Rig r = new Rig(Platform.WINDOWS_X64);
        r.offerWindowsEngine();
        r.net.duringDownload = () -> r.panel.dispose();
        onEdt(() -> {
            r.panel.downloadEngine(false);
            assertFalse(r.panel.isDownloading());
            return null;
        });
        assertFalse(Files.exists(r.net.partials.get(0)));
        assertFalse(Files.exists(r.root.resolve("testgame/engine")));
    }

    @Test
    public void downloadFailureIsNotShownAsCancel() throws Exception {
        Rig r = new Rig(Platform.WINDOWS_X64);
        onEdt(() -> {
            r.panel.downloadEngine(false);
            assertTrue(r.panel.statusText(), r.panel.statusText().startsWith("下載引擎失敗"));
            assertFalse(r.panel.cancelButton.isVisible());
            return null;
        });
    }

    @Test
    public void exitAutoUploadsChangedSavesButNeverOverwritesNewerCloud() throws Exception {
        Rig r = new Rig(Platform.MAC_X64);
        r.installMacEngine();
        Path data = r.gameData();
        Path saves = r.root.resolve("testgame/saves");
        Files.createDirectories(saves);
        onEdt(() -> {
            r.panel.setData(data);
            r.panel.start();
            return null;
        });
        Files.write(saves.resolve("game_0.sv"), "lvl1".getBytes());
        r.launcher.last.exit(0);
        r.waitStopped();
        onEdt(() -> null);
        assertEquals(1, r.remote.uploads);
        assertNotNull(r.remote.store.get("default/" + TestSupport.TestGame.SLOT));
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
        r.remote.store.put("default/" + TestSupport.TestGame.SLOT, TestSupport.zip(new String[] {"game_0.sv"},
                new byte[][] {"other-pc".getBytes()}));
        onEdt(() -> {
            r.panel.start();
            return null;
        });
        Files.write(saves.resolve("game_0.sv"), "lvl2".getBytes());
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
        Path saves = r.root.resolve("testgame/saves");
        Files.createDirectories(saves);
        Files.write(saves.resolve("single_0.sv"), "mine".getBytes());
        String slot = TestSupport.TestGame.SLOT;
        onEdt(() -> {
            r.panel.profileBox.setSelectedIndex(2);
            assertEquals("slot-3", r.panel.profileName());
            r.panel.upload(false);
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("「存檔三」"));
            return null;
        });
        assertNotNull(r.remote.store.get("slot-3/" + slot));
        assertEquals("slot-3", r.settings.getString(ClassicGamesPanel.KEY_PROFILE, ""));

        r.remote.store.put("slot-2/" + slot, TestSupport.zip(new String[] {"single_0.sv", "x.exe"},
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
        assertTrue("覆蓋前有備份", Files.isDirectory(r.dataDir.resolve("save-backups/testgame")));
        assertEquals(1, ClassicGamesPanel.slotIndex("slot-2"));
        assertEquals(0, ClassicGamesPanel.slotIndex("亂填"));
    }

    @Test
    public void cloudOffDisablesSyncQuietly() throws Exception {
        Rig r = new Rig(Platform.MAC_X64, SaveRemote.NONE);
        onEdt(() -> {
            assertFalse(r.panel.uploadButton.isEnabled());
            assertFalse(r.panel.pullButton.isEnabled());
            assertEquals(ClassicGamesPanel.TIP_CLOUD_OFF, r.panel.cloudHint.getText());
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
        Path data = r.gameData();
        GameProcess.Launcher broken = (c, w, l) -> {
            throw new IOException("權限不足");
        };
        ClassicGamesPanel p = onEdt(() -> new ClassicGamesPanel(r.dataDir, r.settings, s -> { }, TestSupport.SYNC,
                r.remote, r.installer, r.runner, broken, r.game));
        onEdt(() -> {
            p.setData(data);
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
        Path data = r.gameData();
        onEdt(() -> {
            r.panel.setData(data);
            assertTrue(r.panel.engineLabel.getText(), r.panel.engineLabel.getText().contains("TestEngine 1.0.0：已就緒"));
            assertEquals("重新下載", r.panel.engineButton.getText());
            assertTrue(r.panel.dataLabel.getText(), r.panel.dataLabel.getText().startsWith("完整版資料：GAME.DAT"));
            save(render(r.panel, 960, 600), "classicgames-ready.png");
            r.panel.start();
            assertTrue(r.panel.isRunning());
            save(render(r.panel, 960, 600), "classicgames-running.png");
            BufferedImage narrow = render(r.panel, 520, 680);
            assertInside(r.panel, r.panel);
            save(narrow, "classicgames-running-narrow.png");
            return null;
        });
        r.launcher.last.exit(0);
        r.waitStopped();
    }
}
