package com.example.plugin.shatteredpd;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginDescriptor;
import com.example.plugin.PluginSettings;
import com.example.plugin.SysHelperPlugin;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 外掛清單、文案中性、啟動、預設靜音、檢查更新、存檔資料夾與雲端同步（#1781）。 */
public class ShatteredPdPanelTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void manifestMatchesPlugin() throws Exception {
        PluginDescriptor d;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull(in);
            d = PluginDescriptor.parse(in);
        }
        List<SysHelperPlugin> found = new ArrayList<>();
        for (SysHelperPlugin p : ServiceLoader.load(SysHelperPlugin.class)) {
            if (p instanceof ShatteredPdPlugin) {
                found.add(p);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin p = found.get(0);
        assertEquals("shatteredpd", d.id());
        assertEquals(p.id(), d.id());
        assertEquals("破碎的像素地牢", d.name());
        assertEquals(p.displayName(), d.name());
        assertEquals("1.0.0", d.version());
        assertEquals(5, d.apiVersion());
        assertEquals(5, p.apiVersion());
        assertFalse(p.essential());
        assertEquals("gamepad", p.navIconId());
        assertTrue(p.fillsHeight());
        assertTrue(p.tabOrder() > 1096 && p.tabOrder() < 2000);
    }

    @Test
    public void copyIsNeutral() throws Exception {
        ShatteredPdGame g = new ShatteredPdGame(Platform.WINDOWS_X64, tmp.getRoot().toPath());
        ShatteredPdPanel p = panel(tmp.newFolder("b").toPath(), new TestSupport.FakeLauncher(),
                new TestSupport.FakeRemote(), true);
        List<String> texts = new ArrayList<>(List.of(ShatteredPdPlugin.TITLE, ShatteredPdPlugin.TOOLTIP,
                ShatteredPdPanel.IDLE_TEXT, ShatteredPdPanel.TIP_CLOUD_OFF, g.title(), g.summary(), g.dataEmptyText(),
                g.dataButtonText(), p.engineLabel.getText(), p.dataLabel.getText(), p.runLabel.getText(),
                p.engineButton.getText(), p.updateButton.getText(), p.importButton.getText(), p.cloudHint.getText(),
                p.muteBox.getToolTipText(), p.engineButton.getToolTipText(), p.updateButton.getToolTipText()));
        for (String s : texts) {
            assertFalse(s, s.contains("打卡") || s.contains("出勤") || s.contains("簽到") || s.contains("小寶貝")
                    || s.contains("引擎"));
        }
    }

    private Path root(Path base) {
        return base.resolve("classic-games");
    }

    private ShatteredPdPanel panel(Path base, TestSupport.FakeLauncher launcher, TestSupport.FakeRemote remote,
                                   boolean installed) throws Exception {
        return panel(base, launcher, remote, installed, new TestSupport.FakeNet());
    }

    private ShatteredPdPanel panel(Path base, TestSupport.FakeLauncher launcher, TestSupport.FakeRemote remote,
                                   boolean installed, TestSupport.FakeNet net) throws Exception {
        Path dataDir = Files.createDirectories(base.resolve("plugins-data/shatteredpd"));
        Path engine = Files.createDirectories(root(base).resolve("shatteredpd/engine"));
        if (installed) {
            TestSupport.spdJar(engine.resolve(ShatteredPdGame.JAR_NAME));
            Files.write(engine.resolve(EngineInstaller.MARKER), "version=v4.0.3\n".getBytes());
        }
        Path bin = Files.createDirectories(base.resolve("jre/bin"));
        Files.write(bin.resolve("javaw.exe"), new byte[] {1});
        EngineInstaller inst = new EngineInstaller(root(base), Platform.WINDOWS_X64, net, new TestSupport.FakeRunner());
        ShatteredPdPanel[] out = new ShatteredPdPanel[1];
        SwingUtilities.invokeAndWait(() -> out[0] = new ShatteredPdPanel(dataDir, PluginSettings.inDir(dataDir), s -> { },
                TestSupport.SYNC, remote, inst, new TestSupport.FakeRunner(), launcher,
                new ShatteredPdGame(Platform.WINDOWS_X64, base.resolve("jre"))));
        return out[0];
    }

    @Test
    public void startsMutedWindowedAndUploadsSavesOnExit() throws Exception {
        Path base = tmp.newFolder("base").toPath();
        TestSupport.FakeLauncher launcher = new TestSupport.FakeLauncher();
        TestSupport.FakeRemote remote = new TestSupport.FakeRemote();
        ShatteredPdPanel p = panel(base, launcher, remote, true);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("已就緒", p.headerState.getText());
            assertEquals("Shattered Pixel Dungeon v4.0.3：已就緒", p.engineLabel.getText());
            assertFalse("不用選版本", p.variantBox.isVisible());
            assertTrue(p.windowedBox.isSelected());
            assertTrue("預設靜音", p.muteBox.isSelected());
            assertTrue(p.startButton.isEnabled());
            p.start();
        });
        assertEquals(1, launcher.started.size());
        List<String> cmd = launcher.started.get(0);
        assertEquals(base.resolve("jre/bin/javaw.exe").toString(), cmd.get(0));
        assertTrue(cmd.contains("-jar"));
        assertTrue(cmd.get(cmd.size() - 1).endsWith("ShatteredPD.jar"));
        Path gameHome = root(base).resolve("shatteredpd");
        Properties s = ShatteredPdGame.readSettings(ShatteredPdGame.settingsFile(gameHome, Platform.WINDOWS_X64));
        assertEquals("false", s.getProperty("music"));
        assertEquals("false", s.getProperty("soundfx"));
        assertEquals("false", s.getProperty("fullscreen"));
        assertTrue(p.statusText(), p.statusText().contains("靜音"));

        Path save = ShatteredPdGame.profileDir(gameHome, Platform.WINDOWS_X64).resolve("game1/game.dat");
        Files.createDirectories(save.getParent());
        Files.write(save, new byte[] {7, 7});
        SwingUtilities.invokeAndWait(() -> p.onExit(p.game(), lastProcess(p), 0));
        assertEquals(1, remote.uploads);
        assertTrue(remote.store.containsKey(SaveRemote.DEFAULT_PROFILE + "/native-shatteredpd"));
        SwingUtilities.invokeAndWait(() -> assertEquals("存檔在外掛資料夾（1 個檔案）", p.dataLabel.getText()));
    }

    private static GameProcess lastProcess(ShatteredPdPanel p) {
        try {
            java.lang.reflect.Field f = ShatteredPdPanel.class.getDeclaredField("running");
            f.setAccessible(true);
            return (GameProcess) f.get(p);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void pullRestoresIntoPluginSaveFolder() throws Exception {
        Path base = tmp.newFolder("base2").toPath();
        TestSupport.FakeRemote remote = new TestSupport.FakeRemote();
        remote.store.put(SaveRemote.DEFAULT_PROFILE + "/native-shatteredpd",
                TestSupport.zip(new String[] {"game2/game.dat", "badges.dat"}, new byte[][] {{3}, {4}}));
        ShatteredPdPanel p = panel(base, new TestSupport.FakeLauncher(), remote, true);
        SwingUtilities.invokeAndWait(p::pull);
        Path dir = ShatteredPdGame.profileDir(root(base).resolve("shatteredpd"), Platform.WINDOWS_X64);
        assertTrue(Files.isRegularFile(dir.resolve("game2/game.dat")));
        assertTrue(Files.isRegularFile(dir.resolve("badges.dat")));
    }

    @Test
    public void checkUpdateOffersNewerVersion() throws Exception {
        Path base = tmp.newFolder("base3").toPath();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.texts.put(GithubReleases.latestApiUrl(ShatteredPdGame.REPO),
                "{\"tag_name\":\"v4.1.0\",\"assets\":[{\"name\":\"ShatteredPD-v4.1.0-Java.jar\","
                        + "\"browser_download_url\":\"https://example.test/a.jar\",\"size\":1}]}");
        ShatteredPdPanel p = panel(base, new TestSupport.FakeLauncher(), new TestSupport.FakeRemote(), true, net);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("重新下載", p.engineButton.getText());
            p.checkUpdate();
            assertEquals("更新到 v4.1.0", p.engineButton.getText());
            assertTrue(p.statusText(), p.statusText().contains("新版 v4.1.0"));
        });
        net.texts.put(GithubReleases.latestApiUrl(ShatteredPdGame.REPO), TestSupport.fixture("spd-release-v4.0.3.json"));
        SwingUtilities.invokeAndWait(() -> {
            p.checkUpdate();
            assertEquals("已是最新版 v4.0.3", p.statusText());
            assertEquals("重新下載", p.engineButton.getText());
        });
        assertTrue(ShatteredPdPanel.isNewer("v4.0.10", "v4.0.3"));
        assertFalse(ShatteredPdPanel.isNewer("v4.0.3", "v4.0.3"));
        assertFalse(ShatteredPdPanel.isNewer("v3.3.8", "v4.0.3"));
        assertTrue("匯入的版本不明", ShatteredPdPanel.isNewer("v4.0.3", "匯入"));
    }

    @Test
    public void notInstalledDownloadsOnFirstStartAndCanCancel() throws Exception {
        Path base = tmp.newFolder("base4").toPath();
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        byte[] jar = Files.readAllBytes(TestSupport.spdJar(tmp.newFile("x.jar").toPath()));
        net.texts.put(GithubReleases.latestApiUrl(ShatteredPdGame.REPO),
                "{\"tag_name\":\"v4.0.3\",\"assets\":[{\"name\":\"ShatteredPD-v4.0.3-Java.jar\","
                        + "\"browser_download_url\":\"https://example.test/a.jar\",\"size\":" + jar.length + "}]}");
        net.files.put("https://example.test/a.jar", jar);
        TestSupport.FakeLauncher launcher = new TestSupport.FakeLauncher();
        ShatteredPdPanel p = panel(base, launcher, new TestSupport.FakeRemote(), false, net);
        net.duringDownload = p::cancelDownload;
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("遊戲未下載", p.headerState.getText());
            assertEquals("下載遊戲", p.engineButton.getText());
            assertFalse(p.updateButton.isEnabled());
            p.start();
            assertEquals(ShatteredPdPanel.CANCELLED_TEXT, p.statusText());
            assertFalse(p.isDownloading());
        });
        assertTrue("取消後不啟動", launcher.started.isEmpty());
        net.duringDownload = null;
        SwingUtilities.invokeAndWait(p::start);
        assertEquals("裝好就接著啟動", 1, launcher.started.size());
    }

    @Test
    public void openSaveFolderCreatesItAndUsesOpener() throws Exception {
        Path base = tmp.newFolder("base5").toPath();
        ShatteredPdPanel p = panel(base, new TestSupport.FakeLauncher(), new TestSupport.FakeRemote(), true);
        List<Path> opened = new ArrayList<>();
        p.folderOpener = opened::add;
        SwingUtilities.invokeAndWait(p::openSaves);
        Path dir = ShatteredPdGame.profileDir(root(base).resolve("shatteredpd"), Platform.WINDOWS_X64);
        assertEquals(List.of(dir), opened);
        assertTrue(Files.isDirectory(dir));
    }
}
