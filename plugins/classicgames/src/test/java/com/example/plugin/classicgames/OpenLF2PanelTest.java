package com.example.plugin.classicgames;

import com.example.plugin.PluginSettings;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 經典遊戲面板裡的《小朋友齊打交 2》：安裝檔／啟動區、macOS 版本提示、好友連線（開房、加入、切換遊戲收尾）與多寬度截圖。 */
public class OpenLF2PanelTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<ClassicGamesPanel> panels = new ArrayList<>();

    @After
    public void tearDown() throws Exception {
        onEdt(() -> {
            for (ClassicGamesPanel p : panels) {
                p.dispose();
            }
            return null;
        });
    }

    static <T> T onEdt(Callable<T> c) throws Exception {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                out.set(c.call());
            } catch (Exception e) {
                err.set(e);
            } catch (AssertionError e) {
                err.set(new RuntimeException(e));
            }
        });
        if (err.get() != null) {
            throw err.get();
        }
        return out.get();
    }

    final class Rig {
        final Path dataDir;
        final Path root;
        final PluginSettings settings;
        final TestSupport.FakeNet net = new TestSupport.FakeNet();
        final TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        final TestSupport.FakeLauncher launcher = new TestSupport.FakeLauncher();
        final TestSupport.FakeRemote remote = new TestSupport.FakeRemote();
        final EngineInstaller installer;
        final List<String> copied = new ArrayList<>();
        ClassicGamesPanel panel;

        Rig(String name, FakeRelayServer relay, String osVersion) throws Exception {
            dataDir = tmp.newFolder(name, "plugins-data", "classicgames").toPath();
            root = tmp.getRoot().toPath().resolve(name).resolve("classic-games");
            settings = PluginSettings.inDir(dataDir);
            installer = new EngineInstaller(root, Platform.MAC_X64, net, runner);
            panel = onEdt(() -> {
                ClassicGamesPanel p = new ClassicGamesPanel(dataDir, settings, s -> { }, TestSupport.SYNC, remote,
                        installer, net, runner, launcher, GameRegistry.all());
                p.osVersion = osVersion;
                p.relaySection.connector = relay;
                p.relaySection.clipboard = copied::add;
                p.relayServer(relay == null ? null : () -> "https://punchclock.example");
                p.gameList.setSelectedIndex(2);
                return p;
            });
            panels.add(panel);
        }

        Path installEngine() throws IOException {
            Path bin = root.resolve("openlf2/engine/openlf2.app/Contents/MacOS/openlf2");
            Files.createDirectories(bin.getParent());
            Files.write(bin, new byte[] {1});
            Files.write(root.resolve("openlf2/engine/.engine.properties"), "version=v1.2.0\n".getBytes());
            return bin;
        }

        Path installerFile() throws IOException {
            return OpenLF2GameTest.installer(tmp.getRoot().toPath().resolve("dl").resolve("LF2_v2.0a.exe"),
                    OpenLF2Game.INSTALLER_SIZE);
        }
    }

    /** 等背景執行緒的狀態更新（invokeLater）都跑完。 */
    static void flushEdt() throws Exception {
        for (int i = 0; i < 3; i++) {
            Thread.sleep(30);
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    @Test
    public void lf2ShowsInstallerAndRelaySectionsButNoWindowOptions() throws Exception {
        Rig r = new Rig("a", new FakeRelayServer(), "14.5");
        onEdt(() -> {
            ClassicGamesPanel p = r.panel;
            assertEquals("《小朋友齊打交 2》 OpenLF2", p.titleLabel.getText());
            assertEquals("選擇 LF2_v2.0a.exe…", p.dataButton.getText());
            assertEquals("尚未選擇原版安裝檔（LF2_v2.0a.exe 或 lf2_v20a_Setup.exe）", p.dataLabel.getText());
            assertEquals("下載免費原版安裝檔", p.freeButton.getText());
            assertTrue(p.freeButton.isVisible());
            assertFalse(p.windowedBox.isVisible());
            assertFalse(p.muteBox.isVisible());
            assertTrue(p.relaySection.isVisible());
            assertEquals("12345", p.relaySection.portField.getText());
            assertEquals("預設 12345", p.relaySection.portHint.getText());
            assertEquals("OpenLF2：未下載（第一次啟動時會自動下載）", p.engineLabel.getText());
            assertTrue(p.relaySection.createButton.isEnabled());
            assertFalse(p.relaySection.closeButton.isEnabled());
            assertEquals(RelaySection.IDLE_TEXT, p.relaySection.statusPlain());

            p.gameList.setSelectedIndex(0); // 暗黑破壞神
            assertFalse(p.relaySection.isVisible());
            assertTrue(p.windowedBox.isVisible());
            assertEquals("下載免費試玩版資料", p.freeButton.getText());
            return null;
        });
    }

    @Test
    public void macOs12ExplainsTheRequirementInsteadOfDownloading() throws Exception {
        Rig r = new Rig("b", new FakeRelayServer(), "12.7.6");
        Path inst = r.installerFile();
        onEdt(() -> {
            ClassicGamesPanel p = r.panel;
            p.setData(inst);
            assertTrue(p.engineLabel.getText(), p.engineLabel.getText().contains("需要 macOS 13 以上"));
            assertEquals("此平台不支援", p.headerState.getText());
            assertFalse(p.engineButton.isEnabled());
            assertFalse(p.startButton.isEnabled());
            p.start();
            assertEquals("OpenLF2 官方版需要 macOS 13 以上（這台是 12.7.6），請改用 Windows 或較新的 Mac",
                    p.statusLabel.getText());
            assertEquals("這台電腦無法執行官方版引擎", p.runLabel.getText());
            assertTrue("不會偷偷去下載", r.net.requested.isEmpty());
            return null;
        });
        r.installEngine(); // 使用者自己匯入了可用的引擎：可以試著啟動
        onEdt(() -> {
            r.panel.refresh();
            assertTrue(r.panel.startButton.isEnabled());
            return null;
        });
    }

    @Test
    public void startPassesInstallerConfigDirAndCustomPort() throws Exception {
        Rig r = new Rig("c", new FakeRelayServer(), "14.5");
        Path exe = r.installEngine();
        Path inst = r.installerFile();
        r.runner.handlers.put("sw_vers", c -> new CommandRunner.Result(0, "14.5"));
        onEdt(() -> {
            ClassicGamesPanel p = r.panel;
            p.setData(inst);
            assertTrue(p.dataLabel.getText(), p.dataLabel.getText().startsWith("原版安裝檔 v2.0a：LF2_v2.0a.exe"));
            p.relaySection.portField.setText("23456");
            p.start();
            return null;
        });
        List<String> cmd = r.launcher.started.get(0);
        assertEquals(exe.toString(), cmd.get(0));
        assertTrue(cmd.contains("--installer"));
        assertEquals(inst.toAbsolutePath().toString(), cmd.get(cmd.indexOf("--installer") + 1));
        assertEquals(r.root.resolve("openlf2/config").toString(), cmd.get(cmd.indexOf("--config-dir") + 1));
        assertEquals("23456", cmd.get(cmd.indexOf("--port") + 1));
        assertEquals("連線埠有記住", "23456", r.settings.getString("lf2.relay.port", ""));
        r.launcher.last.exit(0);
        flushEdt();
    }

    @Test
    public void hostCreatesRoomCopiesCodeAndClosesOnGameSwitch() throws Exception {
        FakeRelayServer relay = new FakeRelayServer();
        Rig host = new Rig("h", relay, "14.5");
        onEdt(() -> {
            host.panel.relaySection.createRoom();
            return null;
        });
        flushEdt();
        String code = onEdt(() -> {
            RelaySection s = host.panel.relaySection;
            assertNotNull(s.relay());
            assertEquals("房號 LF2-T001", s.codeLabel.getText());
            assertTrue(s.copyButton.isEnabled());
            assertTrue(s.closeButton.isEnabled());
            assertFalse(s.createButton.isEnabled());
            assertFalse(s.joinButton.isEnabled());
            assertFalse(s.portField.isEnabled());
            assertTrue(s.statusPlain(), s.statusPlain().contains("好友 0 人"));
            assertTrue(s.statusPlain().contains("「Network Game」→「Host」"));
            s.copyCode();
            assertEquals(List.of("LF2-T001"), host.copied);
            assertEquals("已複製房號 LF2-T001", host.panel.statusLabel.getText());
            return s.relay().code();
        });
        assertEquals("wss://punchclock.example/ws/game-relay?role=host&game=lf2", relay.urls.get(0));

        Rig guest = new Rig("g", relay, "14.5");
        onEdt(() -> {
            RelaySection s = guest.panel.relaySection;
            s.portField.setText(String.valueOf(GameRelayTest.freePort()));
            s.codeField.setText(code.toLowerCase());
            s.joinRoom();
            return null;
        });
        flushEdt();
        onEdt(() -> {
            RelaySection s = guest.panel.relaySection;
            assertNotNull(s.relay());
            assertTrue(s.leaveButton.isEnabled());
            assertFalse(s.copyButton.isEnabled());
            assertFalse(s.codeLabel.isVisible());
            assertTrue(s.statusPlain(), s.statusPlain().contains("已加入 LF2-T001"));
            assertTrue(s.statusPlain().contains("位址填 127.0.0.1"));
            assertTrue(guest.panel.statusLabel.getText().contains("127.0.0.1"));
            return null;
        });
        GameRelayTest.waitFor("房主看到好友", () -> {
            try {
                return onEdt(() -> host.panel.relaySection.statusPlain().contains("好友 1 人"));
            } catch (Exception e) {
                return false;
            }
        });

        // 房主切換到別的遊戲：房間關閉、加入者收到結束
        onEdt(() -> {
            host.panel.gameList.setSelectedIndex(1);
            assertNull(host.panel.relaySection.relay());
            assertEquals("已切換遊戲，房間已關閉", host.panel.statusLabel.getText());
            return null;
        });
        GameRelayTest.waitFor("加入者收到房間結束", () -> {
            try {
                return onEdt(() -> guest.panel.relaySection.relay() == null
                        && guest.panel.relaySection.statusPlain().equals("房主已關閉房間"));
            } catch (Exception e) {
                return false;
            }
        });
        onEdt(() -> {
            assertTrue("可以再加入別的房間", guest.panel.relaySection.joinButton.isEnabled());
            assertEquals(0, relay.rooms());
            return null;
        });
    }

    @Test
    public void joinFailureAndMissingServerAreShownInline() throws Exception {
        Rig r = new Rig("j", new FakeRelayServer(), "14.5");
        onEdt(() -> {
            RelaySection s = r.panel.relaySection;
            s.joinRoom();
            assertEquals("請先輸入好友給的房號", r.panel.statusLabel.getText());
            s.codeField.setText("LF2-ZZZZ");
            s.portField.setText(String.valueOf(GameRelayTest.freePort()));
            s.joinRoom();
            return null;
        });
        flushEdt();
        onEdt(() -> {
            RelaySection s = r.panel.relaySection;
            assertNull(s.relay());
            assertEquals("加入房間失敗：找不到這個房間，請確認房號", r.panel.statusLabel.getText());
            assertTrue(s.joinButton.isEnabled());
            String saved = s.portField.getText();
            s.portField.setText("80");
            s.portField.postActionEvent();
            assertEquals("不合法的埠改回上次記住的值", saved, s.portField.getText());
            assertTrue(r.panel.statusLabel.getText().contains("1024～65535"));
            return null;
        });

        Rig off = new Rig("o", null, "14.5");
        onEdt(() -> {
            RelaySection s = off.panel.relaySection;
            assertEquals(RelaySection.INFO_NO_SERVER, s.infoLabel.getText());
            assertFalse(s.createButton.isEnabled());
            assertFalse(s.joinButton.isEnabled());
            return null;
        });
    }

    @Test
    public void describeShowsGuestsPingAndAddress() {
        GameRelay.Status host = new GameRelay.Status(GameRelay.Role.HOST, true, false, "LF2-7KQ2", 1, 1, 38, 12345,
                "好友已連上遊戲");
        assertEquals("好友 1 人 · 延遲 38 ms · 連線 1 條\n在 OpenLF2 選「Network Game」→「Host」等好友連進來\n好友已連上遊戲",
                RelaySection.describe(host, 12345));
        GameRelay.Status guest = new GameRelay.Status(GameRelay.Role.GUEST, true, false, "LF2-7KQ2", 0, 0, -1, 23456,
                "已加入房間");
        assertEquals("已加入 LF2-7KQ2 · 量測延遲中\n在 OpenLF2 選「Network Game」→「Join」，位址填 127.0.0.1"
                + "（連線埠 23456，用上面的「啟動」開遊戲會自動帶入）", RelaySection.describe(guest, 12345));
        assertEquals(-1, RelaySection.parsePort("abc"));
        assertEquals(-1, RelaySection.parsePort("80"));
        assertEquals(12345, RelaySection.parsePort(" 12345 "));
    }

    // ---- 截圖 ----

    private static void invalidateAll(Container c) {
        c.invalidate();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                invalidateAll((Container) k);
            }
        }
    }

    private static BufferedImage settle(Container p, int w, int h) {
        BufferedImage img = null;
        for (int k = 0; k < 5; k++) {
            invalidateAll(p);
            img = ClassicGamesPanelTest.render(p, w, h);
        }
        return img;
    }

    /** 詳細區捲到底，讓好友連線區整個入鏡（窄視窗時清單在上、詳細區要捲）。 */
    private static void scrollTo(ClassicGamesPanel p, Component c) {
        Component k = c;
        while (k != null && !(k instanceof javax.swing.JViewport)) {
            k = k.getParent();
        }
        if (k != null) {
            javax.swing.JViewport vp = (javax.swing.JViewport) k;
            java.awt.Rectangle r = SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), vp.getView());
            vp.setViewPosition(new java.awt.Point(0, Math.max(0, Math.min(r.y - 4,
                    vp.getView().getHeight() - vp.getExtentSize().height))));
        }
    }

    static void shot(BufferedImage img, String name) throws IOException {
        List<Path> dirs = new ArrayList<>();
        dirs.add(Paths.get("target", "shots-1713"));
        Path keep = Paths.get("/workspace/screenshots-1713");
        if (Files.isDirectory(keep)) {
            dirs.add(keep);
        }
        for (Path d : dirs) {
            Files.createDirectories(d);
            ImageIO.write(img, "png", d.resolve(name).toFile());
        }
    }

    @Test
    public void screenshotsHostAndGuestAtThreeWidths() throws Exception {
        FakeRelayServer relay = new FakeRelayServer();
        Rig host = new Rig("sh", relay, "14.5");
        Path exe = host.installEngine();
        Path inst = host.installerFile();
        onEdt(() -> {
            host.panel.setData(inst);
            host.panel.relaySection.createRoom();
            return null;
        });
        flushEdt();
        Rig guest = new Rig("sg", relay, "14.5");
        guest.installEngine();
        int guestPort = GameRelayTest.freePort();
        onEdt(() -> {
            guest.panel.setData(inst);
            RelaySection s = guest.panel.relaySection;
            s.codeField.setText(host.panel.relaySection.relay().code());
            s.portField.setText(String.valueOf(guestPort));
            s.joinRoom();
            return null;
        });
        flushEdt();
        Rig mac12 = new Rig("s12", relay, "12.7.6");
        onEdt(() -> {
            mac12.panel.setData(inst);
            return null;
        });
        onEdt(() -> {
            ClassicGamesPanel hp = host.panel;
            // 畫面上的數字用固定值，截圖穩定
            hp.relaySection.onStatus(new GameRelay.Status(GameRelay.Role.HOST, true, false, "LF2-T001", 1, 1, 38,
                    12345, "好友已連上遊戲"));
            guest.panel.relaySection.onStatus(new GameRelay.Status(GameRelay.Role.GUEST, true, false, "LF2-T001", 0,
                    1, 41, 12345, "遊戲已連上，正在轉發"));
            guest.panel.relaySection.portField.setText("12345");
            hp.status("房間已建立：LF2-T001，把房號給好友");
            guest.panel.status("已加入房間 LF2-T001：在 OpenLF2 選「Network Game」→「Join」，位址填 127.0.0.1");

            int[][] sizes = {{960, 600}, {520, 680}, {380, 760}};
            String[] names = {"wide", "narrow", "tight"};
            for (int i = 0; i < sizes.length; i++) {
                int w = sizes[i][0];
                int h = sizes[i][1];
                for (Object[] v : new Object[][] {{hp, "host"}, {guest.panel, "guest"}}) {
                    ClassicGamesPanel p = (ClassicGamesPanel) v[0];
                    settle(p, w, h);
                    ClassicGamesPanelTest.assertInside(p, p);
                    assertTrue(p.relaySection.getWidth() <= w);
                    shot(settle(p, w, h), v[1] + "-top-" + names[i] + ".png");
                    scrollTo(p, p.relaySection);
                    BufferedImage img = settle(p, w, h);
                    ClassicGamesPanelTest.assertInside(p, p);
                    shot(img, v[1] + "-relay-" + names[i] + ".png");
                    scrollTo(p, p.titleLabel);
                }
            }
            settle(mac12.panel, 520, 680);
            shot(settle(mac12.panel, 520, 680), "mac12-narrow.png");
            // 遊戲清單選中《小朋友齊打交 2》時的對比（選取列）
            shot(ClassicGamesPanelTest.render(hp.gameList, 170, 90), "list-selected.png");
            return null;
        });
        assertTrue(Files.isRegularFile(exe));
    }
}
