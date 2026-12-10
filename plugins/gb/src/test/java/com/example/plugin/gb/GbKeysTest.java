package com.example.plugin.gb;

import eu.rekawek.coffeegb.controller.ButtonListener;
import eu.rekawek.coffeegb.controller.ButtonListener.Button;
import org.junit.Test;

import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1668 鍵盤對應與按鍵佇列。 */
public class GbKeysTest {

    @Test
    public void mappingMatchesIssue() {
        assertEquals(Button.UP, GbKeys.buttonFor(KeyEvent.VK_UP));
        assertEquals(Button.UP, GbKeys.buttonFor(KeyEvent.VK_W));
        assertEquals(Button.DOWN, GbKeys.buttonFor(KeyEvent.VK_S));
        assertEquals(Button.LEFT, GbKeys.buttonFor(KeyEvent.VK_A));
        assertEquals(Button.RIGHT, GbKeys.buttonFor(KeyEvent.VK_D));
        assertEquals(Button.A, GbKeys.buttonFor(KeyEvent.VK_Z));
        assertEquals(Button.A, GbKeys.buttonFor(KeyEvent.VK_J));
        assertEquals(Button.B, GbKeys.buttonFor(KeyEvent.VK_X));
        assertEquals(Button.B, GbKeys.buttonFor(KeyEvent.VK_K));
        assertEquals(Button.START, GbKeys.buttonFor(KeyEvent.VK_ENTER));
        assertEquals(Button.SELECT, GbKeys.buttonFor(KeyEvent.VK_SHIFT));
        assertEquals(Button.SELECT, GbKeys.buttonFor(KeyEvent.VK_BACK_SPACE));
        assertNull(GbKeys.buttonFor(KeyEvent.VK_P));
        assertEquals(KeyEvent.VK_P, GbKeys.PAUSE_KEY);
        assertNull(GbKeys.buttonFor(KeyEvent.VK_Q));
    }

    @Test
    public void eventsAreQueuedUntilDrainedAndDuplicatesCollapse() {
        GbKeys keys = new GbKeys();
        List<String> seen = new ArrayList<>();
        keys.setButtonListener(new ButtonListener() {
            @Override
            public void onButtonPress(Button button) {
                seen.add("+" + button);
            }

            @Override
            public void onButtonRelease(Button button) {
                seen.add("-" + button);
            }
        });
        assertTrue(keys.press(KeyEvent.VK_UP));
        assertTrue(keys.press(KeyEvent.VK_W));   // 同一個按鈕，不重複送
        assertTrue(keys.press(KeyEvent.VK_UP));  // 自動重複，不重複送
        assertFalse(keys.press(KeyEvent.VK_Q));
        assertTrue(seen.isEmpty());
        keys.drain();
        assertEquals(List.of("+UP"), seen);
        keys.release(KeyEvent.VK_UP);            // W 還按著
        keys.drain();
        assertEquals(List.of("+UP"), seen);
        keys.release(KeyEvent.VK_W);
        keys.drain();
        assertEquals(List.of("+UP", "-UP"), seen);
    }

    @Test
    public void releaseAllUnsticksKeys() {
        GbKeys keys = new GbKeys();
        List<String> seen = new ArrayList<>();
        keys.setButtonListener(new ButtonListener() {
            @Override
            public void onButtonPress(Button button) {
                seen.add("+" + button);
            }

            @Override
            public void onButtonRelease(Button button) {
                seen.add("-" + button);
            }
        });
        keys.press(KeyEvent.VK_Z);
        keys.press(KeyEvent.VK_RIGHT);
        keys.releaseAll();
        assertEquals(4, keys.pending());
        keys.drain();
        assertEquals(0, keys.pending());
        assertTrue(seen.containsAll(List.of("+A", "+RIGHT", "-A", "-RIGHT")));
        assertEquals(2, seen.indexOf("-A") > seen.indexOf("+A") ? 2 : -1);
        keys.releaseAll();
        assertEquals(0, keys.pending());
    }
}
