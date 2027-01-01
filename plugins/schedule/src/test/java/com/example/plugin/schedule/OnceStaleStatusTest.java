package com.example.plugin.schedule;

import com.example.model.CheckInTask;
import com.example.model.TaskStatus;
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

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 單次排程跑完後停在「[成功] 成功」；停用中改了日期／時間，或勾「啟用」因時間已過被退回時，
 * 要清回「[待命] 待命中」，不能讓舊的成功狀態看起來像這次已經跑過。
 * 固定時鐘 2090-01-01 09:00（Asia/Taipei）。
 */
public class OnceStaleStatusTest {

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
    private SlotControllerOnceTest.TestClock clock;

    @Before
    public void setUp() throws Exception {
        clock = new SlotControllerOnceTest.TestClock(LocalDateTime.of(2090, 1, 1, 9, 0, 0), ZoneId.of("Asia/Taipei"));
        Path dir = tmp.newFolder().toPath();
        onceFile = dir.resolve(SlotOnce.FILE_NAME);
        tasks = new TaskPersistenceService(dir.resolve("tasks.json"));
        history = new CheckInHistoryService(dir.resolve("history.json"));
        configs = new ConfigPersistenceService(dir.resolve("config.json"));
        scheduler = new SchedulerService();
        CoreServices.registerCheckInEngine((url, button, browser, log) -> true);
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
            PanelFactory.createSlotPanel(slotRefs,
                    UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            PanelFactory.createCheckInHistoryPanel(historyRefs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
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

    private CheckInTask task() {
        return scheduler.getTask(SlotController.ONCE_TASK_ID);
    }

    private javax.swing.JCheckBox onceEnabled() {
        return controller.oncePanelForTests().enabledCheckBox;
    }

    private String statusText() {
        return controller.oncePanelForTests().statusLabel.getText();
    }

    private String resultText() {
        return controller.oncePanelForTests().resultLabel.getText();
    }

    /** 排一次 2090-01-01 10:00 的單次並讓它成功跑完，之後停用、停在成功。 */
    private void runOnceSuccessfully() throws Exception {
        edt(() -> {
            controller.oncePanelForTests().randomOffsetCheckBox.setSelected(false);
            controller.oncePanelForTests().hourCombo.setSelectedIndex(10);
            controller.oncePanelForTests().minuteCombo.setSelectedIndex(0);
            controller.dateFieldForTests().setText("2090-01-01");
        });
        edt(() -> onceEnabled().doClick());
        assertEquals(TaskStatus.SCHEDULED, task().getStatus());
        clock.advance(Duration.ofHours(1));
        controller.executeCheckInForTask(task(), null);
        flush();
        edt(() -> controller.refreshSlotCards());
        assertEquals(TaskStatus.SUCCESS, task().getStatus());
        assertFalse(onceEnabled().isSelected());
        assertEquals("[成功] 成功", statusText());
        assertEquals("SUCCESS", SlotOnce.load(onceFile).lastStatus());
    }

    private void assertBackToPending() {
        assertEquals(TaskStatus.PENDING, task().getStatus());
        assertEquals("[待命] 待命中", statusText());
        assertFalse("結果欄不能留著上次的完成訊息：" + resultText(), resultText().contains("單次已完成"));
        assertEquals("", task().getDisplayResultMessage() == null ? "" : task().getDisplayResultMessage());
        assertEquals("", SlotOnce.load(onceFile).lastStatus());
        assertEquals("", SlotOnce.load(onceFile).lastMessage());
    }

    @Test
    public void resultStaysUntilUserEditsAfterCompletion() throws Exception {
        runOnceSuccessfully();
        // 沒改設定前（重新整理卡片）仍保留上次結果
        edt(() -> controller.refreshSlotCards());
        assertEquals(TaskStatus.SUCCESS, task().getStatus());
        assertTrue(resultText(), resultText().contains("單次已完成"));
        assertEquals("SUCCESS", SlotOnce.load(onceFile).lastStatus());
    }

    @Test
    public void restartBeforeEditKeepsLastResult() throws Exception {
        runOnceSuccessfully();
        scheduler.shutdown();
        scheduler = new SchedulerService();
        build();
        edt(() -> controller.initializeFromPersistence());
        edt(() -> controller.refreshSlotCards());
        assertEquals("重啟後、使用者還沒改設定前，保留上次成功結果", TaskStatus.SUCCESS, task().getStatus());
        assertEquals("SUCCESS", SlotOnce.load(onceFile).lastStatus());
    }

    @Test
    public void clickingTodayAfterSuccessClearsStaleStatus() throws Exception {
        runOnceSuccessfully();
        clock.advance(Duration.ofDays(1)); // 隔天 10:00，原本的 2090-01-01 已是過去
        edt(() -> controller.todayButtonForTests().doClick());
        assertEquals("2090-01-02", controller.dateFieldForTests().getText());
        assertBackToPending();
    }

    @Test
    public void typingAnotherDateAfterSuccessClearsStaleStatus() throws Exception {
        runOnceSuccessfully();
        edt(() -> controller.dateFieldForTests().setText("2090-01-05"));
        assertBackToPending();
    }

    @Test
    public void calendarPickAfterSuccessClearsStaleStatus() throws Exception {
        runOnceSuccessfully();
        edt(() -> controller.onCalendarPicked(java.time.LocalDate.of(2090, 1, 6)));
        assertBackToPending();
    }

    @Test
    public void changingTimeAfterSuccessClearsStaleStatus() throws Exception {
        runOnceSuccessfully();
        edt(() -> controller.oncePanelForTests().hourCombo.setSelectedIndex(15));
        assertBackToPending();
    }

    @Test
    public void changingMinuteAfterSuccessClearsStaleStatus() throws Exception {
        runOnceSuccessfully();
        edt(() -> controller.oncePanelForTests().minuteCombo.setSelectedIndex(30));
        assertBackToPending();
    }

    @Test
    public void changingRandomAfterSuccessClearsStaleStatus() throws Exception {
        runOnceSuccessfully();
        edt(() -> controller.oncePanelForTests().randomOffsetCheckBox.doClick());
        assertBackToPending();
    }

    @Test
    public void enablingPastOnceAfterSuccessRevertsAndClearsStaleStatus() throws Exception {
        runOnceSuccessfully();
        // 日期時間仍是已跑過的 2090-01-01 10:00（已過），直接勾「啟用」
        edt(() -> onceEnabled().doClick());
        assertFalse("時間已過，啟用要退回取消", onceEnabled().isSelected());
        assertFalse(SlotOnce.load(onceFile).isEnabled());
        assertBackToPending();
    }

    @Test
    public void enablingWithBadDateAfterSuccessRevertsAndClearsStaleStatus() throws Exception {
        runOnceSuccessfully();
        edt(() -> controller.dateFieldForTests().setText("2090-13-40"));
        edt(() -> onceEnabled().doClick());
        assertFalse(onceEnabled().isSelected());
        assertEquals(TaskStatus.PENDING, task().getStatus());
        assertEquals("[待命] 待命中", statusText());
        assertEquals("", SlotOnce.load(onceFile).lastStatus());
    }

    @Test
    public void todayThenEnableWithPastTimeDoesNotShowSuccess() throws Exception {
        runOnceSuccessfully();
        // 使用者情境：日期不對 → 按「今天」（日期本來就是今天，沒變）→ 再勾啟用，但 10:00 已過
        edt(() -> controller.todayButtonForTests().doClick());
        edt(() -> onceEnabled().doClick());
        assertFalse(onceEnabled().isSelected());
        assertBackToPending();
    }

    @Test
    public void expiredCancelledStatusIsClearedWhenDateChanges() throws Exception {
        edt(() -> {
            controller.oncePanelForTests().randomOffsetCheckBox.setSelected(false);
            controller.oncePanelForTests().hourCombo.setSelectedIndex(10);
            controller.dateFieldForTests().setText("2090-01-01");
        });
        edt(() -> onceEnabled().doClick());
        clock.advance(Duration.ofHours(5));
        edt(() -> controller.refreshSlotCards());
        assertEquals(TaskStatus.CANCELLED, task().getStatus());
        edt(() -> controller.dateFieldForTests().setText("2090-01-04"));
        assertEquals(TaskStatus.PENDING, task().getStatus());
        assertEquals("[待命] 待命中", statusText());
        assertEquals("", SlotOnce.load(onceFile).lastStatus());
    }

    @Test
    public void clearedStatusSurvivesRestart() throws Exception {
        runOnceSuccessfully();
        edt(() -> controller.dateFieldForTests().setText("2090-01-05"));
        assertBackToPending();
        scheduler.shutdown();
        scheduler = new SchedulerService();
        build();
        edt(() -> controller.initializeFromPersistence());
        edt(() -> controller.refreshSlotCards());
        assertEquals("清掉之後重啟也不能把舊成功帶回來", TaskStatus.PENDING, task().getStatus());
        assertFalse(resultText(), resultText().contains("單次已完成"));
    }

    @Test
    public void editingDisabledOnceRemovesPreviousPlannedTime() throws Exception {
        runOnceSuccessfully();
        edt(() -> controller.dateFieldForTests().setText("2090-01-05"));
        assertEquals(TaskStatus.PENDING, task().getStatus());
        org.junit.Assert.assertNull(task().getTargetTime());
        org.junit.Assert.assertNull(task().getActualTriggerTime());
        assertFalse(task().hasComputedSchedule());

        scheduler.shutdown();
        scheduler = new SchedulerService();
        build();
        edt(() -> controller.initializeFromPersistence());
        org.junit.Assert.assertNull(task().getTargetTime());
        assertEquals(TaskStatus.PENDING, task().getStatus());

        edt(() -> {
            controller.dateFieldForTests().setText("2090-01-05");
            onceEnabled().doClick();
        });
        assertEquals(TaskStatus.SCHEDULED, task().getStatus());
        assertEquals(LocalDateTime.of(2090, 1, 5, 10, 0), task().getTargetTime());
    }

    @Test
    public void disabledPendingPastOnceReportsDisabled() throws Exception {
        runOnceSuccessfully();
        edt(() -> onceEnabled().doClick()); // 時間已過，啟用被退回並清除
        saveLegacyOnce(LocalDateTime.of(2090, 1, 1, 10, 0), TaskStatus.PENDING, "");
        restartFromSaved();
        assertEquals(TaskStatus.PENDING, task().getStatus());
        assertEquals("未啟用（時間已過），不會執行", task().getResultMessage());
        assertEquals(LocalDateTime.of(2090, 1, 1, 10, 0), task().getTargetTime());
    }

    @Test
    public void startupRemovesOldTimeLeftByPreviousPluginAfterEdit() throws Exception {
        runOnceSuccessfully();
        edt(() -> controller.dateFieldForTests().setText("2090-01-05"));
        saveLegacyOnce(LocalDateTime.of(2090, 1, 1, 10, 0), TaskStatus.PENDING, "");
        restartFromSaved();
        assertEquals(TaskStatus.PENDING, task().getStatus());
        org.junit.Assert.assertNull(task().getTargetTime());
        org.junit.Assert.assertNull(task().getActualTriggerTime());
    }

    @Test
    public void missedOnceAndLegacyMissedOnceReportMissed() throws Exception {
        runOnceSuccessfully();
        saveLegacyOnce(LocalDateTime.of(2090, 1, 1, 10, 0), TaskStatus.CANCELLED, "單次已過期，未執行");
        restartFromSaved();
        assertEquals(TaskStatus.CANCELLED, task().getStatus());
        assertEquals("已錯過，未執行", task().getResultMessage());

        edt(() -> {
            controller.dateFieldForTests().setText("2090-01-03");
            controller.oncePanelForTests().hourCombo.setSelectedIndex(10);
        });
        edt(() -> onceEnabled().doClick());
        assertEquals(TaskStatus.SCHEDULED, task().getStatus());
        clock.advance(Duration.ofDays(3));
        edt(() -> controller.refreshSlotCards());
        assertEquals(TaskStatus.CANCELLED, task().getStatus());
        assertEquals("已錯過，未執行", task().getResultMessage());
        assertFalse(SlotOnce.load(onceFile).isEnabled());
    }

    private void saveLegacyOnce(LocalDateTime time, TaskStatus status, String message) throws Exception {
        edt(() -> {
            CheckInTask t = task();
            t.setTargetTime(time);
            t.setActualTriggerTime(time);
            t.setStatus(status);
            t.setResultMessage(message);
            t.setLastResultStatus(null);
            t.setLastResultMessage("");
            controller.persistTasks();
        });
    }

    private void restartFromSaved() throws Exception {
        scheduler.shutdown();
        scheduler = new SchedulerService();
        build();
        edt(() -> controller.initializeFromPersistence());
        edt(() -> controller.refreshSlotCards());
    }

}
