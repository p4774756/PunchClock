package com.example.plugin.doom;

import org.junit.Test;

import java.awt.event.KeyEvent;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1644 鍵位：WASD 移動、Ctrl／空白鍵開火、E／空白鍵互動、Esc 選單、P 暫停。 */
public class KeyMapperTest {

    @Test
    public void mapsLegendKeysToDoomDefaults() {
        assertArrayEquals(new int[] {KeyEvent.VK_UP}, KeyMapper.map(KeyEvent.VK_W));
        assertArrayEquals(new int[] {KeyEvent.VK_DOWN}, KeyMapper.map(KeyEvent.VK_S));
        assertArrayEquals(new int[] {KeyEvent.VK_COMMA}, KeyMapper.map(KeyEvent.VK_A));
        assertArrayEquals(new int[] {KeyEvent.VK_PERIOD}, KeyMapper.map(KeyEvent.VK_D));
        assertArrayEquals(new int[] {KeyEvent.VK_SPACE}, KeyMapper.map(KeyEvent.VK_E));
        assertArrayEquals(new int[] {KeyEvent.VK_CONTROL, KeyEvent.VK_SPACE}, KeyMapper.map(KeyEvent.VK_SPACE));
        assertArrayEquals(new int[] {KeyEvent.VK_PAUSE}, KeyMapper.map(KeyEvent.VK_P));
        assertArrayEquals(new int[] {KeyEvent.VK_ESCAPE}, KeyMapper.map(KeyEvent.VK_ESCAPE));
        assertArrayEquals(new int[] {KeyEvent.VK_CONTROL}, KeyMapper.map(KeyEvent.VK_CONTROL));
        assertArrayEquals(new int[] {KeyEvent.VK_LEFT}, KeyMapper.map(KeyEvent.VK_LEFT));
        assertEquals(0, KeyMapper.map(KeyEvent.VK_UNDEFINED).length);
    }

    @Test
    public void legendListsTheKeys() {
        for (String s : new String[] {"WASD", "Ctrl", "空白鍵", "E", "Esc", "P"}) {
            assertTrue(s, KeyMapper.LEGEND.contains(s));
        }
    }
}
