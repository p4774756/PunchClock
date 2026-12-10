package com.example.plugin.doom;

import g.Signals;
import g.Signals.ScanCode;
import org.junit.Test;

import javax.swing.JPanel;
import java.awt.event.KeyEvent;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * #1659 合成的 KeyEvent 必須帶正確的 keyLocation，否則 Mocha Doom 的 Signals.getScanCode 一律回 SC_NULL，
 * 所有按鍵都被丟掉。這裡把面板組出的事件直接餵給引擎的 getScanCode 驗證。
 */
public class Issue1659KeyLocationTest {

    private static final int[] PANEL_KEYS = {
            KeyEvent.VK_W, KeyEvent.VK_A, KeyEvent.VK_S, KeyEvent.VK_D,
            KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT,
            KeyEvent.VK_SPACE, KeyEvent.VK_E, KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_ALT,
            KeyEvent.VK_ESCAPE, KeyEvent.VK_P, KeyEvent.VK_PAUSE, KeyEvent.VK_ENTER, KeyEvent.VK_TAB,
            KeyEvent.VK_1, KeyEvent.VK_2, KeyEvent.VK_3, KeyEvent.VK_4, KeyEvent.VK_5, KeyEvent.VK_6,
            KeyEvent.VK_7, KeyEvent.VK_8, KeyEvent.VK_9, KeyEvent.VK_0,
            KeyEvent.VK_Y, KeyEvent.VK_N, KeyEvent.VK_COMMA, KeyEvent.VK_PERIOD, KeyEvent.VK_BACK_SPACE
    };

    private final JPanel view = new JPanel();

    @Test
    public void everyForwardedKeyResolvesToARealScanCode() {
        Set<Integer> engineKeys = new LinkedHashSet<>();
        for (int key : PANEL_KEYS) {
            for (int mapped : KeyMapper.map(key)) {
                engineKeys.add(mapped);
            }
        }
        for (int mapped : engineKeys) {
            for (boolean down : new boolean[] {true, false}) {
                KeyEvent e = DoomPanel.syntheticEvent(view, down, 0L, mapped, KeyEvent.KEY_LOCATION_UNKNOWN);
                assertNotEquals("VK " + KeyEvent.getKeyText(mapped) + (down ? " 按下" : " 放開"),
                        ScanCode.SC_NULL, Signals.getScanCode(e));
            }
        }
    }

    @Test
    public void commonDoomKeysMapToTheExpectedScanCodes() {
        assertEquals(ScanCode.SC_UP, scan(KeyEvent.VK_W));
        assertEquals(ScanCode.SC_DOWN, scan(KeyEvent.VK_S));
        assertEquals(ScanCode.SC_COMMA, scan(KeyEvent.VK_A));
        assertEquals(ScanCode.SC_PERIOD, scan(KeyEvent.VK_D));
        assertEquals(ScanCode.SC_SPACE, scan(KeyEvent.VK_E));
        assertEquals(ScanCode.SC_PAUSE, scan(KeyEvent.VK_P));
        assertEquals(ScanCode.SC_ESCAPE, scan(KeyEvent.VK_ESCAPE));
        assertEquals(ScanCode.SC_LEFT, scan(KeyEvent.VK_LEFT));
        assertEquals(ScanCode.SC_RIGHT, scan(KeyEvent.VK_RIGHT));
        assertEquals(ScanCode.SC_ENTER, scan(KeyEvent.VK_ENTER));
        assertEquals(ScanCode.SC_TAB, scan(KeyEvent.VK_TAB));
        assertEquals(ScanCode.SC_Y, scan(KeyEvent.VK_Y));
        assertEquals(ScanCode.SC_N, scan(KeyEvent.VK_N));
        assertEquals(ScanCode.SC_1, scan(KeyEvent.VK_1));
        assertEquals(ScanCode.SC_7, scan(KeyEvent.VK_7));
        assertEquals(ScanCode.SC_LCTRL, scan(KeyEvent.VK_CONTROL));
        assertEquals(ScanCode.SC_LSHIFT, scan(KeyEvent.VK_SHIFT));
        assertEquals(ScanCode.SC_LALT, scan(KeyEvent.VK_ALT));
    }

    @Test
    public void spaceFiresAndInteracts() {
        int[] mapped = KeyMapper.map(KeyEvent.VK_SPACE);
        assertEquals(2, mapped.length);
        assertEquals(ScanCode.SC_LCTRL, scanOfMapped(mapped[0]));
        assertEquals(ScanCode.SC_SPACE, scanOfMapped(mapped[1]));
    }

    @Test
    public void modifiersDefaultToLeftAndOthersToStandard() {
        for (int k : new int[] {KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_ALT}) {
            assertEquals(KeyEvent.KEY_LOCATION_LEFT, DoomPanel.defaultLocation(k));
        }
        for (int k : new int[] {KeyEvent.VK_W, KeyEvent.VK_UP, KeyEvent.VK_SPACE, KeyEvent.VK_PAUSE, KeyEvent.VK_ESCAPE}) {
            assertEquals(KeyEvent.KEY_LOCATION_STANDARD, DoomPanel.defaultLocation(k));
        }
    }

    @Test
    public void sourceLocationIsKeptWhenKnown() {
        KeyEvent right = DoomPanel.syntheticEvent(view, true, 0L, KeyEvent.VK_SHIFT, KeyEvent.KEY_LOCATION_RIGHT);
        assertEquals(KeyEvent.KEY_LOCATION_RIGHT, right.getKeyLocation());
        assertEquals(ScanCode.SC_RSHIFT, Signals.getScanCode(right));
        KeyEvent pad = DoomPanel.syntheticEvent(view, true, 0L, KeyEvent.VK_NUMPAD4, KeyEvent.KEY_LOCATION_NUMPAD);
        assertEquals(ScanCode.SC_NUMKEY4, Signals.getScanCode(pad));
    }

    @Test
    public void legacySixArgEventWasDropped() {
        // 修正前的寫法：6 參數建構子，location 預設 UNKNOWN，引擎查不到鍵碼
        KeyEvent old = new KeyEvent(view, KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_UP, KeyEvent.CHAR_UNDEFINED);
        assertEquals(ScanCode.SC_NULL, Signals.getScanCode(old));
    }

    private ScanCode scan(int panelKey) {
        int[] mapped = KeyMapper.map(panelKey);
        return scanOfMapped(mapped[mapped.length - 1]);
    }

    private ScanCode scanOfMapped(int engineKey) {
        return Signals.getScanCode(
                DoomPanel.syntheticEvent(view, true, 0L, engineKey, KeyEvent.KEY_LOCATION_UNKNOWN));
    }
}
