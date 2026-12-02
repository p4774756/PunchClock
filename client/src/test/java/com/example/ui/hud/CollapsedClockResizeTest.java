package com.example.ui.hud;

import org.junit.Test;

import java.awt.Dimension;
import java.awt.Rectangle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 收合指針桌鐘等比例縮放的純幾何測試：八向錨定、比例鎖定、最小／最大夾緊。
 */
public class CollapsedClockResizeTest {

    private static final Rectangle START = new Rectangle(100, 200, 268, 300);

    @Test
    public void defaultMiniSizeIsTheCanonicalAspect() {
        assertAspect(ShellDimensions.MINI_WIDTH, ShellDimensions.MINI_HEIGHT);
        assertEquals(179, ShellDimensions.MINI_MIN_HEIGHT);
        assertEquals(600, ShellDimensions.MINI_MAX_HEIGHT);
        Dimension fromDefault = ShellDimensions.miniSizeFromWidth(268);
        assertEquals(268, fromDefault.width);
        assertEquals(300, fromDefault.height);
    }

    @Test
    public void eastDragGrowsProportionallyAndKeepsTopLeft() {
        Rectangle next = CollapsedClockResize.apply(START, 134, 0, CollapsedClockResize.E);
        assertEquals(402, next.width);
        assertEquals(450, next.height);
        assertEquals(START.x, next.x);
        assertEquals(START.y, next.y);
        assertAspect(next);
    }

    @Test
    public void westDragAnchorsTheRightEdge() {
        Rectangle next = CollapsedClockResize.apply(START, -134, 12, CollapsedClockResize.W);
        assertEquals(402, next.width);
        assertEquals(450, next.height);
        assertEquals(START.x + START.width, next.x + next.width);
        assertEquals(START.y, next.y);
        assertAspect(next);
    }

    @Test
    public void northDragAnchorsTheBottomEdge() {
        // 往下拉上緣（dy>0）會變矮，底邊保持不動。
        Rectangle next = CollapsedClockResize.apply(START, 9, 75, CollapsedClockResize.N);
        assertEquals(START.y + START.height, next.y + next.height);
        assertEquals(START.x, next.x);
        assertAspect(next);
        assertEquals(225, next.height);
        assertEquals(201, next.width);
    }

    @Test
    public void southDragKeepsTopLeft() {
        Rectangle next = CollapsedClockResize.apply(START, 0, 75, CollapsedClockResize.S);
        assertEquals(START.x, next.x);
        assertEquals(START.y, next.y);
        assertAspect(next);
        assertEquals(375, next.height);
        assertEquals(335, next.width);
    }

    @Test
    public void cornersAnchorTheOppositeCorner() {
        Rectangle se = CollapsedClockResize.apply(START, 134, 150, CollapsedClockResize.S | CollapsedClockResize.E);
        assertEquals(START.x, se.x);
        assertEquals(START.y, se.y);
        assertAspect(se);
        assertTrue(se.width >= 402 && se.height >= 450);

        Rectangle nw = CollapsedClockResize.apply(START, -134, -150, CollapsedClockResize.N | CollapsedClockResize.W);
        assertEquals(START.x + START.width, nw.x + nw.width);
        assertEquals(START.y + START.height, nw.y + nw.height);
        assertAspect(nw);
        assertTrue(nw.width >= 402 && nw.height >= 450);

        Rectangle ne = CollapsedClockResize.apply(START, 67, -80, CollapsedClockResize.N | CollapsedClockResize.E);
        assertEquals(START.x, ne.x);
        assertEquals(START.y + START.height, ne.y + ne.height);
        assertAspect(ne);

        Rectangle sw = CollapsedClockResize.apply(START, -67, 80, CollapsedClockResize.S | CollapsedClockResize.W);
        assertEquals(START.x + START.width, sw.x + sw.width);
        assertEquals(START.y, sw.y);
        assertAspect(sw);
    }

    @Test
    public void clampsToMinAndMaxWithoutJumpingTheAnchor() {
        Rectangle shrinkE = CollapsedClockResize.apply(START, -400, 0, CollapsedClockResize.E);
        assertEquals(ShellDimensions.MINI_MIN_WIDTH, shrinkE.width);
        assertEquals(ShellDimensions.MINI_MIN_HEIGHT, shrinkE.height);
        assertEquals(START.x, shrinkE.x);
        assertEquals(START.y, shrinkE.y);

        Rectangle shrinkW = CollapsedClockResize.apply(START, 400, 0, CollapsedClockResize.W);
        assertEquals(ShellDimensions.MINI_MIN_WIDTH, shrinkW.width);
        assertEquals(START.x + START.width, shrinkW.x + shrinkW.width);
        assertEquals(START.y, shrinkW.y);

        Rectangle growSE = CollapsedClockResize.apply(START, 800, 800, CollapsedClockResize.S | CollapsedClockResize.E);
        assertEquals(ShellDimensions.MINI_MAX_WIDTH, growSE.width);
        assertEquals(ShellDimensions.MINI_MAX_HEIGHT, growSE.height);
        assertEquals(START.x, growSE.x);
        assertEquals(START.y, growSE.y);

        Rectangle growNW = CollapsedClockResize.apply(START, -800, -800, CollapsedClockResize.N | CollapsedClockResize.W);
        assertEquals(ShellDimensions.MINI_MAX_WIDTH, growNW.width);
        assertEquals(ShellDimensions.MINI_MAX_HEIGHT, growNW.height);
        assertEquals(START.x + START.width, growNW.x + growNW.width);
        assertEquals(START.y + START.height, growNW.y + growNW.height);
    }

    @Test
    public void directionAtCoversAllEightEdgesAndIgnoresTheCenter() {
        int w = 268;
        int h = 300;
        assertEquals(CollapsedClockResize.N, CollapsedClockResize.directionAt(w / 2, 1, w, h));
        assertEquals(CollapsedClockResize.S, CollapsedClockResize.directionAt(w / 2, h - 1, w, h));
        assertEquals(CollapsedClockResize.W, CollapsedClockResize.directionAt(1, h / 2, w, h));
        assertEquals(CollapsedClockResize.E, CollapsedClockResize.directionAt(w - 1, h / 2, w, h));
        assertEquals(CollapsedClockResize.N | CollapsedClockResize.W, CollapsedClockResize.directionAt(1, 1, w, h));
        assertEquals(CollapsedClockResize.N | CollapsedClockResize.E, CollapsedClockResize.directionAt(w - 1, 1, w, h));
        assertEquals(CollapsedClockResize.S | CollapsedClockResize.W, CollapsedClockResize.directionAt(1, h - 1, w, h));
        assertEquals(CollapsedClockResize.S | CollapsedClockResize.E, CollapsedClockResize.directionAt(w - 1, h - 1, w, h));
        assertEquals(0, CollapsedClockResize.directionAt(w / 2, h / 2, w, h));
        assertEquals(0, CollapsedClockResize.directionAt(40, 40, w, h));
    }

    @Test
    public void persistedSizeClampsAndLocksAspect() {
        Dimension unset = ShellDimensions.persistedMiniSize(0, 0);
        assertEquals(ShellDimensions.MINI_WIDTH, unset.width);
        assertEquals(ShellDimensions.MINI_HEIGHT, unset.height);

        Dimension huge = ShellDimensions.persistedMiniSize(2000, 1800);
        assertEquals(ShellDimensions.MINI_MAX_WIDTH, huge.width);
        assertEquals(ShellDimensions.MINI_MAX_HEIGHT, huge.height);

        Dimension tiny = ShellDimensions.persistedMiniSize(40, 40);
        assertEquals(ShellDimensions.MINI_MIN_WIDTH, tiny.width);
        assertEquals(ShellDimensions.MINI_MIN_HEIGHT, tiny.height);

        Dimension odd = ShellDimensions.clampMiniSize(400, 300);
        assertAspect(odd.width, odd.height);
        assertTrue(odd.width >= ShellDimensions.MINI_MIN_WIDTH);
        assertTrue(odd.width <= ShellDimensions.MINI_MAX_WIDTH);
    }

    @Test
    public void defaultMetricsMatchHistoricalConstants() {
        CollapsedDesktopClock.Metrics m = CollapsedDesktopClock.Metrics.of(
                ShellDimensions.MINI_WIDTH, ShellDimensions.MINI_HEIGHT);
        assertEquals(1.0f, m.scale, 0.0001f);
        assertEquals(CollapsedDesktopClock.FRAME, m.frame);
        assertEquals(CollapsedDesktopClock.TITLE_HEIGHT, m.titleHeight);
        assertEquals(CollapsedDesktopClock.PIN_SIZE, m.pinSize);
        assertEquals(CollapsedDesktopClock.PIN_MARGIN, m.pinMargin);
        Rectangle clock = CollapsedDesktopClock.clockBounds(
                ShellDimensions.MINI_WIDTH, ShellDimensions.MINI_HEIGHT);
        assertEquals(clock.width, clock.height);
        assertEquals(238, clock.width);
        assertEquals(15, clock.x);
        assertEquals(51, clock.y);
    }

    private static void assertAspect(Rectangle box) {
        assertAspect(box.width, box.height);
    }

    private static void assertAspect(int width, int height) {
        Dimension expected = ShellDimensions.miniSizeFromWidth(width);
        assertEquals("width should already be a canonical mini width", expected.width, width);
        assertEquals("height must follow 268:300", expected.height, height);
    }
}
