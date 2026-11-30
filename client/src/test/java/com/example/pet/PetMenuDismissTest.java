package com.example.pet;

import org.junit.Test;

import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.Rectangle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PetMenuDismissTest {

    @Test
    public void toggleClosesOnlyWhenAlreadyOpen() {
        assertFalse(PetMenuDismiss.shouldCloseOnToggle(false));
        assertTrue(PetMenuDismiss.shouldCloseOnToggle(true));
    }

    @Test
    public void escapeClosesOpenMenuAndIgnoresOtherKeys() {
        assertFalse(PetMenuDismiss.shouldCloseOnEscape(false, KeyEvent.VK_ESCAPE));
        assertTrue(PetMenuDismiss.shouldCloseOnEscape(true, KeyEvent.VK_ESCAPE));
        assertFalse(PetMenuDismiss.shouldCloseOnEscape(true, KeyEvent.VK_ENTER));
        assertFalse(PetMenuDismiss.shouldCloseOnEscape(true, KeyEvent.VK_SPACE));
    }

    @Test
    public void escapeCannotArriveUntilThePetWindowTakesFocus() {
        assertTrue(PetMenuDismiss.needsKeyboardFocus(false));
        assertFalse(PetMenuDismiss.needsKeyboardFocus(true));
    }

    @Test
    public void focusLostClosesUnlessFocusMovedToMenu() {
        assertFalse(PetMenuDismiss.shouldCloseOnFocusLost(false, false));
        assertTrue(PetMenuDismiss.shouldCloseOnFocusLost(true, false));
        assertFalse(PetMenuDismiss.shouldCloseOnFocusLost(true, true));
    }

    @Test
    public void outsideClickClosesAndInsideClickDoesNot() {
        assertFalse(PetMenuDismiss.shouldCloseOnOutsideClick(false, false));
        assertTrue(PetMenuDismiss.shouldCloseOnOutsideClick(true, false));
        assertFalse(PetMenuDismiss.shouldCloseOnOutsideClick(true, true));
    }

    @Test
    public void autoCloseAfterFourSecondsOutsideAndResetsWhenPointerReturns() {
        long t0 = 10_000L;
        assertEquals(-1L, PetMenuDismiss.updateLeftAt(true, 9_000L, t0));
        long left = PetMenuDismiss.updateLeftAt(false, -1L, t0);
        assertEquals(t0, left);
        assertFalse(PetMenuDismiss.shouldAutoClose(true, false, left, t0 + 3_999L));
        assertTrue(PetMenuDismiss.shouldAutoClose(true, false, left, t0 + PetMenuDismiss.AUTO_CLOSE_MS));
        long back = PetMenuDismiss.updateLeftAt(true, left, t0 + 1_000L);
        assertEquals(-1L, back);
        assertFalse(PetMenuDismiss.shouldAutoClose(true, true, back, t0 + 20_000L));
        assertFalse(PetMenuDismiss.shouldAutoClose(false, false, left, t0 + 20_000L));
        long leftAgain = PetMenuDismiss.updateLeftAt(false, -1L, t0 + 2_000L);
        assertEquals(t0 + 2_000L, leftAgain);
        assertFalse(PetMenuDismiss.shouldAutoClose(true, false, leftAgain, t0 + 2_000L + 3_999L));
        assertTrue(PetMenuDismiss.shouldAutoClose(true, false, leftAgain, t0 + 2_000L + 4_000L));
    }

    @Test
    public void clickOnPetDoesNotCountAsOutsideClick() {
        assertFalse(PetMenuDismiss.shouldCloseOnOutsideClick(true, false, false, true));
        assertTrue(PetMenuDismiss.shouldCloseOnOutsideClick(true, false, false, false));
        assertFalse(PetMenuDismiss.shouldCloseOnOutsideClick(true, true, false, true));
        assertFalse(PetMenuDismiss.shouldCloseOnOutsideClick(true, false, true, true));
        assertFalse(PetMenuDismiss.shouldCloseOnOutsideClick(false, false, false, false));
        assertTrue(PetMenuDismiss.shouldCloseOnToggle(true));
    }

    @Test
    public void openingEventDoesNotCloseButLaterOutsideClickDoes() {
        assertFalse(PetMenuDismiss.isOpeningEvent(10L, -1L));
        assertTrue(PetMenuDismiss.isOpeningEvent(10L, 10L));
        assertFalse(PetMenuDismiss.isOpeningEvent(11L, 10L));
        assertFalse(PetMenuDismiss.shouldCloseOnOutsideClick(true, false, true));
        assertTrue(PetMenuDismiss.shouldCloseOnOutsideClick(true, false, false));
        assertFalse(PetMenuDismiss.shouldCloseOnOutsideClick(true, true, false));
        assertFalse(PetMenuDismiss.shouldCloseOnOutsideClick(false, false, false));
    }

    @Test
    public void leftRightAndMiddleButtonsDismiss() {
        assertTrue(PetMenuDismiss.isDismissButton(MouseEvent.BUTTON1));
        assertTrue(PetMenuDismiss.isDismissButton(MouseEvent.BUTTON2));
        assertTrue(PetMenuDismiss.isDismissButton(MouseEvent.BUTTON3));
        assertFalse(PetMenuDismiss.isDismissButton(MouseEvent.NOBUTTON));
    }

    @Test
    public void focusLostIsIgnoredOnlyDuringArmingGrace() {
        long armed = 5_000L;
        assertTrue(PetMenuDismiss.shouldIgnoreFocusLostWhileArming(armed, armed));
        assertTrue(PetMenuDismiss.shouldIgnoreFocusLostWhileArming(
                armed + PetMenuDismiss.FOCUS_ARM_GRACE_MS - 1, armed));
        assertFalse(PetMenuDismiss.shouldIgnoreFocusLostWhileArming(
                armed + PetMenuDismiss.FOCUS_ARM_GRACE_MS, armed));
        assertFalse(PetMenuDismiss.shouldIgnoreFocusLostWhileArming(armed, -1L));
    }

    @Test
    public void catcherCoversUnionOfScreens() {
        Rectangle one = new Rectangle(0, 0, 1280, 800);
        Rectangle two = new Rectangle(1280, -200, 1920, 1080);
        assertEquals(new Rectangle(0, -200, 3200, 1080),
                PetMenuDismissCatcher.unionBounds(new Rectangle[] {one, two}));
        assertEquals(new Rectangle(), PetMenuDismissCatcher.unionBounds(new Rectangle[0]));
        assertEquals(new Rectangle(), PetMenuDismissCatcher.unionBounds(null));
        assertTrue(PetMenuDismissCatcher.containsPoint(one, 10, 10));
        assertFalse(PetMenuDismissCatcher.containsPoint(one, -1, 10));
        assertFalse(PetMenuDismissCatcher.containsPoint(null, 0, 0));
    }
}
