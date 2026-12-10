package com.example.plugin.gb;

import eu.rekawek.coffeegb.controller.ButtonListener;
import eu.rekawek.coffeegb.controller.ButtonListener.Button;
import eu.rekawek.coffeegb.controller.Controller;

import java.awt.event.KeyEvent;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 鍵盤對應（#1668）：方向鍵／WASD＝十字鍵、Z／J＝A、X／K＝B、Enter＝Start、Shift／Backspace＝Select；P 由面板處理成暫停。
 * 按鍵事件在 Swing 事件緒進來，先排進佇列，由模擬器執行緒在每個畫面開始前套用（不跨執行緒碰模擬器狀態）。
 */
final class GbKeys implements Controller {

    static final Map<Integer, Button> MAP;

    static {
        Map<Integer, Button> m = new HashMap<>();
        m.put(KeyEvent.VK_UP, Button.UP);
        m.put(KeyEvent.VK_DOWN, Button.DOWN);
        m.put(KeyEvent.VK_LEFT, Button.LEFT);
        m.put(KeyEvent.VK_RIGHT, Button.RIGHT);
        m.put(KeyEvent.VK_KP_UP, Button.UP);
        m.put(KeyEvent.VK_KP_DOWN, Button.DOWN);
        m.put(KeyEvent.VK_KP_LEFT, Button.LEFT);
        m.put(KeyEvent.VK_KP_RIGHT, Button.RIGHT);
        m.put(KeyEvent.VK_W, Button.UP);
        m.put(KeyEvent.VK_S, Button.DOWN);
        m.put(KeyEvent.VK_A, Button.LEFT);
        m.put(KeyEvent.VK_D, Button.RIGHT);
        m.put(KeyEvent.VK_Z, Button.A);
        m.put(KeyEvent.VK_J, Button.A);
        m.put(KeyEvent.VK_X, Button.B);
        m.put(KeyEvent.VK_K, Button.B);
        m.put(KeyEvent.VK_ENTER, Button.START);
        m.put(KeyEvent.VK_SHIFT, Button.SELECT);
        m.put(KeyEvent.VK_BACK_SPACE, Button.SELECT);
        MAP = Collections.unmodifiableMap(m);
    }

    /** 暫停／繼續。 */
    static final int PAUSE_KEY = KeyEvent.VK_P;

    static Button buttonFor(int keyCode) {
        return MAP.get(keyCode);
    }

    private final ConcurrentLinkedQueue<Object[]> events = new ConcurrentLinkedQueue<>();
    /** 事件緒這邊目前按著的鍵（同一個按鈕可能由兩個鍵按著，例如 ↑ 與 W）。 */
    private final Map<Integer, Button> held = new HashMap<>();
    private volatile ButtonListener listener;

    @Override
    public void setButtonListener(ButtonListener listener) {
        this.listener = listener;
    }

    /** 事件緒：鍵按下；有對應按鈕時回傳 true（呼叫端 consume）。 */
    boolean press(int keyCode) {
        Button b = buttonFor(keyCode);
        if (b == null) {
            return false;
        }
        if (held.put(keyCode, b) == null && !held.entrySet().stream()
                .anyMatch(e -> e.getKey() != keyCode && e.getValue() == b)) {
            events.add(new Object[] {b, Boolean.TRUE});
        }
        return true;
    }

    /** 事件緒：鍵放開。 */
    boolean release(int keyCode) {
        Button b = held.remove(keyCode);
        if (b == null) {
            return buttonFor(keyCode) != null;
        }
        if (!held.containsValue(b)) {
            events.add(new Object[] {b, Boolean.FALSE});
        }
        return true;
    }

    /** 事件緒：失去焦點時全部放開，避免卡鍵。 */
    void releaseAll() {
        Set<Button> pressed = EnumSet.noneOf(Button.class);
        pressed.addAll(held.values());
        held.clear();
        for (Button b : pressed) {
            events.add(new Object[] {b, Boolean.FALSE});
        }
    }

    /** 模擬器執行緒：套用排隊中的按鍵。 */
    void drain() {
        ButtonListener l = listener;
        Object[] e;
        while ((e = events.poll()) != null) {
            if (l != null) {
                if ((Boolean) e[1]) {
                    l.onButtonPress((Button) e[0]);
                } else {
                    l.onButtonRelease((Button) e[0]);
                }
            }
        }
    }

    int pending() {
        return events.size();
    }
}
