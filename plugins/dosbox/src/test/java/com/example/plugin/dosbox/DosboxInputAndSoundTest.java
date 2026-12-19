package com.example.plugin.dosbox;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DosboxInputAndSoundTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static KeyEvent key(int id, int code, int location) {
        return new KeyEvent(new java.awt.Panel(), id, 0L, 0, code, KeyEvent.CHAR_UNDEFINED, location);
    }

    @Test
    public void modifierKeysWithoutLeftRightLocationBecomeLeft() {
        for (int code : new int[] {KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_ALT}) {
            for (int loc : new int[] {KeyEvent.KEY_LOCATION_STANDARD, KeyEvent.KEY_LOCATION_UNKNOWN}) {
                for (int id : new int[] {KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED}) {
                    KeyEvent n = DosboxCanvasPanel.normalizeModifierLocation(key(id, code, loc));
                    assertEquals(KeyEvent.KEY_LOCATION_LEFT, n.getKeyLocation());
                    assertEquals(code, n.getKeyCode());
                    assertEquals(id, n.getID());
                }
            }
            KeyEvent left = key(KeyEvent.KEY_PRESSED, code, KeyEvent.KEY_LOCATION_LEFT);
            assertEquals(KeyEvent.KEY_LOCATION_LEFT, DosboxCanvasPanel.normalizeModifierLocation(left).getKeyLocation());
            KeyEvent right = key(KeyEvent.KEY_PRESSED, code, KeyEvent.KEY_LOCATION_RIGHT);
            assertEquals(KeyEvent.KEY_LOCATION_RIGHT, DosboxCanvasPanel.normalizeModifierLocation(right).getKeyLocation());
        }
    }

    @Test
    public void arrowKeysAreNotChanged() {
        for (int code : new int[] {KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT,
                KeyEvent.VK_SPACE, KeyEvent.VK_ENTER}) {
            KeyEvent e = key(KeyEvent.KEY_PRESSED, code, KeyEvent.KEY_LOCATION_STANDARD);
            assertTrue(e == DosboxCanvasPanel.normalizeModifierLocation(e));
        }
    }

    @Test
    public void mouseMappingAccountsForPillarboxAndLetterbox() {
        // 左右黑邊：畫布 1390x602，4:3 畫面寬 802，左邊偏移 294
        Rectangle wide = DosboxCanvasPanel.compute4x3Rect(1390, 602);
        assertTrue(wide.x > 250);
        Point center = DosboxCanvasPanel.mapToScreen(wide.x + wide.width / 2, wide.y + wide.height / 2, wide, 640, 200);
        assertEquals(320, center.x);
        assertEquals(100, center.y);
        Point left = DosboxCanvasPanel.mapToScreen(wide.x, wide.y, wide, 640, 200);
        assertEquals(0, left.x);
        assertEquals(0, left.y);
        Point right = DosboxCanvasPanel.mapToScreen(wide.x + wide.width, wide.y + wide.height, wide, 640, 200);
        assertEquals(639, right.x);
        assertEquals(199, right.y);
        // 黑邊內的點夾到邊緣
        Point outside = DosboxCanvasPanel.mapToScreen(0, 10, wide, 640, 200);
        assertEquals(0, outside.x);

        // 上下黑邊
        Rectangle tall = DosboxCanvasPanel.compute4x3Rect(790, 902);
        assertTrue(tall.y > 100);
        Point quarter = DosboxCanvasPanel.mapToScreen(tall.x + tall.width / 4, tall.y + tall.height / 4, tall, 640, 200);
        assertEquals(160, quarter.x);
        assertEquals(50, quarter.y);
        Point above = DosboxCanvasPanel.mapToScreen(10, 0, tall, 640, 200);
        assertEquals(0, above.y);
    }

    @Test
    public void macControlClickBecomesRightButton() {
        assertEquals(MouseEvent.BUTTON3, DosboxCanvasPanel.effectiveButton(MouseEvent.BUTTON1, true, true));
        assertEquals(MouseEvent.BUTTON1, DosboxCanvasPanel.effectiveButton(MouseEvent.BUTTON1, false, true));
        assertEquals(MouseEvent.BUTTON1, DosboxCanvasPanel.effectiveButton(MouseEvent.BUTTON1, true, false));
        assertEquals(MouseEvent.BUTTON3, DosboxCanvasPanel.effectiveButton(MouseEvent.BUTTON3, false, true));
        assertEquals(MouseEvent.BUTTON2, DosboxCanvasPanel.effectiveButton(MouseEvent.BUTTON2, true, true));
    }

    @Test
    public void warcraftConfigWithDisabledSoundIsEnabled() throws Exception {
        Path dir = tmp.newFolder("war2").toPath();
        Files.write(dir.resolve("war2.ini"), "cdpath=\r\nspeed=4\r\nmusic=-1\r\nsfx=-1\r\nname=\r\n".getBytes(StandardCharsets.ISO_8859_1));
        assertTrue(DosGameSoundSetup.enableSoundIfDisabled(dir, DosGamePreset.WARCRAFT2));
        String text = new String(Files.readAllBytes(dir.resolve("war2.ini")), StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("music=100"));
        assertTrue(text.contains("sfx=100"));
        assertTrue(text.contains("speed=4"));
        assertFalse(DosGameSoundSetup.enableSoundIfDisabled(dir, DosGamePreset.WARCRAFT2));
    }

    @Test
    public void warcraftConfigWithUserVolumeIsKept() throws Exception {
        Path dir = tmp.newFolder("war2b").toPath();
        Files.write(dir.resolve("war2.ini"), "music=50\nsfx=70\n".getBytes(StandardCharsets.ISO_8859_1));
        assertFalse(DosGameSoundSetup.enableSoundIfDisabled(dir, DosGamePreset.WARCRAFT2));
        String text = new String(Files.readAllBytes(dir.resolve("war2.ini")), StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("music=50"));
        assertTrue(text.contains("sfx=70"));
    }

    @Test
    public void dukeConfigWithNoSoundDeviceIsEnabled() throws Exception {
        // Duke3D：0 = Sound Blaster，13 = 無。1.1.3 誤把 0 改成 13，這裡確認會改回 0。
        Path dir = tmp.newFolder("duke").toPath();
        Files.write(dir.resolve("DUKE3D.CFG"), "[Sound Setup]\r\nFXDevice = 13\r\nMusicDevice = 13\r\nMusicToggle = 0\r\n".getBytes(StandardCharsets.ISO_8859_1));
        assertTrue(DosGameSoundSetup.enableSoundIfDisabled(dir, DosGamePreset.DUKE3D));
        String text = new String(Files.readAllBytes(dir.resolve("DUKE3D.CFG")), StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("FXDevice = 0"));
        assertTrue(text.contains("MusicDevice = 0"));
        assertTrue(text.contains("MusicToggle = 1"));
        assertFalse(DosGameSoundSetup.enableSoundIfDisabled(dir, DosGamePreset.DUKE3D));
    }

    @Test
    public void dukeConfigWithSoundBlasterIsKept() throws Exception {
        Path dir = tmp.newFolder("duke-sb").toPath();
        Files.write(dir.resolve("DUKE3D.CFG"), "[Sound Setup]\r\nFXDevice = 0\r\nMusicDevice = 0\r\n".getBytes(StandardCharsets.ISO_8859_1));
        assertFalse(DosGameSoundSetup.enableSoundIfDisabled(dir, DosGamePreset.DUKE3D));
        String text = new String(Files.readAllBytes(dir.resolve("DUKE3D.CFG")), StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("FXDevice = 0"));
        assertTrue(text.contains("MusicDevice = 0"));
    }

}
