package com.example.plugin;

import com.example.model.CheckInTask;
import com.example.model.TaskStatus;
import com.example.service.UpdateIdlePolicy;
import org.junit.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PluginRelaunchTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 1, 12, 0);

    private static CheckInTask task(TaskStatus status, LocalDateTime target, LocalDateTime actual) {
        CheckInTask task = new CheckInTask("t", "https://example.com", "btn", target, false, "chromium");
        task.setActualTriggerTime(actual);
        task.setStatus(status);
        return task;
    }

    @Test
    public void blocksRelaunchWhenNotIdle() {
        List<CheckInTask> busy = List.of(task(TaskStatus.SCHEDULED, NOW.plusMinutes(5), null));
        assertFalse(PluginRelaunch.canRelaunchNow(busy, NOW, () -> false));
        assertFalse(UpdateIdlePolicy.isIdle(busy, NOW));
    }

    @Test
    public void tryRelaunchDoesNotScheduleWhenBusy() throws Exception {
        List<CheckInTask> busy = List.of(task(TaskStatus.CHECKING_IN, NOW, null));
        assertEquals(PluginRelaunch.BUSY_HINT,
                PluginRelaunch.tryRelaunch(busy, NOW, () -> false));
    }

    @Test
    public void allowsWhenIdleAndNoExtraBusy() {
        assertTrue(PluginRelaunch.canRelaunchNow(List.of(), NOW, () -> false));
    }
}