package com.example.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

/**
 * #1166：飽足 100 時餵食改播「吃太飽拒吃」專屬動畫，不進食。
 */
public class Issue1166DesktopPetFullRefuseTest {

    @Test
    public void fullSpritesLoadWithExpectedDimensions() {
        DesktopPetSpriteLoader.Frames frames = DesktopPetSpriteLoader.load();
        assertNotNull(frames);
        assertEquals(4, frames.fullCount());
        for (int i = 0; i < frames.fullCount(); i++) {
            BufferedImage image = frames.full(i);
            assertNotNull("full/" + (i + 1), image);
            assertEquals(DesktopPetSpriteLoader.SOURCE, image.getWidth());
            assertEquals(DesktopPetSpriteLoader.SOURCE, image.getHeight());
            assertTrue(image.getColorModel().hasAlpha());
            assertEquals(0, (image.getRGB(0, 0) >>> 24) & 0xff);
            assertTrue(DesktopPetSpriteLoader.usable(image, true));
        }
    }

    @Test
    public void playFullCyclesFullSpritesNotFeed() {
        DesktopPetSpriteLoader.Frames frames = DesktopPetSpriteLoader.load();
        assertNotNull(frames);
        DesktopPetAnimation animation = new DesktopPetAnimation();
        assertTrue(animation.playFull(DesktopPetCare.FEED_FULL_BUBBLES[0]));
        assertEquals(DesktopPetAnimation.Mode.FULL, animation.mode());
        assertEquals(DesktopPetCare.FEED_FULL_BUBBLES[0], animation.bubble());
        assertEquals(frames.full(0), frames.imageFor(animation));
        assertTrue(frames.imageFor(animation) != frames.feed(0));
        for (int i = 0; i < DesktopPetAnimation.ACTION_HOLD_TICKS; i++) {
            animation.tick();
        }
        assertEquals(DesktopPetAnimation.Mode.FULL, animation.mode());
        assertEquals(frames.full(1), frames.imageFor(animation));
    }

    @Test
    public void feedBelowMaxStillUsesFeedAnimation() {
        AtomicLong now = new AtomicLong(2_000L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        care.restore(new DesktopPetCare.Snapshot(
                40, 60, 70, now.get(), 0L, 0L, 0L, 0L, 0L, true, false));
        DesktopPetCare.Result result = care.perform(DesktopPetCare.Action.FEED, now.get());
        assertTrue(result.ok);
        assertFalse(result.alreadyFull);
        assertEquals(DesktopPetCare.FEED_BUBBLE, result.bubble);
        assertEquals(65, result.state.hunger);

        DesktopPetAnimation animation = new DesktopPetAnimation();
        assertTrue(animation.playCare(DesktopPetAnimation.Mode.FEED, result.bubble));
        assertEquals(DesktopPetAnimation.Mode.FEED, animation.mode());
        assertFalse(animation.mode() == DesktopPetAnimation.Mode.FULL);
        assertEquals(DesktopPetCare.FEED_BUBBLE, animation.bubble());
    }

    @Test
    public void feedAtMaxPlaysFullRefuseWithoutEating() {
        AtomicLong now = new AtomicLong(5_000L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        care.restore(new DesktopPetCare.Snapshot(
                DesktopPetCare.MAX, 80, 70, now.get(), 1_000L, 0L, 0L, 0L, 0L, true, false));
        DesktopPetCare.Result refused = care.perform(DesktopPetCare.Action.FEED, now.get());
        assertFalse(refused.ok);
        assertTrue(refused.alreadyFull);
        assertTrue(DesktopPetCare.isFeedFullBubble(refused.bubble));
        assertEquals(DesktopPetCare.MAX, refused.state.hunger);
        assertEquals(80, refused.state.mood);
        assertEquals(1_000L, refused.state.lastFeedAt);

        DesktopPetSpriteLoader.Frames frames = DesktopPetSpriteLoader.load();
        assertNotNull(frames);
        DesktopPetAnimation animation = new DesktopPetAnimation();
        assertTrue(animation.playFull(refused.bubble));
        assertEquals(DesktopPetAnimation.Mode.FULL, animation.mode());
        assertEquals(refused.bubble, animation.bubble());
        assertEquals(frames.full(0), frames.imageFor(animation));
        assertTrue(frames.imageFor(animation) != frames.feed(0));
    }
}
