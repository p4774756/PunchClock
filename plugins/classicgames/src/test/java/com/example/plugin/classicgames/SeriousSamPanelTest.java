package com.example.plugin.classicgames;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1700／#1726《重裝武力》外掛分頁：版本選單、選資料夾、第一次啟動自動下載 7z 引擎、macOS 缺函式庫提示、
 * 結束後只上傳 SaveGame，以及正常／窄視窗截圖（target/shots-1700；有 /workspace/screenshots-1700 時也寫一份）。
 */
public class SeriousSamPanelTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String BASE = "https://github.com/tx00100xt/SeriousSamClassic/releases/download/1.10.7/";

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

    static void save(BufferedImage img, String name) throws IOException {
        List<Path> dirs = new ArrayList<>();
        dirs.add(Paths.get("target", "shots-1700"));
        Path keep = Paths.get("/workspace/screenshots-1700");
        if (Files.isDirectory(keep)) {
            dirs.add(keep);
        }
        for (Path d : dirs) {
            Files.createDirectories(d);
            ImageIO.write(img, "png", d.resolve(name).toFile());
        }
    }

    final class Rig {
        final Path dataDir;
        final Path root;
        final Path libDir;
        final PluginSettings settings;
        final TestSupport.FakeNet net = new TestSupport.FakeNet();
        final TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        final TestSupport.FakeLauncher launcher = new TestSupport.FakeLauncher();
        final TestSupport.FakeRemote remote = new TestSupport.FakeRemote();
        final EngineInstaller installer;
        ClassicGamesPanel panel;

        Rig(Platform platform, boolean macLibs) throws Exception {
            dataDir = tmp.newFolder("plugins-data", "classicgames").toPath();
            root = tmp.getRoot().toPath().resolve("classic-games");
            libDir = tmp.newFolder("usr-local-lib").toPath();
            if (macLibs) {
                for (String n : SeriousSamGame.MAC_LIBS.keySet()) {
                    Files.write(libDir.resolve(n), new byte[] {1});
                }
            }
            settings = PluginSettings.inDir(dataDir);
            installer = new EngineInstaller(root, platform, net, runner);
            panel = onEdt(() -> new ClassicGamesPanel(dataDir, settings, s -> { }, TestSupport.SYNC, remote,
                    installer, runner, launcher, new SeriousSamGame(List.of(libDir))));
        }

        Path engine() {
            return root.resolve("serioussam/engine");
        }

        void installEngine(String exe) throws IOException {
            TestSupport.samEngineDir(engine(), exe);
            Files.write(engine().resolve(".engine.properties"), "version=1.10.7\n".getBytes());
        }

        void waitStopped() throws Exception {
            for (int i = 0; i < 200 && onEdt(() -> panel.isRunning()); i++) {
                Thread.sleep(10);
            }
            onEdt(() -> null);
        }
    }

    @Test
    public void freshStateShowsFolderPickerAndVariantChoice() throws Exception {
        Rig r = new Rig(Platform.MAC_X64, true);
        onEdt(() -> {
            ClassicGamesPanel p = r.panel;
            assertEquals(SeriousSamGame.ID, p.game().id());
            assertTrue(p.summaryLabel.getText(), p.summaryLabel.getText().startsWith("SeriousSamClassic："));
            assertEquals("選擇遊戲資料夾…", p.dataButton.getText());
            assertTrue(p.variantBox.isVisible());
            assertEquals(3, p.variantBox.getItemCount());
            assertEquals("自動判斷", p.variantBox.getSelectedItem());
            assertTrue(p.engineLabel.getText(), p.engineLabel.getText().contains("未下載"));
            assertFalse(p.startButton.isEnabled());
            save(ClassicGamesPanelTest.render(p, 960, 600), "serioussam-fresh.png");
            BufferedImage narrow = ClassicGamesPanelTest.render(p, 520, 680);
            ClassicGamesPanelTest.assertInside(p, p);
            save(narrow, "serioussam-fresh-narrow.png");

            p.upload(false);
            assertEquals("還不知道是哪一代", ClassicGamesPanel.NEED_VARIANT_TEXT, p.statusText());
            return null;
        });
    }

    @Test
    public void firstStartDownloads7zEngineLaunchesTfeAndUploadsOnlySaveGame() throws Exception {
        Rig r = new Rig(Platform.WINDOWS_X64, false);
        r.net.texts.put(GithubReleases.latestApiUrl(SeriousSamGame.REPO), TestSupport.fixture("serioussamclassic-1.10.7.json"));
        r.net.files.put(BASE + SeriousSamGame.WIN64_ASSET,
                Files.readAllBytes(TestSupport.samEngine7z(tmp.getRoot().toPath().resolve("e.7z"), "SeriousSam.exe")));
        Path data = TestSupport.samData(tmp.newFolder("Serious Sam Classic The First Encounter").toPath(), "tfe");
        onEdt(() -> {
            r.panel.setData(data);
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("第一次遭遇資料"));
            assertTrue(r.panel.startButton.isEnabled());
            r.panel.start();
            return null;
        });
        assertEquals(1, r.launcher.started.size());
        List<String> cmd = r.launcher.started.get(0);
        assertEquals(r.engine().resolve("x64/SamTFE/Bin/SeriousSam.exe").toString(), cmd.get(0));
        assertTrue(cmd.contains("+cdpath"));
        assertFalse("Windows 不用 +portable", cmd.contains("+portable"));
        assertTrue("Windows 不設 DYLD 環境變數", r.launcher.envs.get(0).isEmpty());
        assertFalse("沒碰 .gro：引擎資料夾裡沒有使用者的檔案",
                Files.exists(r.engine().resolve("x64/SamTFE/1_00c.gro")));
        String script = new String(Files.readAllBytes(
                r.engine().resolve("x64/SamTFE/Scripts").resolve(SeriousSamGame.LAUNCH_SCRIPT)));
        assertTrue(script, script.contains("sam_bFullScreen = 0;") && script.contains("snd_fSoundVolume = 0.0;"));

        Path save = r.engine().resolve("x64/SamTFE/SaveGame/Player0/Quick/SaveGame0000.sav");
        Files.createDirectories(save.getParent());
        Files.write(save, "progress".getBytes());
        Files.write(r.engine().resolve("x64/SamTFE/SaveGame/Player0/oops.gro"), "PK".getBytes());
        r.launcher.last.exit(0);
        r.waitStopped();
        byte[] zip = r.remote.store.get("default/native-serioussam-tfe");
        assertNotNull("結束後自動上傳到第一次遭遇的雲端代號", zip);
        List<String> names = new ArrayList<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                names.add(e.getName());
            }
        }
        assertEquals(List.of("Player0/Quick/SaveGame0000.sav"), names);
        onEdt(() -> {
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("已上傳到「存檔一」"));
            return null;
        });
    }

    @Test
    public void bothGamesFolderNeedsVariantThenLaunchesTseAndScreenshots() throws Exception {
        Rig r = new Rig(Platform.MAC_X64, true);
        r.installEngine("SeriousSam");
        Path data = tmp.newFolder("Serious Sam Classic").toPath();
        TestSupport.samData(data, "tfe");
        TestSupport.samData(data, "tse");
        onEdt(() -> {
            r.panel.setData(data);
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("請在「版本」選"));
            assertFalse(r.panel.startButton.isEnabled());
            r.panel.variantBox.setSelectedIndex(2);
            assertTrue(r.panel.statusText(), r.panel.statusText().contains("第二次遭遇資料"));
            assertTrue(r.panel.startButton.isEnabled());
            assertTrue(r.panel.engineLabel.getText(), r.panel.engineLabel.getText().contains("SeriousSamClassic 1.10.7：已就緒"));
            save(ClassicGamesPanelTest.render(r.panel, 960, 600), "serioussam-ready.png");
            r.panel.start();
            assertTrue(r.panel.isRunning());
            assertFalse("執行中不能改版本", r.panel.variantBox.isEnabled());
            save(ClassicGamesPanelTest.render(r.panel, 960, 600), "serioussam-running.png");
            BufferedImage narrow = ClassicGamesPanelTest.render(r.panel, 520, 680);
            ClassicGamesPanelTest.assertInside(r.panel, r.panel);
            save(narrow, "serioussam-running-narrow.png");
            return null;
        });
        assertEquals("tse", r.settings.getString("serioussam.variant", ""));
        List<String> cmd = r.launcher.started.get(0);
        assertEquals(r.engine().resolve("x64/SamTSE/Bin/SeriousSam").toString(), cmd.get(0));
        assertTrue(cmd.contains("+portable"));
        assertTrue("macOS 啟動前解除隔離是安裝時做；啟動時查函式庫", r.runner.ran("otool"));
        assertEquals(1, r.launcher.envs.size());
        String dyld = r.launcher.envs.get(0).get("DYLD_LIBRARY_PATH");
        assertTrue("啟動時把 Bin 加進 DYLD_LIBRARY_PATH，引擎才找得到 libEngine.dylib：" + dyld,
                dyld.startsWith(r.engine().resolve("x64/SamTSE/Bin").toAbsolutePath().toString()));
        r.launcher.last.exit(0);
        r.waitStopped();
    }

    @Test
    public void macMissingLibrariesBlocksLaunchWithBrewHint() throws Exception {
        Rig r = new Rig(Platform.MAC_X64, false);
        r.installEngine("SeriousSam");
        Path data = TestSupport.samData(tmp.newFolder("tfe").toPath(), "tfe");
        onEdt(() -> {
            r.panel.setData(data);
            r.panel.start();
            String s = r.panel.statusText();
            assertTrue(s, s.startsWith("無法啟動：缺少 macOS 函式庫"));
            assertTrue(s, s.contains("brew install sdl2 libogg libvorbis"));
            assertFalse(r.panel.isRunning());
            assertTrue(r.panel.startButton.isEnabled());
            save(ClassicGamesPanelTest.render(r.panel, 960, 600), "serioussam-missing-libs.png");
            return null;
        });
        assertTrue(r.launcher.started.isEmpty());
    }

    /** #1724：下載 7z 引擎中途按「取消下載」（截圖確認按鈕在狀態列右邊），取消後不啟動、不留暫存。 */
    @Test
    public void cancelEngineDownloadScreenshotsAndCleansUp() throws Exception {
        Rig r = new Rig(Platform.WINDOWS_X64, false);
        r.net.texts.put(GithubReleases.latestApiUrl(SeriousSamGame.REPO), TestSupport.fixture("serioussamclassic-1.10.7.json"));
        r.net.files.put(BASE + SeriousSamGame.WIN64_ASSET,
                Files.readAllBytes(TestSupport.samEngine7z(tmp.getRoot().toPath().resolve("e.7z"), "SeriousSam.exe")));
        Path data = TestSupport.samData(tmp.newFolder("tfe").toPath(), "tfe");
        r.net.duringDownload = () -> {
            ClassicGamesPanel p = r.panel;
            assertTrue(p.cancelButton.isVisible());
            p.status("正在下載 SeriousSamClassic… " + ClassicGamesPanel.sizeText(14_680_064L, 26_633_830L));
            try {
                save(ClassicGamesPanelTest.render(p, 960, 600), "serioussam-downloading.png");
                BufferedImage narrow = ClassicGamesPanelTest.render(p, 520, 680);
                ClassicGamesPanelTest.assertInside(p, p);
                save(narrow, "serioussam-downloading-narrow.png");
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            p.cancelButton.doClick();
            assertEquals(ClassicGamesPanel.CANCELLING_TEXT, p.cancelButton.getText());
            assertFalse(p.cancelButton.isEnabled());
        };
        onEdt(() -> {
            r.panel.setData(data);
            r.panel.start();
            assertEquals(ClassicGamesPanel.CANCELLED_TEXT, r.panel.statusText());
            assertFalse(r.panel.cancelButton.isVisible());
            assertTrue(r.panel.engineButton.isEnabled());
            assertTrue(r.panel.startButton.isEnabled());
            save(ClassicGamesPanelTest.render(r.panel, 960, 600), "serioussam-cancelled.png");
            return null;
        });
        assertTrue("取消後不啟動", r.launcher.started.isEmpty());
        assertFalse(Files.exists(r.root.resolve("serioussam/.downloads")));
        assertFalse(Files.exists(r.engine()));
    }
}
