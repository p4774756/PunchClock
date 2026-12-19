package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import com.example.plugin.PluginTheme;
import jdos.gui.EmbeddedDosboxHost;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DosboxGameShortcutsTest {

    private static final int SHIFT = InputEvent.SHIFT_DOWN_MASK;
    private static final int CTRL = InputEvent.CTRL_DOWN_MASK;
    private static final int META = InputEvent.META_DOWN_MASK;
    private static final int ALT = InputEvent.ALT_DOWN_MASK;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void macMatchesCmdShiftAndCtrlShift() {
        assertEquals(DosboxGameShortcuts.Action.PAUSE, DosboxGameShortcuts.match(KeyEvent.VK_P, 'P', META | SHIFT, true));
        assertEquals(DosboxGameShortcuts.Action.PAUSE, DosboxGameShortcuts.match(KeyEvent.VK_P, 'P', CTRL | SHIFT, true));
        assertEquals(DosboxGameShortcuts.Action.MUTE, DosboxGameShortcuts.match(KeyEvent.VK_M, 'M', META | SHIFT, true));
        assertEquals(DosboxGameShortcuts.Action.MUTE, DosboxGameShortcuts.match(KeyEvent.VK_M, 'M', CTRL | SHIFT, true));
        // KEY_TYPED 事件沒有 keyCode，靠字元判斷
        assertEquals(DosboxGameShortcuts.Action.PAUSE, DosboxGameShortcuts.match(KeyEvent.VK_UNDEFINED, 'P', META | SHIFT, true));
    }

    @Test
    public void windowsLinuxMatchCtrlShiftOnly() {
        assertEquals(DosboxGameShortcuts.Action.PAUSE, DosboxGameShortcuts.match(KeyEvent.VK_P, 'P', CTRL | SHIFT, false));
        assertEquals(DosboxGameShortcuts.Action.MUTE, DosboxGameShortcuts.match(KeyEvent.VK_M, 'M', CTRL | SHIFT, false));
        assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_P, 'P', META | SHIFT, false));
        assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_M, 'M', META | SHIFT, false));
    }

    @Test
    public void plainKeysAndGameModifiersDoNotTrigger() {
        for (boolean mac : new boolean[] {true, false}) {
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_P, 'p', 0, mac));
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_M, 'm', 0, mac));
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_P, 'P', SHIFT, mac));
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_M, 'M', SHIFT, mac));
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_M, 'm', META, mac));
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_P, 'p', CTRL, mac));
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_P, 'p', META, mac));
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_P, 'P', CTRL | SHIFT | ALT, mac));
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_M, 'M', META | SHIFT | ALT, mac));
            // 遊戲常用鍵
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_SPACE, ' ', CTRL | SHIFT, mac));
            assertEquals(DosboxGameShortcuts.Action.NONE, DosboxGameShortcuts.match(KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED, CTRL, mac));
        }
    }

    @Test
    public void hintLabelsAreTraditionalAndPlatformSpecific() {
        assertEquals("⌘⇧P", DosboxGameShortcuts.pauseShortcutLabel(true));
        assertEquals("Ctrl+Shift+M", DosboxGameShortcuts.muteShortcutLabel(false));
        assertTrue(DosboxGameShortcuts.pauseTooltip(true).contains("⌘⇧P"));
        assertTrue(DosboxGameShortcuts.muteTooltip(false).contains("Ctrl+Shift+M"));
        assertTrue(DosboxGameShortcuts.hintText(false).contains("暫停／繼續"));
    }

    private static KeyEvent key(Component source, int id, int code, char ch, int mods) {
        return new KeyEvent(source, id, System.currentTimeMillis(), mods, code, ch);
    }

    private static final class Session {
        DosboxPanel panel;
    }

    private Session startSession() throws Exception {
        Path gameDir = tmp.newFolder().toPath();
        Path dataDir = tmp.newFolder().toPath();
        Path settingsDir = tmp.newFolder().toPath();
        Session s = new Session();
        SwingUtilities.invokeAndWait(() -> {
            s.panel = new DosboxPanel(PluginSettings.inDir(settingsDir), dataDir, PluginTheme.fromUIManager(), null);
            // CI 以 -Djava.awt.headless=true 執行，不能建立視窗；面板本身即可作為按鍵事件來源
            s.panel.setSize(800, 600);
            s.panel.doLayout();
        });
        DosGameEntry entry = DosGameEntry.fromDirectory(gameDir);
        DosboxConfigHelper.LaunchOption option = new DosboxConfigHelper.LaunchOption(
                "command.com", Collections.<String>emptyList(), false);
        SwingUtilities.invokeAndWait(() -> s.panel.launchGame(entry, option));
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            EmbeddedDosboxHost h = s.panel.getActiveHostForTest();
            if (h != null && h.isRunning()) {
                break;
            }
            Thread.sleep(100);
        }
        assertTrue("模擬器應已啟動", s.panel.getActiveHostForTest() != null && s.panel.getActiveHostForTest().isRunning());
        return s;
    }

    private static void close(Session s) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            s.panel.shutdown();
        });
    }

    @Test
    public void shortcutsTogglePauseAndMuteFromGameCanvasAndAreConsumed() throws Exception {
        Session s = startSession();
        try {
            DosboxGameShortcuts shortcuts = s.panel.getGameShortcutsForTest();
            assertTrue("啟動遊戲後應註冊快捷鍵攔截", shortcuts.isInstalled());
            boolean mac = DosboxGameShortcuts.isMacOs();
            Component canvas = s.panel.getCanvasPanelForTest();
            EmbeddedDosboxHost host = s.panel.getActiveHostForTest();

            int cmdOrCtrl = mac ? META : CTRL;
            // 暫停
            KeyEvent pause = key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P, 'P', cmdOrCtrl | SHIFT);
            assertTrue(shortcuts.dispatchKeyEvent(pause));
            assertTrue("快捷鍵應被吃掉，不送進 DOS 遊戲", pause.isConsumed());
            assertTrue(host.isPaused());
            assertEquals("繼續", s.panel.getPauseButtonForTest().getText());

            // 長按重複的 KEY_PRESSED 不再切換
            KeyEvent repeat = key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P, 'P', cmdOrCtrl | SHIFT);
            assertTrue(shortcuts.dispatchKeyEvent(repeat));
            assertTrue(host.isPaused());
            // 放開 P 時修飾鍵已先放開，也要吃掉
            KeyEvent release = key(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_P, 'p', 0);
            assertTrue(shortcuts.dispatchKeyEvent(release));
            assertTrue(release.isConsumed());

            // Ctrl+Shift+P 繼續
            KeyEvent resume = key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P, 'P', CTRL | SHIFT);
            assertTrue(shortcuts.dispatchKeyEvent(resume));
            assertFalse(host.isPaused());
            shortcuts.dispatchKeyEvent(key(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_P, 'p', CTRL | SHIFT));

            // 音效：啟動預設靜音
            assertTrue(s.panel.isMutedForTest());
            KeyEvent mute = key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_M, 'M', cmdOrCtrl | SHIFT);
            assertTrue(shortcuts.dispatchKeyEvent(mute));
            assertTrue(mute.isConsumed());
            assertFalse(s.panel.isMutedForTest());
            assertEquals("音效：開", s.panel.getMuteButtonForTest().getText());
            shortcuts.dispatchKeyEvent(key(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_M, 'm', 0));
            KeyEvent mute2 = key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_M, 'M', CTRL | SHIFT);
            assertTrue(shortcuts.dispatchKeyEvent(mute2));
            assertTrue(s.panel.isMutedForTest());

            // 一般 P、M、⌘M 不觸發也不吃掉
            for (KeyEvent plain : new KeyEvent[] {
                    key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P, 'p', 0),
                    key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_M, 'm', 0),
                    key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_M, 'm', META),
                    key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P, 'P', SHIFT)}) {
                assertFalse(shortcuts.dispatchKeyEvent(plain));
                assertFalse(plain.isConsumed());
            }
            assertFalse(host.isPaused());
            assertTrue(s.panel.isMutedForTest());

            // 停止後移除攔截
            SwingUtilities.invokeAndWait(() -> s.panel.stopAndReturnToPicker("test"));
            assertFalse("停止遊戲後應移除快捷鍵攔截", shortcuts.isInstalled());
            KeyEvent afterStop = key(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P, 'P', CTRL | SHIFT);
            assertFalse(shortcuts.dispatchKeyEvent(afterStop));
        } finally {
            close(s);
        }
    }

    @Test
    public void shutdownRemovesDispatcher() throws Exception {
        Session s = startSession();
        DosboxGameShortcuts shortcuts = s.panel.getGameShortcutsForTest();
        close(s);
        assertFalse(shortcuts.isInstalled());
    }

    @Test
    public void launcherMenuDoesNotRegisterDispatcher() throws Exception {
        Path dataDir = tmp.newFolder().toPath();
        Path settingsDir = tmp.newFolder().toPath();
        DosboxPanel[] holder = new DosboxPanel[1];
        SwingUtilities.invokeAndWait(() -> holder[0] =
                new DosboxPanel(PluginSettings.inDir(settingsDir), dataDir, PluginTheme.fromUIManager(), null));
        try {
            assertFalse(holder[0].getGameShortcutsForTest().isInstalled());
        } finally {
            SwingUtilities.invokeAndWait(() -> holder[0].shutdown());
        }
    }
}
