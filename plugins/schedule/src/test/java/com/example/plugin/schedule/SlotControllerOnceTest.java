package com.example.plugin.schedule;

import com.example.model.CheckInTask;
import com.example.model.TaskStatus;
import com.example.plugin.host.CheckInEngine;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.HeartbeatPort;
import com.example.service.CheckInHistoryService;
import com.example.service.ConfigPersistenceService;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.SchedulerService;
import com.example.service.TaskPersistenceService;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1717 單次模式：排程計算、跑完自動停用、過期不補跑、舊設定相容。
 *
 * <p>「現在」一律用注入的固定時鐘（2090 年，遠在排程服務的真實時間之後，所以不會真的觸發），
 * 與機器時區無關；CI 跑 UTC 也一樣。
 */
public class SlotControllerOnceTest {

    /** 可往前撥的假時鐘。 */
    static final class TestClock extends Clock {
        private Instant now;
        private final ZoneId zone;

        TestClock(LocalDateTime local, ZoneId zone) {
            this.zone = zone;
            this.now = local.atZone(zone).toInstant();
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId z) {
            return new TestClock(LocalDateTime.ofInstant(now, z), z);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<String> logs = new ArrayList<>();
    private SchedulerService scheduler;
    private PanelFactory.SlotPanelRefs slotRefs;
    private PanelFactory.CheckInHistoryRefs historyRefs;
    private SlotController controller;
    private CloudConfig config;
    private ConfigPersistenceService configs;
    private TaskPersistenceService tasks;
    private CheckInHistoryService history;
    private Path onceFile;
    private TestClock clock;
    private final AtomicInteger engineRuns = new AtomicInteger();

    @Before
    public void setUp() throws Exception {
        // 刻意用非 UTC 的時區，順便證明沒有偷用機器時區
        clock = new TestClock(LocalDateTime.of(2090, 1, 1, 9, 0, 0), ZoneId.of("Asia/Taipei"));
        Path dir = tmp.newFolder().toPath();
        onceFile = dir.resolve(SlotOnce.FILE_NAME);
        tasks = new TaskPersistenceService(dir.resolve("tasks.json"));
        history = new CheckInHistoryService(dir.resolve("history.json"));
        configs = new ConfigPersistenceService(dir.resolve("config.json"));
        scheduler = new SchedulerService();
        CoreServices.registerCheckInEngine((url, button, browser, log) -> {
            engineRuns.incrementAndGet();
            return true;
        });
        config = new CloudConfig();
        config.targetUrl = "https://example.invalid/once";
        config.buttonId = "#go";
        config.workIn.hour = 10;
        config.workIn.minute = 0;
        config.workIn.enabled = false;
        config.workIn.useRandomOffset = false;
        build();
    }

    @After
    public void tearDown() {
        scheduler.shutdown();
        CoreServices.resetForTests();
    }

    private void build() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            slotRefs = new PanelFactory.SlotPanelRefs();
            historyRefs = new PanelFactory.CheckInHistoryRefs();
            JPanel slotPanel = PanelFactory.createSlotPanel(slotRefs,
                    UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            JPanel historyPanel = PanelFactory.createCheckInHistoryPanel(
                    historyRefs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            JPanel body = new JPanel(new BorderLayout());
            body.add(slotPanel, BorderLayout.NORTH);
            body.add(historyPanel, BorderLayout.CENTER);
            controller = new SlotController(null, slotRefs, historyRefs, scheduler, HeartbeatPort.NONE,
                    tasks, history, configs, logs::add, () -> { }, onceFile, clock);
            controller.bindUi();
            controller.loadConfigToUi(config);
        });
        flush();
    }

    private static void flush() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });
    }

    private void edt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
        flush();
    }

    private void selectOnce(String date, int hour, int minute) throws Exception {
        edt(() -> {
            slotRefs.workIn.hourCombo.setSelectedIndex(hour);
            slotRefs.workIn.minuteCombo.setSelectedIndex(minute);
            controller.modeComboForTests().setSelectedIndex(1);
            if (date != null) {
                controller.dateFieldForTests().setText(date);
            }
        });
    }

    private CheckInTask task() {
        return scheduler.getTask("work-in");
    }

    @Test
    public void legacyConfigDefaultsToDailyAndKeepsSkipDatesButton() throws Exception {
        assertEquals(0, controller.modeComboForTests().getSelectedIndex());
        assertFalse("每日不顯示日期欄", controller.dateFieldForTests().isShowing()
                || controller.dateFieldForTests().getParent().isVisible());
        assertTrue(slotRefs.skipDatesButton.isVisible());
        assertFalse(controller.onceHintForTests().isVisible());
    }

    @Test
    public void onceDefaultsDateToTodayOrTomorrowFollowingTimeChanges() throws Exception {
        edt(() -> controller.modeComboForTests().setSelectedIndex(1));
        assertEquals("10:00 還沒到，預設今天", "2090-01-01", controller.dateFieldForTests().getText());
        assertTrue(controller.dateFieldForTests().getParent().isVisible());
        assertFalse("單次隱藏跳過日期", slotRefs.skipDatesButton.isVisible());
        edt(() -> slotRefs.workIn.hourCombo.setSelectedIndex(8));
        assertEquals("08:00 已過，預設明天", "2090-01-02", controller.dateFieldForTests().getText());
        edt(() -> slotRefs.workIn.hourCombo.setSelectedIndex(9));
        assertEquals("09:00 剛好現在也算已過", "2090-01-02", controller.dateFieldForTests().getText());
        edt(() -> slotRefs.workIn.minuteCombo.setSelectedIndex(1));
        assertEquals("09:01 還沒到", "2090-01-01", controller.dateFieldForTests().getText());
        // 手動改過日期就不再跟著時間跑
        edt(() -> controller.dateFieldForTests().setText("2090-02-03"));
        edt(() -> slotRefs.workIn.hourCombo.setSelectedIndex(5));
        assertEquals("2090-02-03", controller.dateFieldForTests().getText());
        SlotOnce saved = SlotOnce.load(onceFile);
        assertTrue(saved.isOnce());
        assertTrue(saved.isDateManual());
        assertEquals(LocalDate.of(2090, 2, 3), saved.date());
        // 切回每日：跳過日期回來，模式存檔
        edt(() -> controller.modeComboForTests().setSelectedIndex(0));
        assertTrue(slotRefs.skipDatesButton.isVisible());
        assertFalse(SlotOnce.load(onceFile).isOnce());
    }

    @Test
    public void enablingOnceSchedulesExactlyThatDateAndTime() throws Exception {
        selectOnce("2090-01-03", 10, 30);
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        edt(() -> controller.refreshSlotCards()); // 主程式在槽位狀態改變後會刷新卡片
        CheckInTask task = task();
        assertEquals(TaskStatus.SCHEDULED, task.getStatus());
        assertEquals(LocalDateTime.of(2090, 1, 3, 10, 30, 0), task.getTargetTime());
        assertEquals("精準時間", LocalDateTime.of(2090, 1, 3, 10, 30, 0), task.getActualTriggerTime());
        assertTrue(slotRefs.workIn.triggerLabel.getText(), slotRefs.workIn.triggerLabel.getText().startsWith("2090-01-03 10:30:00"));
        assertTrue(slotRefs.workIn.countdownLabel.getText(), slotRefs.workIn.countdownLabel.getText().contains("天"));
        assertFalse("啟用中鎖定模式與日期", controller.modeComboForTests().isEnabled());
        assertFalse(controller.dateFieldForTests().isEnabled());
        assertTrue(config.workIn.enabled);
    }

    @Test
    public void randomOffsetNeverLandsInThePast() throws Exception {
        config.workIn.useRandomOffset = true;
        build();
        for (int i = 0; i < 40; i++) {
            // 原定時間只在 1 分鐘後：隨機提前不能早於現在
            LocalDateTime target = LocalDateTime.of(2090, 1, 1, 9, 1, 0);
            selectOnce("2090-01-01", target.getHour(), target.getMinute());
            edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
            LocalDateTime actual = task().getActualTriggerTime();
            assertTrue("實際觸發要在現在之後：" + actual, actual.isAfter(LocalDateTime.of(2090, 1, 1, 9, 0, 0)));
            assertTrue(Math.abs(Duration.between(target, actual).getSeconds()) <= 300);
            assertEquals(TaskStatus.SCHEDULED, task().getStatus());
            edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        }
    }

    @Test
    public void onceDisablesItselfAfterRunAndRecordsResult() throws Exception {
        selectOnce("2090-01-01", 10, 0);
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        assertTrue(config.workIn.enabled);
        clock.advance(Duration.ofHours(1)); // 10:00 到了
        CheckInTask task = task();
        controller.executeCheckInForTask(task, null); // 與排程執行緒相同的呼叫
        flush();
        assertEquals(1, engineRuns.get());
        assertEquals(TaskStatus.SUCCESS, task.getStatus());
        assertTrue(task.getResultMessage(), task.getResultMessage().startsWith("單次已完成"));
        assertFalse("自動取消啟用", config.workIn.enabled);
        assertFalse(slotRefs.workIn.enabledCheckBox.isSelected());
        assertTrue("已存檔", !configs.loadConfig(null).workIn.enabled);
        assertTrue(slotRefs.workIn.resultLabel.getText(), slotRefs.workIn.resultLabel.getText().startsWith("單次已完成"));
        assertTrue(modeStillOnceOnDisk());
        assertTrue("工作已存檔", Files.readString(tmp.getRoot().toPath().resolve(
                onceFile.getParent().getFileName().toString()).resolve("tasks.json")).contains("單次已完成"));
        assertFalse("不再排下一次", task.getStatus() == TaskStatus.SCHEDULED);
        assertTrue(logs.toString(), logs.stream().anyMatch(l -> l.contains("單次工作已完成")));
        assertEquals("執行記錄有一筆", 1, history.getRecent().size());
    }

    @Test
    public void failedOnceRunAlsoDisablesWithoutRetry() throws Exception {
        CoreServices.registerCheckInEngine((url, button, browser, log) -> {
            engineRuns.incrementAndGet();
            return false;
        });
        selectOnce("2090-01-01", 10, 0);
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        clock.advance(Duration.ofHours(1));
        controller.executeCheckInForTask(task(), null);
        flush();
        assertEquals(TaskStatus.FAILED, task().getStatus());
        assertTrue(task().getResultMessage(), task().getResultMessage().startsWith("單次已執行（失敗）"));
        assertFalse(config.workIn.enabled);
        assertFalse(slotRefs.workIn.enabledCheckBox.isSelected());
    }

    @Test
    public void oncePastGraceWhenTimerWakesLateIsExpiredNotRun() throws Exception {
        selectOnce("2090-01-01", 10, 0);
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        clock.advance(Duration.ofHours(1).plusMinutes(3)); // 睡到 10:03 才醒
        controller.executeCheckInForTask(task(), null);
        flush();
        assertEquals("不能誤觸發", 0, engineRuns.get());
        assertEquals(TaskStatus.CANCELLED, task().getStatus());
        assertEquals("單次已過期，未執行", task().getResultMessage());
        assertFalse(config.workIn.enabled);
        assertFalse(slotRefs.workIn.enabledCheckBox.isSelected());
        assertEquals(0, history.getRecent().size());
    }

    @Test
    public void onceWithinGraceStillRuns() throws Exception {
        selectOnce("2090-01-01", 10, 0);
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        clock.advance(Duration.ofHours(1).plusMinutes(1));
        controller.executeCheckInForTask(task(), null);
        flush();
        assertEquals(1, engineRuns.get());
        assertTrue(task().getResultMessage().startsWith("單次已完成"));
    }

    @Test
    public void periodicRecheckExpiresMissedOnceWithoutRunning() throws Exception {
        selectOnce("2090-01-01", 10, 0);
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        assertEquals(TaskStatus.SCHEDULED, task().getStatus());
        clock.advance(Duration.ofHours(5)); // 電腦睡了一整個早上
        edt(() -> controller.refreshSlotCards());
        flush();
        assertEquals(0, engineRuns.get());
        assertEquals(TaskStatus.CANCELLED, task().getStatus());
        assertEquals("單次已過期，未執行", task().getResultMessage());
        assertFalse(config.workIn.enabled);
        assertFalse(slotRefs.workIn.enabledCheckBox.isSelected());
        assertTrue(slotRefs.workIn.resultLabel.getText(), slotRefs.workIn.resultLabel.getText().contains("已過期"));
        assertTrue(logs.toString(), logs.stream().anyMatch(l -> l.contains("單次排程已過期")));
    }

    @Test
    public void expiredOnceOnLoadIsDisabledNotMisfired() throws Exception {
        SlotOnce once = new SlotOnce();
        once.setOnce(true);
        once.setDate(LocalDate.of(2090, 1, 1));
        once.setDateManual(true);
        assertTrue(once.save(onceFile));
        config.workIn.enabled = true;
        config.workIn.hour = 8; // 原定 08:00，現在 09:00
        config.workIn.minute = 0;
        build();
        edt(() -> controller.initializeFromPersistence());
        assertEquals(0, engineRuns.get());
        assertFalse(config.workIn.enabled);
        assertFalse(slotRefs.workIn.enabledCheckBox.isSelected());
        assertEquals(TaskStatus.CANCELLED, task().getStatus());
        assertEquals("單次已過期，未執行", task().getResultMessage());
        assertFalse("存檔也是停用", configs.loadConfig(null).workIn.enabled);
        assertTrue(logs.toString(), logs.stream().anyMatch(l -> l.contains("單次排程已過期")));
    }

    @Test
    public void futureOnceIsRestoredOnLoad() throws Exception {
        SlotOnce once = new SlotOnce();
        once.setOnce(true);
        once.setDate(LocalDate.of(2090, 1, 1));
        once.setDateManual(true);
        assertTrue(once.save(onceFile));
        config.workIn.enabled = true; // 10:00 還沒到
        build();
        edt(() -> controller.initializeFromPersistence());
        assertTrue(config.workIn.enabled);
        assertEquals(TaskStatus.SCHEDULED, task().getStatus());
        assertEquals(LocalDateTime.of(2090, 1, 1, 10, 0), task().getActualTriggerTime());
        assertTrue(slotRefs.workIn.enabledCheckBox.isSelected());
    }

    @Test
    public void enablingPastOnceIsRefusedWithInlineHint() throws Exception {
        selectOnce("2089-12-31", 10, 0);
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        assertFalse(slotRefs.workIn.enabledCheckBox.isSelected());
        assertFalse(config.workIn.enabled);
        assertTrue(controller.onceHintForTests().isVisible());
        assertTrue(controller.onceHintForTests().getText(), controller.onceHintForTests().getText().contains("已過"));
        assertTrue(task() == null || task().getStatus() != TaskStatus.SCHEDULED);
    }

    @Test
    public void enablingWithBadDateTextIsRefused() throws Exception {
        selectOnce("2090-13-40", 10, 0);
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        assertFalse(slotRefs.workIn.enabledCheckBox.isSelected());
        assertTrue(controller.onceHintForTests().isVisible());
        assertTrue(controller.onceHintForTests().getText().contains("YYYY-MM-DD"));
    }

    @Test
    public void reenablingAfterCompletionSchedulesAgainForNewDate() throws Exception {
        selectOnce("2090-01-01", 10, 0);
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        clock.advance(Duration.ofHours(1));
        controller.executeCheckInForTask(task(), null);
        flush();
        assertFalse(config.workIn.enabled);
        edt(() -> controller.dateFieldForTests().setText("2090-01-05"));
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        assertTrue(config.workIn.enabled);
        assertEquals(TaskStatus.SCHEDULED, task().getStatus());
        assertEquals(LocalDateTime.of(2090, 1, 5, 10, 0), task().getActualTriggerTime());
    }

    private boolean modeStillOnceOnDisk() {
        return SlotOnce.load(onceFile).isOnce();
    }

    @Test
    public void dailyModeStillSchedulesLikeBefore() throws Exception {
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        assertEquals(TaskStatus.SCHEDULED, task().getStatus());
        assertNotNull(task().getActualTriggerTime());
        // 每日跑完後仍維持啟用（由排程服務重排，不被單次邏輯停用）
        controller.executeCheckInForTask(task(), null);
        flush();
        assertTrue(config.workIn.enabled);
        assertFalse(task().getResultMessage().startsWith("單次"));
    }

    @SuppressWarnings("unused")
    private static final ZoneOffset UNUSED = ZoneOffset.UTC;
}
