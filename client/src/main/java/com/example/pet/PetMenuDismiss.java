package com.example.pet;

import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;

/**
 * 桌寵右鍵選單何時該收起。純判斷、不含 Swing，方便單測。
 */
final class PetMenuDismiss {

    static final long AUTO_CLOSE_MS = 4_000L;
    /** 打開後短暫忽略 focus-lost，避免焦點從寵物轉到選單時把自己關掉。 */
    static final long FOCUS_ARM_GRACE_MS = 250L;

    private PetMenuDismiss() {
    }

    static boolean shouldCloseOnToggle(boolean menuVisible) {
        return menuVisible;
    }

    static boolean shouldCloseOnEscape(boolean menuVisible, int keyCode) {
        return menuVisible && keyCode == KeyEvent.VK_ESCAPE;
    }

    /**
     * 看板本身不收鍵。Esc 只會進已取得鍵盤焦點的視窗；
     * 還沒有焦點時，按鍵不會進這個行程，開啟時必須主動要焦點。
     */
    static boolean needsKeyboardFocus(boolean petWindowFocused) {
        return !petWindowFocused;
    }

    static boolean shouldCloseOnFocusLost(boolean menuVisible, boolean focusMovedToMenu) {
        return menuVisible && !focusMovedToMenu;
    }

    static boolean shouldIgnoreFocusLostWhileArming(long nowMs, long armedAtMs) {
        return armedAtMs >= 0L && nowMs - armedAtMs < FOCUS_ARM_GRACE_MS;
    }

    static boolean shouldCloseOnOutsideClick(boolean menuVisible, boolean clickInsideMenu) {
        return shouldCloseOnOutsideClick(menuVisible, clickInsideMenu, false);
    }

    /**
     * 點在選單外面要收起。打開選單的那一次滑鼠事件不可立刻把自己關掉。
     */
    static boolean shouldCloseOnOutsideClick(boolean menuVisible, boolean clickInsideMenu, boolean openingEvent) {
        return shouldCloseOnOutsideClick(menuVisible, clickInsideMenu, openingEvent, false);
    }

    /**
     * 點在萌寵本體上不要當「外面」先關，否則全域 listener 先收起後，
     * 本體的右鍵手勢又會把面板打開。讓本體自己用 {@link #shouldCloseOnToggle} 切換。
     */
    static boolean shouldCloseOnOutsideClick(boolean menuVisible, boolean clickInsideMenu,
                                             boolean openingEvent, boolean clickOnPet) {
        return menuVisible && !clickInsideMenu && !openingEvent && !clickOnPet;
    }

    /** 打開選單的那一次 pressed／released，用時間戳辨識同一個 AWT 事件。 */
    static boolean isOpeningEvent(long eventWhen, long openedWithWhen) {
        return openedWithWhen >= 0L && eventWhen == openedWithWhen;
    }

    /** 左鍵、右鍵或中鍵點外面都應關閉。 */
    static boolean isDismissButton(int button) {
        return button == MouseEvent.BUTTON1
                || button == MouseEvent.BUTTON2
                || button == MouseEvent.BUTTON3;
    }

    /**
     * @param leftAtMs 游標離開選單的時間；仍在選單上或尚未離開時為 -1
     */
    static boolean shouldAutoClose(boolean menuVisible, boolean mouseInsideMenu, long leftAtMs, long nowMs) {
        if (!menuVisible || mouseInsideMenu || leftAtMs < 0L) {
            return false;
        }
        return nowMs - leftAtMs >= AUTO_CLOSE_MS;
    }

    static long updateLeftAt(boolean mouseInsideMenu, long currentLeftAt, long nowMs) {
        if (mouseInsideMenu) {
            return -1L;
        }
        return currentLeftAt < 0L ? nowMs : currentLeftAt;
    }
}
