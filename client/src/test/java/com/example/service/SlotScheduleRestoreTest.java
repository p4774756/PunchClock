package com.example.service;

import com.example.model.CheckInTask;
import com.example.model.TaskStatus;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class SlotScheduleRestoreTest {

    private SchedulerService schedulerService;

    @Before
    public void setUp() {
        schedulerService = new SchedulerService();
    }

    @After
    public void tearDown() {
        schedulerService.shutdown();
    }

    @Test
    public void restore_validPersistedTrigger_survivesMultipleRestartsWithoutDrift() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime natural = futureWeekdaySlot(now.plusHours(3).withMinute(0).withSecond(0).withNano(0));
        LocalDateTime trigger = natural.minusSeconds(168);
        CheckInTask task = scheduledTask(natural, trigger, true);

        for (int i = 0; i < 5; i++) {
            applyRestore(task, natural.getHour(), natural.getMinute(), true, true, null, now, false, false);
            assertEquals("restart " + i + " replaced targetTime", natural, task.getTargetTime());
            assertEquals("restart " + i + " drifted trigger", trigger, task.getActualTriggerTime());
            assertEquals("restart " + i + " offset changed", -168, task.getRandomOffsetSeconds());
            assertEquals(TaskStatus.SCHEDULED, task.getStatus());
        }
    }

    @Test
    public void restore_alreadyDriftedTrigger_selfHealsIntoCurrentWindow() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime natural = futureWeekdaySlot(now.plusHours(3).withMinute(0).withSecond(0).withNano(0));
        // 對應「09:00 ±5 分」卻飄到 08:40:53（-1147 秒）的情況
        LocalDateTime drifted = natural.minusMinutes(19).minusSeconds(7);
        CheckInTask task = scheduledTask(natural, drifted, true);
        // 舊 bug 會把 targetTime 改成觸發時間無條件捨去秒數
        task.setTargetTime(drifted.withSecond(0).withNano(0));

        applyRestore(task, natural.getHour(), natural.getMinute(), true, true, null, now, false, false);

        assertEquals(natural, task.getTargetTime());
        assertNotEquals(drifted, task.getActualTriggerTime());
        int max = SlotScheduleHelper.RANDOM_OFFSET_MAX_SECONDS;
        assertTrue(task.getRandomOffsetSeconds() >= -max);
        assertTrue(task.getRandomOffsetSeconds() <= max);
        LocalDateTime healed = task.getActualTriggerTime();
        assertFalse(healed.isBefore(natural.minusSeconds(max)));
        assertFalse(healed.isAfter(natural.plusSeconds(max)));
        assertEquals(TaskStatus.SCHEDULED, task.getStatus());
    }

    @Test
    public void restore_toggleRandomOffsetOff_recomputesToExactNaturalTime() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime natural = futureWeekdaySlot(now.plusHours(3).withMinute(0).withSecond(0).withNano(0));
        CheckInTask task = scheduledTask(natural, natural.minusSeconds(120), true);

        applyRestore(task, natural.getHour(), natural.getMinute(), false, true, null, now, false, false);

        assertEquals(natural, task.getTargetTime());
        assertEquals(natural, task.getActualTriggerTime());
        assertEquals(0, task.getRandomOffsetSeconds());
        assertFalse(task.isUseRandomOffset());
        assertEquals(TaskStatus.SCHEDULED, task.getStatus());
    }

    @Test
    public void restore_hourOrMinuteChanged_recomputesFromNewNaturalTime() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 8, 0);
        LocalDateTime oldNatural = LocalDateTime.of(2026, 12, 2, 9, 0);
        CheckInTask task = scheduledTask(oldNatural, oldNatural.minusSeconds(90), true);

        SlotScheduleHelper.RestoreDecision decision = SlotScheduleHelper.resolveRestore(
                task, 10, 0, true, true, null, now, false, false);

        assertEquals(LocalDateTime.of(2026, 12, 2, 10, 0), decision.targetTime);
        assertFalse(decision.preservePersistedTrigger);
    }

    @Test
    public void restore_skipDateAddedForTriggerDay_recomputesNextOpenDay() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 8, 0);
        LocalDateTime natural = LocalDateTime.of(2026, 12, 2, 9, 0);
        CheckInTask task = scheduledTask(natural, natural.minusSeconds(90), true);
        Set<LocalDate> skip = Set.of(LocalDate.of(2026, 12, 2));

        SlotScheduleHelper.RestoreDecision decision = SlotScheduleHelper.resolveRestore(
                task, 9, 0, true, true, skip, now, false, false);

        assertEquals(LocalDateTime.of(2026, 12, 3, 9, 0), decision.targetTime);
        assertFalse(decision.preservePersistedTrigger);
    }

    @Test
    public void restore_exactBoundaryOffsets_arePreserved_butOutsideRangeIsNot() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 8, 0);
        LocalDateTime natural = LocalDateTime.of(2026, 12, 2, 9, 0);
        int max = SlotScheduleHelper.RANDOM_OFFSET_MAX_SECONDS;

        for (int offset : new int[]{-max, max}) {
            CheckInTask task = scheduledTask(natural, natural.plusSeconds(offset), true);
            SlotScheduleHelper.RestoreDecision decision = SlotScheduleHelper.resolveRestore(
                    task, 9, 0, true, true, null, now, false, false);
            assertTrue("offset " + offset + " should be preserved", decision.preservePersistedTrigger);
            assertEquals(natural, decision.targetTime);
        }

        CheckInTask justOutside = scheduledTask(natural, natural.minusSeconds(max + 1), true);
        SlotScheduleHelper.RestoreDecision decision = SlotScheduleHelper.resolveRestore(
                justOutside, 9, 0, true, true, null, now, false, false);
        assertFalse(decision.preservePersistedTrigger);
        assertEquals(natural, decision.targetTime);
    }

    @Test
    public void restore_forceRecomputeOrSkipToday_doesNotPreserve() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 8, 0);
        LocalDateTime natural = LocalDateTime.of(2026, 12, 2, 9, 0);
        CheckInTask task = scheduledTask(natural, natural.minusSeconds(30), true);

        SlotScheduleHelper.RestoreDecision forced = SlotScheduleHelper.resolveRestore(
                task, 9, 0, true, true, null, now, false, true);
        assertFalse(forced.preservePersistedTrigger);
        assertEquals(natural, forced.targetTime);

        SlotScheduleHelper.RestoreDecision skipToday = SlotScheduleHelper.resolveRestore(
                task, 9, 0, true, true, null, now, true, false);
        assertFalse(skipToday.preservePersistedTrigger);
        assertEquals(LocalDateTime.of(2026, 12, 3, 9, 0), skipToday.targetTime);
    }

    @Test
    public void restore_preciseTimeWithoutOffset_preservesExactNatural() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 8, 0);
        LocalDateTime natural = LocalDateTime.of(2026, 12, 2, 9, 0);
        CheckInTask task = scheduledTask(natural, natural, false);

        SlotScheduleHelper.RestoreDecision decision = SlotScheduleHelper.resolveRestore(
                task, 9, 0, false, true, null, now, false, false);

        assertTrue(decision.preservePersistedTrigger);
        assertEquals(natural, decision.targetTime);
    }

    private static CheckInTask scheduledTask(
            LocalDateTime target, LocalDateTime trigger, boolean useRandomOffset) {
        CheckInTask task = new CheckInTask(
                "上班", "http://example.com", "#btn", target, useRandomOffset, "msedge");
        task.setStatus(TaskStatus.SCHEDULED);
        task.setActualTriggerTime(trigger);
        task.setRandomOffsetSeconds(SlotScheduleHelper.offsetSeconds(target, trigger));
        return task;
    }

    /**
     * 模擬 SlotController 重啟還原：依還原決策重設任務後交給 SchedulerService 排程。
     */
    private void applyRestore(
            CheckInTask task,
            int hour,
            int minute,
            boolean useRandomOffset,
            boolean weekdaysOnly,
            Collection<LocalDate> skipDates,
            LocalDateTime decisionNow,
            boolean skipRemainingTodayWindow,
            boolean forceRecompute) {
        SlotScheduleHelper.RestoreDecision decision = SlotScheduleHelper.resolveRestore(
                task, hour, minute, useRandomOffset, weekdaysOnly, skipDates,
                decisionNow, skipRemainingTodayWindow, forceRecompute);
        task.setTargetTime(decision.targetTime);
        task.setUseRandomOffset(useRandomOffset);
        if (decision.preservePersistedTrigger && task.hasComputedSchedule()) {
            task.setRandomOffsetSeconds(
                    SlotScheduleHelper.offsetSeconds(decision.targetTime, task.getActualTriggerTime()));
        } else {
            task.setActualTriggerTime(null);
            task.setRandomOffsetSeconds(0);
        }
        task.setStatus(TaskStatus.PENDING);

        boolean ok = schedulerService.scheduleTask(task, t -> { }, msg -> { }, (t, done) -> done.run());
        assertTrue("scheduleTask failed for target " + task.getTargetTime(), ok);
    }

    private static LocalDateTime futureWeekdaySlot(LocalDateTime candidate) {
        int hour = candidate.getHour();
        int minute = candidate.getMinute();
        // 避開 00:00：負向偏移可能跨到前一天，weekdaysOnly 時若前一天是週末，還原會當成失效。
        if (hour == 0) {
            hour = 10;
        }
        LocalDate date = candidate.toLocalDate();
        while (SlotScheduleHelper.isWeekend(date)) {
            date = date.plusDays(1);
        }
        return date.atTime(hour, minute, 0);
    }
}
