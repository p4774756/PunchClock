package com.example.plugin.doom;

import java.awt.event.KeyEvent;

/**
 * 面板鍵位 → Doom 原生鍵位（#1644）。Doom 預設：方向鍵移動、Ctrl 開火、空白鍵互動、
 * 逗號／句號平移、Esc 選單、Pause 暫停。這裡另外加上：
 * <ul>
 *   <li>W／S 前進後退，A／D 左右平移；</li>
 *   <li>空白鍵同時開火與互動，E 互動；</li>
 *   <li>P 暫停（等同 Pause）。</li>
 * </ul>
 */
final class KeyMapper {

    private static final int[] NONE = new int[0];

    private KeyMapper() {
    }

    /** 一個實體鍵對應的 Doom 鍵碼（{@link KeyEvent} 的 VK_*）；空陣列代表不送。 */
    static int[] map(int keyCode) {
        switch (keyCode) {
            case KeyEvent.VK_W:
                return new int[] {KeyEvent.VK_UP};
            case KeyEvent.VK_S:
                return new int[] {KeyEvent.VK_DOWN};
            case KeyEvent.VK_A:
                return new int[] {KeyEvent.VK_COMMA};
            case KeyEvent.VK_D:
                return new int[] {KeyEvent.VK_PERIOD};
            case KeyEvent.VK_E:
                return new int[] {KeyEvent.VK_SPACE};
            case KeyEvent.VK_SPACE:
                return new int[] {KeyEvent.VK_CONTROL, KeyEvent.VK_SPACE};
            case KeyEvent.VK_P:
                return new int[] {KeyEvent.VK_PAUSE};
            case KeyEvent.VK_UNDEFINED:
                return NONE;
            default:
                return new int[] {keyCode};
        }
    }

    /** 面板底部的鍵位說明。 */
    static final String LEGEND =
            "方向鍵／WASD 移動　Ctrl／空白鍵 開火　E／空白鍵 互動　Esc 選單　P 暫停　數字鍵 換武器";
}
