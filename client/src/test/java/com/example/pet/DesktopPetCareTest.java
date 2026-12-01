package com.example.pet;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DesktopPetCareTest {

    @Test
    public void defaultsAndClampFloor() {
        AtomicLong now = new AtomicLong(1_000_000L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        DesktopPetCare.Snapshot snap = care.snapshot();
        assertEquals(DesktopPetCare.DEFAULT, snap.hunger);
        assertEquals(DesktopPetCare.DEFAULT, snap.mood);
        assertEquals(DesktopPetCare.DEFAULT, snap.energy);
        assertEquals(DesktopPetCare.MIN, DesktopPetCare.clamp(0));
        assertEquals(DesktopPetCare.MAX, DesktopPetCare.clamp(200));
        assertEquals(42, DesktopPetCare.clamp(42));
    }

    @Test
    public void decaysByElapsedHoursIncludingOfflineGap() {
        AtomicLong now = new AtomicLong(0L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        now.set(3_600_000L);
        DesktopPetCare.Snapshot after = care.tick(now.get());
        assertEquals(DesktopPetCare.DEFAULT + DesktopPetCare.HUNGER_PER_HOUR, after.hunger);
        assertEquals(DesktopPetCare.DEFAULT + DesktopPetCare.MOOD_PER_HOUR, after.mood);
        assertEquals(DesktopPetCare.DEFAULT + DesktopPetCare.ENERGY_PER_HOUR, after.energy);

        now.set(0L);
        care.restore(new DesktopPetCare.Snapshot(
                DesktopPetCare.DEFAULT, DesktopPetCare.DEFAULT, DesktopPetCare.DEFAULT,
                0L, 0L, 0L, 0L, 0L, 0L, true, false));
        now.set(10L * 3_600_000L);
        after = care.tick(now.get());
        assertEquals(DesktopPetCare.DEFAULT + 10 * DesktopPetCare.HUNGER_PER_HOUR, after.hunger);
        assertTrue(after.hunger >= DesktopPetCare.MIN);
    }

    @Test
    public void manySmallTicksMatchOneHourTick() {
        AtomicLong now = new AtomicLong(0L);
        DesktopPetCare stepwise = new DesktopPetCare(now::get);
        long step = 50L;
        long hour = 3_600_000L;
        for (long t = step; t <= hour; t += step) {
            now.set(t);
            stepwise.tick(t);
        }
        assertEquals(65, stepwise.snapshot().hunger);
        assertEquals(67, stepwise.snapshot().mood);
        assertEquals(66, stepwise.snapshot().energy);

        now.set(0L);
        DesktopPetCare once = new DesktopPetCare(now::get);
        now.set(hour);
        once.tick(hour);
        assertEquals(stepwise.snapshot().hunger, once.snapshot().hunger);
        assertEquals(stepwise.snapshot().mood, once.snapshot().mood);
        assertEquals(stepwise.snapshot().energy, once.snapshot().energy);
    }

    @Test
    public void clockRollbackDoesNotChangeValuesOrSavedAt() {
        AtomicLong now = new AtomicLong(0L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        now.set(3_600_000L);
        DesktopPetCare.Snapshot after = care.tick(now.get());
        assertEquals(65, after.hunger);
        assertEquals(3_600_000L, after.savedAt);

        now.set(1_000_000L);
        DesktopPetCare.Snapshot rolled = care.tick(now.get());
        assertEquals(65, rolled.hunger);
        assertEquals(67, rolled.mood);
        assertEquals(66, rolled.energy);
        assertEquals(3_600_000L, rolled.savedAt);
    }

    @Test
    public void decayStopsAtFloor() {
        AtomicLong now = new AtomicLong(0L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        care.restore(new DesktopPetCare.Snapshot(
                DesktopPetCare.MIN + 1, DesktopPetCare.MIN + 1, DesktopPetCare.MIN + 1,
                0L, 0L, 0L, 0L, 0L, 0L, true, false));
        now.set(100L * 3_600_000L);
        DesktopPetCare.Snapshot after = care.tick(now.get());
        assertEquals(DesktopPetCare.MIN, after.hunger);
        assertEquals(DesktopPetCare.MIN, after.mood);
        assertEquals(DesktopPetCare.MIN, after.energy);
    }

    @Test
    public void feedPatPlayEffectsAndCooldowns() {
        assertEquals(0L, DesktopPetCare.FEED_COOLDOWN_MS);
        assertEquals(0L, DesktopPetCare.PAT_COOLDOWN_MS);
        assertEquals(0L, DesktopPetCare.PLAY_COOLDOWN_MS);

        AtomicLong now = new AtomicLong(1_000L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        DesktopPetCare.Result feed = care.perform(DesktopPetCare.Action.FEED, now.get());
        assertTrue(feed.ok);
        assertFalse(feed.alreadyFull);
        assertEquals(DesktopPetCare.FEED_BUBBLE, feed.bubble);
        assertEquals(DesktopPetCare.DEFAULT + 25, feed.state.hunger);
        assertEquals(DesktopPetCare.DEFAULT + 5, feed.state.mood);
        assertEquals(0L, feed.remainingCooldownMs);
        assertEquals(0L, care.cooldownRemaining(DesktopPetCare.Action.FEED, now.get()));

        // 同一時間戳與立刻再點都要成功，不能出現「還要等一下」。
        // 先把飽足拉回未滿，避免連餵到 100 後被已飽婉拒干擾冷卻測試。
        care.restore(new DesktopPetCare.Snapshot(
                40, feed.state.mood, feed.state.energy,
                now.get(), feed.state.lastFeedAt, feed.state.lastPatAt,
                feed.state.lastPlayAt, feed.state.lastTaskAt, feed.state.lastCursorAt,
                true, false));
        DesktopPetCare.Result sameInstant = care.perform(DesktopPetCare.Action.FEED, now.get());
        assertTrue(sameInstant.ok);
        assertFalse(sameInstant.alreadyFull);
        assertEquals(DesktopPetCare.FEED_BUBBLE, sameInstant.bubble);
        assertEquals(65, sameInstant.state.hunger);
        assertEquals(0L, sameInstant.remainingCooldownMs);
        DesktopPetCare.Result again = care.perform(DesktopPetCare.Action.FEED, now.get() + 1_000L);
        assertTrue(again.ok);
        assertFalse(again.alreadyFull);
        assertEquals(DesktopPetCare.FEED_BUBBLE, again.bubble);
        assertEquals(90, again.state.hunger);
        assertEquals(0L, again.remainingCooldownMs);
        assertEquals(0L, care.cooldownRemaining(DesktopPetCare.Action.FEED, now.get() + 1_000L));

        now.set(now.get() + 1_000L);
        DesktopPetCare.Result pat = care.perform(DesktopPetCare.Action.PAT, now.get());
        assertTrue(pat.ok);
        assertEquals("好舒服～", pat.bubble);
        assertTrue(care.perform(DesktopPetCare.Action.PAT, now.get()).ok);
        assertEquals(0L, care.cooldownRemaining(DesktopPetCare.Action.PAT, now.get()));

        now.set(now.get() + 1);
        int hungerBeforePlay = care.snapshot().hunger;
        int moodBeforePlay = care.snapshot().mood;
        int energyBeforePlay = care.snapshot().energy;
        DesktopPetCare.Result play = care.perform(DesktopPetCare.Action.PLAY, now.get());
        assertTrue(play.ok);
        assertEquals("玩一玩！", play.bubble);
        assertEquals(DesktopPetCare.clamp(hungerBeforePlay - 5), play.state.hunger);
        assertEquals(DesktopPetCare.clamp(moodBeforePlay + 15), play.state.mood);
        assertEquals(DesktopPetCare.clamp(energyBeforePlay + 20), play.state.energy);
        assertTrue(care.perform(DesktopPetCare.Action.PLAY, now.get()).ok);
        assertTrue(care.perform(DesktopPetCare.Action.PLAY, now.get() + 1_000L).ok);
        assertEquals(0L, care.cooldownRemaining(DesktopPetCare.Action.PLAY, now.get() + 1_000L));
    }

    @Test
    public void feedBelowMaxStillFeedsNormally() {
        AtomicLong now = new AtomicLong(2_000L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        care.restore(new DesktopPetCare.Snapshot(
                40, 60, 70, now.get(), 0L, 0L, 0L, 0L, 0L, true, false));
        DesktopPetCare.Result mid = care.perform(DesktopPetCare.Action.FEED, now.get());
        assertTrue(mid.ok);
        assertFalse(mid.alreadyFull);
        assertEquals(DesktopPetCare.FEED_BUBBLE, mid.bubble);
        assertEquals(65, mid.state.hunger);
        assertEquals(65, mid.state.mood);
        assertEquals(70, mid.state.energy);
        assertEquals(now.get(), mid.state.lastFeedAt);

        now.set(3_000L);
        care.restore(new DesktopPetCare.Snapshot(
                99, 70, 70, now.get(), 0L, 0L, 0L, 0L, 0L, true, false));
        DesktopPetCare.Result almost = care.perform(DesktopPetCare.Action.FEED, now.get());
        assertTrue(almost.ok);
        assertFalse(almost.alreadyFull);
        assertEquals(DesktopPetCare.FEED_BUBBLE, almost.bubble);
        assertEquals(DesktopPetCare.MAX, almost.state.hunger);
        assertEquals(75, almost.state.mood);
        assertEquals(now.get(), almost.state.lastFeedAt);
    }

    @Test
    public void feedAtMaxRefusesWithoutEating() {
        AtomicLong now = new AtomicLong(5_000L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        care.restore(new DesktopPetCare.Snapshot(
                DesktopPetCare.MAX, 80, 70, now.get(), 1_000L, 0L, 0L, 0L, 0L, true, false));
        int mood = care.snapshot().mood;
        int energy = care.snapshot().energy;
        long lastFeedAt = care.snapshot().lastFeedAt;

        DesktopPetCare.Result refused = care.perform(DesktopPetCare.Action.FEED, now.get());
        assertFalse(refused.ok);
        assertTrue(refused.alreadyFull);
        assertTrue(DesktopPetCare.isFeedFullBubble(refused.bubble));
        assertEquals(DesktopPetCare.FEED_FULL_BUBBLES[0], refused.bubble);
        assertEquals(DesktopPetCare.MAX, refused.state.hunger);
        assertEquals(mood, refused.state.mood);
        assertEquals(energy, refused.state.energy);
        assertEquals(lastFeedAt, refused.state.lastFeedAt);
        assertEquals(0L, refused.remainingCooldownMs);

        // 選單仍可再點：第二次同樣婉拒、輪換下一句，仍不改數值。
        DesktopPetCare.Result again = care.perform(DesktopPetCare.Action.FEED, now.get() + 1L);
        assertFalse(again.ok);
        assertTrue(again.alreadyFull);
        assertEquals(DesktopPetCare.FEED_FULL_BUBBLES[1], again.bubble);
        assertEquals(DesktopPetCare.MAX, again.state.hunger);
        assertEquals(mood, again.state.mood);
        assertEquals(lastFeedAt, again.state.lastFeedAt);

        DesktopPetCare.Result third = care.perform(DesktopPetCare.Action.FEED, now.get() + 2L);
        assertFalse(third.ok);
        assertTrue(third.alreadyFull);
        assertEquals(DesktopPetCare.FEED_FULL_BUBBLES[0], third.bubble);
        assertEquals(lastFeedAt, third.state.lastFeedAt);
    }

    @Test
    public void taskAndCursorMoodHaveCooldowns() {
        AtomicLong now = new AtomicLong(5_000L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        DesktopPetCare.Result task = care.onTaskCompleted(now.get());
        assertTrue(task.ok);
        assertEquals(DesktopPetCare.DEFAULT + 10, task.state.mood);
        assertFalse(care.onTaskCompleted(now.get() + 1_000L).ok);
        now.set(5_000L + DesktopPetCare.TASK_COOLDOWN_MS);
        int moodBeforeSecond = care.tick(now.get()).mood;
        assertTrue(care.onTaskCompleted(now.get()).ok);
        assertEquals(DesktopPetCare.clamp(moodBeforeSecond + 10), care.snapshot().mood);

        int moodBeforeCursor = care.snapshot().mood;
        DesktopPetCare.Result cursor = care.onCursorCelebrate(now.get());
        assertTrue(cursor.ok);
        assertEquals(DesktopPetCare.clamp(moodBeforeCursor + 8), cursor.state.mood);
        assertFalse(care.onCursorCelebrate(now.get() + 1_000L).ok);
        now.set(now.get() + DesktopPetCare.CURSOR_COOLDOWN_MS);
        assertTrue(care.onCursorCelebrate(now.get()).ok);
    }

    @Test
    public void disableFreezesWithoutDecayingGap() {
        AtomicLong now = new AtomicLong(0L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        now.set(3_600_000L);
        care.tick(now.get());
        int hunger = care.snapshot().hunger;
        care.setEnabled(false, now.get());
        assertFalse(care.isEnabled());
        now.set(now.get() + 20L * 3_600_000L);
        DesktopPetCare.Snapshot frozen = care.tick(now.get());
        assertEquals(hunger, frozen.hunger);
        care.setEnabled(true, now.get());
        assertTrue(care.isEnabled());
        assertEquals(hunger, care.snapshot().hunger);
        now.set(now.get() + 3_600_000L);
        assertEquals(hunger + DesktopPetCare.HUNGER_PER_HOUR, care.tick(now.get()).hunger);
    }

    @Test
    public void preferencesRoundTripAndBadSchemaResets() {
        DesktopPetTest.MemoryPreferences prefs = new DesktopPetTest.MemoryPreferences();
        DesktopPetSettings settings = new DesktopPetSettings(prefs);
        assertTrue(settings.careEnabled());

        AtomicLong now = new AtomicLong(9_000L);
        DesktopPetCare care = new DesktopPetCare(now::get);
        care.perform(DesktopPetCare.Action.FEED, now.get());
        care.onTaskCompleted(now.get());
        settings.saveCare(care.snapshot());

        DesktopPetCare again = new DesktopPetCare(now::get);
        again.restore(settings.loadCare());
        assertEquals(care.snapshot().hunger, again.snapshot().hunger);
        assertEquals(care.snapshot().mood, again.snapshot().mood);
        assertEquals(care.snapshot().lastFeedAt, again.snapshot().lastFeedAt);
        assertEquals(care.snapshot().lastTaskAt, again.snapshot().lastTaskAt);

        prefs.putInt(DesktopPetSettings.KEY_CARE_SCHEMA, 99);
        DesktopPetCare.Snapshot reset = settings.loadCare();
        assertEquals(DesktopPetCare.DEFAULT, reset.hunger);
        assertEquals(DesktopPetCare.DEFAULT, reset.mood);
        assertEquals(DesktopPetCare.DEFAULT, reset.energy);
        assertTrue(reset.enabled);
    }

    @Test
    public void statusLineIsTraditionalChinese() {
        DesktopPetCare care = new DesktopPetCare(() -> 0L);
        assertEquals("飽足 70／心情 70／精神 70", care.statusLine());
    }
}
