package com.example.plugin.openra;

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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 外掛清單、文案中性、選遊戲、啟動參數與存檔同步（#1759）。 */
public class OpenRaPanelTest {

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
            if (p instanceof OpenRaPlugin) {
                found.add(p);
            }
        }
        assertEquals(1, found.size());
        SysHelperPlugin p = found.get(0);
        assertEquals("openra", d.id());
        assertEquals(p.id(), d.id());
        assertEquals("紅色警戒", d.name());
        assertEquals(p.displayName(), d.name());
        assertEquals("1.0.0", d.version());
        assertEquals(5, d.apiVersion());
        assertEquals(5, p.apiVersion());
        assertFalse(p.essential());
        assertEquals("gamepad", p.navIconId());
        assertTrue(p.tabOrder() > 1090 && p.tabOrder() < 2000);
    }

    @Test
    public void copyIsNeutralAndMentionsFreeContent() {
        OpenRaGame g = new OpenRaGame();
        List<String> texts = new ArrayList<>(List.of(OpenRaPlugin.TITLE, OpenRaPlugin.TOOLTIP, OpenRaPanel.IDLE_TEXT,
                OpenRaPanel.TIP_CLOUD_OFF, g.title(), g.summary(), g.dataEmptyText()));
        for (String[] v : g.variantChoices()) {
            texts.add(v[1]);
        }
        for (String s : texts) {
            assertFalse(s, s.contains("打卡") || s.contains("出勤") || s.contains("簽到") || s.contains("小寶貝"));
        }
        assertTrue(g.dataEmptyText().contains("免費"));
        assertTrue(g.dataEmptyText().contains("不用另外購買"));
    }

    private OpenRaPanel[] panel(Path base, TestSupport.FakeLauncher launcher, TestSupport.FakeRemote remote)
            throws Exception {
        Path dataDir = Files.createDirectories(base.resolve("plugins-data/openra"));
        Path root = base.resolve("classic-games");
        Path engine = Files.createDirectories(root.resolve("openra/engine"));
        for (String exe : new String[] {"RedAlert.exe", "TiberianDawn.exe", "Dune2000.exe"}) {
            Files.write(engine.resolve(exe), new byte[] {1});
        }
        EngineInstaller inst = new EngineInstaller(root, Platform.WINDOWS_X64, new TestSupport.FakeNet(),
                new TestSupport.FakeRunner());
        OpenRaPanel[] out = new OpenRaPanel[1];
        SwingUtilities.invokeAndWait(() -> out[0] = new OpenRaPanel(dataDir, PluginSettings.inDir(dataDir), s -> { },
                TestSupport.SYNC, remote, inst, new TestSupport.FakeRunner(), launcher, new OpenRaGame()));
        return out;
    }

    @Test
    public void startsChosenGameAndUploadsItsSavesOnExit() throws Exception {
        Path base = tmp.newFolder("base").toPath();
        TestSupport.FakeLauncher launcher = new TestSupport.FakeLauncher();
        TestSupport.FakeRemote remote = new TestSupport.FakeRemote();
        OpenRaPanel p = panel(base, launcher, remote)[0];
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("已就緒", p.headerState.getText());
            assertEquals(OpenRaGame.CONTENT_TEXT, p.dataLabel.getText());
            assertTrue(p.windowedBox.isSelected());
            assertTrue(p.muteBox.isSelected());
            assertTrue(p.startButton.isEnabled());
            p.variantBox.setSelectedIndex(2); // 沙丘魔堡 2000
            p.start();
        });
        // 背景啟動同步執行完
        for (int i = 0; i < 100 && launcher.started.isEmpty(); i++) {
            Thread.sleep(20);
        }
        assertEquals(1, launcher.started.size());
        List<String> cmd = launcher.started.get(0);
        assertTrue(cmd.get(0), cmd.get(0).endsWith("Dune2000.exe"));
        assertTrue(cmd.contains("Game.Mod=d2k"));
        assertTrue(cmd.contains("Graphics.Mode=Windowed"));
        assertTrue(cmd.contains("Sound.Mute=True"));

        Path save = base.resolve("classic-games/openra/support/Saves/d2k/release-20250330/Atreides 01.orasav");
        Files.createDirectories(save.getParent());
        Files.write(save, new byte[] {7, 7});
        SwingUtilities.invokeAndWait(() -> p.onExit(p.game(), lastProcess(p), 0, "d2k"));
        assertEquals(1, remote.uploads);
        assertTrue(remote.store.containsKey(SaveRemote.DEFAULT_PROFILE + "/native-openra-d2k"));
    }

    private static GameProcess lastProcess(OpenRaPanel p) {
        try {
            java.lang.reflect.Field f = OpenRaPanel.class.getDeclaredField("running");
            f.setAccessible(true);
            return (GameProcess) f.get(p);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void pullRestoresIntoChosenGameSaves() throws Exception {
        Path base = tmp.newFolder("base2").toPath();
        TestSupport.FakeRemote remote = new TestSupport.FakeRemote();
        remote.store.put(SaveRemote.DEFAULT_PROFILE + "/native-openra-cnc",
                TestSupport.zip(new String[] {"release-20250330/GDI 03.orasav"}, new byte[][] {{3}}));
        OpenRaPanel p = panel(base, new TestSupport.FakeLauncher(), remote)[0];
        SwingUtilities.invokeAndWait(() -> {
            p.variantBox.setSelectedIndex(1);
            p.pull();
        });
        assertTrue(Files.isRegularFile(base.resolve(
                "classic-games/openra/support/Saves/cnc/release-20250330/GDI 03.orasav")));
    }
}
