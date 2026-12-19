package com.example.plugin.dosbox;

import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.Locale;

/**
 * 經典 DOS 遊玩中的快捷鍵：
 * <ul>
 *   <li>暫停／繼續：⌘⇧P（macOS）或 Ctrl+Shift+P（所有平台）</li>
 *   <li>切換音效：⌘⇧M（macOS）或 Ctrl+Shift+M（所有平台）</li>
 * </ul>
 *
 * <p>以 {@link KeyboardFocusManager} 的 {@link KeyEventDispatcher} 攔截，因此即使鍵盤焦點在
 * jDOSBox 遊戲畫布（畫布會把按鍵轉送進 DOS 遊戲）也能生效；命中的按下、放開與輸入字元事件都會被吃掉，
 * 不會把 P／M 送進遊戲。只有在遊玩頁顯示、遊戲執行中且焦點位於本外掛面板內時才作用。
 */
final class DosboxGameShortcuts implements KeyEventDispatcher {

    enum Action { NONE, PAUSE, MUTE }

    interface Host {
        /** 遊玩頁顯示中且遊戲執行中，而且事件來源元件位於本外掛面板內。 */
        boolean shortcutsActive(KeyEvent event);

        void togglePause();

        void toggleMute();
    }

    private final Host host;
    private final boolean mac;
    private boolean installed;
    /** 命中快捷鍵後，同一個 P／M 的放開事件即使修飾鍵已先放開也要吃掉。 */
    private boolean swallowPauseRelease;
    private boolean swallowMuteRelease;

    DosboxGameShortcuts(Host host, boolean mac) {
        this.host = host;
        this.mac = mac;
    }

    static boolean isMacOs() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    static String pauseShortcutLabel(boolean mac) {
        return mac ? "⌘⇧P" : "Ctrl+Shift+P";
    }

    static String muteShortcutLabel(boolean mac) {
        return mac ? "⌘⇧M" : "Ctrl+Shift+M";
    }

    static String pauseTooltip(boolean mac) {
        return mac ? "暫停／繼續（⌘⇧P 或 Ctrl+Shift+P）" : "暫停／繼續（Ctrl+Shift+P）";
    }

    static String muteTooltip(boolean mac) {
        return mac ? "切換音效（⌘⇧M 或 Ctrl+Shift+M）" : "切換音效（Ctrl+Shift+M）";
    }

    static String hintText(boolean mac) {
        return "快捷鍵：" + pauseShortcutLabel(mac) + " 暫停／繼續 ｜ " + muteShortcutLabel(mac) + " 音效開關";
    }

    /** 判斷按鍵事件是否為暫停或音效快捷鍵（不含放開事件的補吃判斷）。 */
    static Action match(int keyCode, char keyChar, int modifiersEx, boolean mac) {
        int key;
        if (keyCode == KeyEvent.VK_P || keyChar == 'p' || keyChar == 'P') {
            key = KeyEvent.VK_P;
        } else if (keyCode == KeyEvent.VK_M || keyChar == 'm' || keyChar == 'M') {
            key = KeyEvent.VK_M;
        } else {
            return Action.NONE;
        }
        if ((modifiersEx & InputEvent.SHIFT_DOWN_MASK) == 0) {
            return Action.NONE;
        }
        if ((modifiersEx & (InputEvent.ALT_DOWN_MASK | InputEvent.ALT_GRAPH_DOWN_MASK)) != 0) {
            return Action.NONE;
        }
        boolean ctrl = (modifiersEx & InputEvent.CTRL_DOWN_MASK) != 0;
        boolean meta = (modifiersEx & InputEvent.META_DOWN_MASK) != 0;
        if (!ctrl && !(mac && meta)) {
            return Action.NONE;
        }
        return key == KeyEvent.VK_P ? Action.PAUSE : Action.MUTE;
    }

    void install() {
        if (installed) {
            return;
        }
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this);
        installed = true;
    }

    void uninstall() {
        if (!installed) {
            return;
        }
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(this);
        installed = false;
        swallowPauseRelease = false;
        swallowMuteRelease = false;
    }

    boolean isInstalled() {
        return installed;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e == null || !installed) {
            return false;
        }
        int id = e.getID();
        int code = e.getKeyCode();

        if (id == KeyEvent.KEY_RELEASED) {
            if (code == KeyEvent.VK_P && swallowPauseRelease) {
                swallowPauseRelease = false;
                e.consume();
                return true;
            }
            if (code == KeyEvent.VK_M && swallowMuteRelease) {
                swallowMuteRelease = false;
                e.consume();
                return true;
            }
        }

        char ch = e.getKeyChar();
        Action action = match(code, id == KeyEvent.KEY_TYPED ? ch : KeyEvent.CHAR_UNDEFINED, e.getModifiersEx(), mac);
        if (action == Action.NONE) {
            return false;
        }
        if (!host.shortcutsActive(e)) {
            return false;
        }
        e.consume();
        if (id == KeyEvent.KEY_PRESSED) {
            if (action == Action.PAUSE) {
                boolean repeat = swallowPauseRelease;
                swallowPauseRelease = true;
                if (repeat) {
                    return true;
                }
                host.togglePause();
            } else {
                boolean repeat = swallowMuteRelease;
                swallowMuteRelease = true;
                if (repeat) {
                    return true;
                }
                host.toggleMute();
            }
        }
        // KEY_TYPED 與重複的 KEY_PRESSED 以外事件：只吃掉，不再切換
        return true;
    }
}
