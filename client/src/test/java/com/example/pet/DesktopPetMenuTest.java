package com.example.pet;

import org.junit.Assume;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import javax.swing.JPanel;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DesktopPetMenuTest {

    static {
        // 測試不要鋪滿螢幕的 always-on-top 捕捉層，避免擋住並發的畫面工作。
        System.setProperty("punchclock.pet.test.skipMenuCatcher", "true");
    }


    @Test
    public void toggleAndEscapeDismissMenuAndIdleWindowStaysUnfocusable() throws Exception {
        Assume.assumeFalse("headless JVM cannot show a pet", GraphicsEnvironment.isHeadless());
        DesktopPetTest.MemoryPreferences prefs = new DesktopPetTest.MemoryPreferences();
        DesktopPetManager manager = new DesktopPetManager(new DesktopPetSettings(prefs));
        DesktopPetWindow[] holder = new DesktopPetWindow[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(manager.setEnabled(true));
                holder[0] = manager.window();
                assertFalse(holder[0].getFocusableWindowState());
                holder[0].showPetMenuAt(16, 16);
            });
            SwingUtilities.invokeAndWait(() -> assertTrue("選單應打開", holder[0].petMenuVisible()));
            SwingUtilities.invokeAndWait(() -> holder[0].showPetMenuAt(16, 16));
            SwingUtilities.invokeAndWait(() -> {
                assertFalse("再開一次應收起，不要疊新選單", holder[0].petMenuVisible());
                assertFalse(holder[0].getFocusableWindowState());
                holder[0].showPetMenuAt(16, 16);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(holder[0].petMenuVisible());
                holder[0].dispatchEvent(new KeyEvent(
                        holder[0], KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
                        KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED));
            });
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(holder[0].petMenuVisible());
                assertFalse(holder[0].getFocusableWindowState());
            });
        } finally {
            SwingUtilities.invokeAndWait(manager::shutdown);
        }
    }

    @Test
    public void dismissingMenuDoesNotExitControlMode() throws Exception {
        Assume.assumeFalse("headless JVM cannot show a pet", GraphicsEnvironment.isHeadless());
        DesktopPetTest.MemoryPreferences prefs = new DesktopPetTest.MemoryPreferences();
        DesktopPetManager manager = new DesktopPetManager(new DesktopPetSettings(prefs));
        DesktopPetWindow[] holder = new DesktopPetWindow[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(manager.setEnabled(true));
                holder[0] = manager.window();
                holder[0].enterControlMode();
                assertTrue(holder[0].controlModeActive());
                assertTrue(holder[0].getFocusableWindowState());
                holder[0].showPetMenuAt(16, 16);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(holder[0].petMenuVisible());
                holder[0].dispatchEvent(new KeyEvent(
                        holder[0], KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
                        KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED));
            });
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(holder[0].petMenuVisible());
                assertTrue(holder[0].controlModeActive());
                assertTrue(holder[0].getFocusableWindowState());
                holder[0].exitControlMode();
            });
        } finally {
            SwingUtilities.invokeAndWait(manager::shutdown);
        }
    }

    @Test
    public void leftOrRightClickOutsideOrOnPetClosesTheMenu() throws Exception {
        Assume.assumeFalse("headless JVM cannot show a pet", GraphicsEnvironment.isHeadless());
        DesktopPetTest.MemoryPreferences prefs = new DesktopPetTest.MemoryPreferences();
        DesktopPetManager manager = new DesktopPetManager(new DesktopPetSettings(prefs));
        DesktopPetWindow[] holder = new DesktopPetWindow[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(manager.setEnabled(true));
                holder[0] = manager.window();
                holder[0].showPetMenuAt(16, 16);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertTrue("選單應打開", holder[0].petMenuVisible());
                assertFalse("測試略過捕捉層", holder[0].menuCatcherVisible());
            });
            SwingUtilities.invokeAndWait(() -> {
                JPanel outside = new JPanel();
                outside.setSize(20, 20);
                MouseEvent left = new MouseEvent(
                        outside, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis() + 1_000L,
                        0, 2, 2, 1, false, MouseEvent.BUTTON1);
                holder[0].processMenuDismissEvent(left);
                assertFalse("左鍵點外面應關閉", holder[0].petMenuVisible());
                assertFalse(holder[0].menuCatcherVisible());
            });
            SwingUtilities.invokeAndWait(() -> {
                holder[0].showPetMenuAt(16, 16);
                assertTrue(holder[0].petMenuVisible());
                MouseEvent rightOutside = new MouseEvent(
                        new JPanel(), MouseEvent.MOUSE_PRESSED, System.currentTimeMillis() + 2_000L,
                        0, 2, 2, 1, false, MouseEvent.BUTTON3);
                holder[0].processMenuDismissEvent(rightOutside);
                assertFalse("右鍵點外面應關閉", holder[0].petMenuVisible());
            });
            SwingUtilities.invokeAndWait(() -> {
                holder[0].showPetMenuAt(16, 16);
                assertTrue(holder[0].petMenuVisible());
                // 同一時間戳＝打開當下那次事件，不可把自己關掉
                long openedWhen = System.currentTimeMillis();
                MouseEvent opening = new MouseEvent(
                        holder[0], MouseEvent.MOUSE_PRESSED, openedWhen,
                        0, 8, 8, 1, false, MouseEvent.BUTTON3);
                // 先用相同 when 假裝是開啟事件：直接測 process 時 menuArmedEventWhen 已是 showPetMenuAt 的 when，
                // 這裡改測點在選單面板上不會關。
                PetContextMenu panel = holder[0].openPetMenuPanel();
                MouseEvent inside = new MouseEvent(
                        panel, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis() + 3_000L,
                        0, 20, 20, 1, false, MouseEvent.BUTTON1);
                holder[0].processMenuDismissEvent(inside);
                assertTrue("點選單內不應關閉", holder[0].petMenuVisible());
                MouseEvent onPet = new MouseEvent(
                        holder[0], MouseEvent.MOUSE_PRESSED, System.currentTimeMillis() + 4_000L,
                        0, 8, 8, 1, false, MouseEvent.BUTTON1);
                holder[0].processMenuDismissEvent(onPet);
                assertFalse("左鍵點角色應關閉", holder[0].petMenuVisible());
            });
        } finally {
            SwingUtilities.invokeAndWait(manager::shutdown);
        }
    }

}
