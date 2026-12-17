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
import com.google.gson.Gson;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1924 每日排程與單次排程各自獨立：可同時啟用、單次跑完或過期只停用自己、舊檔相容、心跳同時回報兩個排程、
 * 同時觸發時網頁操作排隊執行。固定時鐘 2090-01-01（週六？不影響：每日排程跳過週末由核心處理，這裡只看狀態）。
 */
public class DualScheduleTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<String> logs = new ArrayList<>();
    private SchedulerService scheduler;
    private PanelFactory.SlotPanelRefs slotRefs;
    private SlotController controller;
    private CloudConfig config;
    private ConfigPersistenceService configs;
    private TaskPersistenceService tasks;
    private Path dir;
    private Path onceFile;
    private SlotControllerOnceTest.TestClock clock;
    private final AtomicInteger engineRuns = new AtomicInteger();

    @Before
    public void setUp() throws Exception {
        clock = new SlotControllerOnceTest.TestClock(LocalDateTime.of(2090, 1, 3, 9, 0, 0), ZoneId.of("Asia/Taipei"));
        dir = tmp.newFolder().toPath();
        onceFile = dir.resolve(SlotOnce.FILE_NAME);
        tasks = new TaskPersistenceService(dir.resolve("tasks.json"));
        configs = new ConfigPersistenceService(dir.resolve("config.json"));
        scheduler = new SchedulerService();
        CoreServices.registerCheckInEngine((url, button, browser, log) -> {
            engineRuns.incrementAndGet();
            return true;
        });
        config = new CloudConfig();
        config.targetUrl = "https://example.invalid/dual";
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
            PanelFactory.CheckInHistoryRefs historyRefs = new PanelFactory.CheckInHistoryRefs();
            JPanel slotPanel = PanelFactory.createSlotPanel(slotRefs,
                    UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            JPanel historyPanel = PanelFactory.createCheckInHistoryPanel(
                    historyRefs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            JPanel body = new JPanel(new BorderLayout());
            body.add(slotPanel, BorderLayout.NORTH);
            body.add(historyPanel, BorderLayout.CENTER);
            controller = new SlotController(null, slotRefs, historyRefs, scheduler, HeartbeatPort.NONE,
                    tasks, new CheckInHistoryService(dir.resolve("history.json")), configs, logs::add, () -> { },
                    onceFile, clock);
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

    private OnceSchedulePanel once() {
        return controller.oncePanelForTests();
    }

    private CheckInTask daily() {
        return scheduler.getTask("work-in");
    }

    private CheckInTask onceTask() {
        return scheduler.getTask(SlotController.ONCE_TASK_ID);
    }

    /** 啟用每日 10:00，並設定單次 2090-01-03 18:00（精準）後啟用。 */
    private void enableBoth() throws Exception {
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        edt(() -> {
            once().randomOffsetCheckBox.setSelected(false);
            once().hourCombo.setSelectedIndex(18);
            once().minuteCombo.setSelectedIndex(0);
            controller.dateFieldForTests().setText("2090-01-03");
        });
        edt(() -> once().enabledCheckBox.doClick());
        edt(() -> controller.refreshSlotCards());
    }

    @Test
    public void dailyAndOnceCanBeEnabledAtTheSameTime() throws Exception {
        enableBoth();
        assertTrue(slotRefs.workIn.enabledCheckBox.isSelected());
        assertTrue(once().enabledCheckBox.isSelected());
        assertTrue(config.workIn.enabled);
        assertTrue(SlotOnce.load(onceFile).isEnabled());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        assertEquals(TaskStatus.SCHEDULED, onceTask().getStatus());
        assertEquals(LocalDateTime.of(2090, 1, 3, 18, 0), onceTask().getActualTriggerTime());
        assertEquals("單次排程", onceTask().getName());
        assertTrue(once().triggerLabel.getText(), once().triggerLabel.getText().startsWith("2090-01-03 18:00:00"));
        assertFalse("兩個排程各自有預計觸發", "—".equals(slotRefs.workIn.triggerLabel.getText()));
        // 停用單次不影響每日
        LocalDateTime dailyTrigger = daily().getActualTriggerTime();
        edt(() -> once().enabledCheckBox.doClick());
        assertFalse(once().enabledCheckBox.isSelected());
        assertTrue(slotRefs.workIn.enabledCheckBox.isSelected());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        assertEquals(dailyTrigger, daily().getActualTriggerTime());
        // 反過來：重新啟用單次，再停用每日，單次不受影響
        edt(() -> once().enabledCheckBox.doClick());
        assertEquals(TaskStatus.SCHEDULED, onceTask().getStatus());
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        assertFalse(config.workIn.enabled);
        assertTrue(once().enabledCheckBox.isSelected());
        assertEquals(TaskStatus.SCHEDULED, onceTask().getStatus());
    }

    @Test
    public void onceRunAutoDisablesOnlyOnceAndDailyKeepsGoing() throws Exception {
        enableBoth();
        LocalDateTime dailyTrigger = daily().getActualTriggerTime();
        clock.advance(Duration.ofHours(9)); // 18:00
        controller.executeCheckInForTask(onceTask(), null);
        flush();
        assertEquals(1, engineRuns.get());
        assertTrue(onceTask().getResultMessage(), onceTask().getResultMessage().startsWith("單次已完成"));
        assertFalse("單次自動停用", once().enabledCheckBox.isSelected());
        assertFalse(SlotOnce.load(onceFile).isEnabled());
        assertTrue("每日仍啟用", slotRefs.workIn.enabledCheckBox.isSelected());
        assertTrue(config.workIn.enabled);
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        assertEquals(dailyTrigger, daily().getActualTriggerTime());
        assertTrue(logs.toString(), logs.stream().anyMatch(l -> l.contains("每日排程不受影響")));
    }

    @Test
    public void dailyRunDoesNotTouchEnabledOnce() throws Exception {
        enableBoth();
        controller.executeCheckInForTask(daily(), null);
        flush();
        assertTrue(once().enabledCheckBox.isSelected());
        assertEquals(TaskStatus.SCHEDULED, onceTask().getStatus());
        assertTrue(SlotOnce.load(onceFile).isEnabled());
    }

    @Test
    public void missedOnceExpiresWithoutDisablingDaily() throws Exception {
        enableBoth();
        clock.advance(Duration.ofHours(10)); // 19:00，單次 18:00 已超過寬限
        edt(() -> controller.refreshSlotCards());
        flush();
        assertEquals(0, engineRuns.get());
        assertEquals(TaskStatus.CANCELLED, onceTask().getStatus());
        assertEquals("單次已過期，未執行", onceTask().getResultMessage());
        assertFalse(once().enabledCheckBox.isSelected());
        assertFalse(SlotOnce.load(onceFile).isEnabled());
        assertTrue("每日仍啟用", config.workIn.enabled);
        assertTrue(slotRefs.workIn.enabledCheckBox.isSelected());
    }

    @Test
    public void lateOnceTimerExpiryKeepsDaily() throws Exception {
        enableBoth();
        clock.advance(Duration.ofHours(9).plusMinutes(3));
        controller.executeCheckInForTask(onceTask(), null);
        flush();
        assertEquals(0, engineRuns.get());
        assertEquals("單次已過期，未執行", onceTask().getResultMessage());
        assertFalse(once().enabledCheckBox.isSelected());
        assertTrue(config.workIn.enabled);
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
    }

    @Test
    public void remoteCancelOfOnceOnlyDisablesOnceAndCancelAllDisablesBoth() throws Exception {
        enableBoth();
        edt(() -> controller.handleRemoteCancelTask(SlotController.ONCE_TASK_ID));
        assertFalse(once().enabledCheckBox.isSelected());
        assertFalse(SlotOnce.load(onceFile).isEnabled());
        assertTrue(config.workIn.enabled);
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        edt(() -> once().enabledCheckBox.doClick());
        assertTrue(once().enabledCheckBox.isSelected());
        edt(() -> controller.handleRemoteCancelAll());
        assertFalse(config.workIn.enabled);
        assertFalse(once().enabledCheckBox.isSelected());
        assertFalse(SlotOnce.load(onceFile).isEnabled());
    }

    /** 與核心 HeartbeatService.toTaskPayload 相同的欄位（該方法是 package-private，這裡照抄欄位驗證內容）。 */
    private static Map<String, Object> heartbeatPayloadLike(CheckInTask t) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("name", t.getName());
        m.put("targetTime", t.getFormattedTargetTime());
        m.put("actualTime", t.getFormattedActualTime());
        m.put("status", t.getStatus() != null ? t.getStatus().name() : "PENDING");
        m.put("message", t.getResultMessage());
        return m;
    }

    @Test
    public void heartbeatReportsBothSchedules() throws Exception {
        enableBoth();
        List<String> ids = new ArrayList<>();
        List<Map<String, Object>> payloads = new ArrayList<>();
        for (CheckInTask t : scheduler.getAllTasks()) {
            ids.add(t.getId());
            payloads.add(heartbeatPayloadLike(t));
        }
        assertTrue(ids.toString(), ids.contains("work-in"));
        assertTrue(ids.toString(), ids.contains(SlotController.ONCE_TASK_ID));
        String json = new Gson().toJson(payloads);
        assertTrue(json, json.contains("\"id\":\"schedule-once\""));
        assertTrue(json, json.contains("\"name\":\"單次排程\""));
        assertTrue(json, json.contains("\"status\":\"SCHEDULED\""));
        Map<String, Object> oncePayload = payloads.get(ids.indexOf(SlotController.ONCE_TASK_ID));
        assertEquals("SCHEDULED", oncePayload.get("status"));
        assertTrue(String.valueOf(oncePayload.get("actualTime")),
                String.valueOf(oncePayload.get("actualTime")).startsWith("2090-01-03 18:00"));
    }

    @Test
    public void legacyOnceFileMovesSharedSlotIntoOnceAndLeavesDailyDisabled() throws Exception {
        Files.writeString(onceFile, "{\"mode\":\"once\",\"date\":\"2090-01-04\",\"dateManual\":true}");
        config.workIn.enabled = true;
        config.workIn.hour = 17;
        config.workIn.minute = 45;
        config.workIn.useRandomOffset = false;
        build();
        edt(() -> controller.initializeFromPersistence());
        assertFalse("舊版單次模式：每日排程停用", config.workIn.enabled);
        assertFalse(slotRefs.workIn.enabledCheckBox.isSelected());
        assertTrue("單次排程接手原本的啟用", once().enabledCheckBox.isSelected());
        assertEquals(17, once().hourCombo.getSelectedIndex());
        assertEquals(45, once().minuteCombo.getSelectedIndex());
        assertFalse(once().randomOffsetCheckBox.isSelected());
        assertEquals("2090-01-04", controller.dateFieldForTests().getText());
        assertEquals(TaskStatus.SCHEDULED, onceTask().getStatus());
        assertEquals(LocalDateTime.of(2090, 1, 4, 17, 45), onceTask().getActualTriggerTime());
        assertFalse("每日沒有排程", daily().getStatus() == TaskStatus.SCHEDULED);
        SlotOnce saved = SlotOnce.load(onceFile);
        assertTrue(saved.isEnabled());
        assertFalse("已轉成新格式，不會再轉移一次", saved.isLegacyPending());
        assertFalse("存檔的每日也是停用", configs.loadConfig(null).workIn.enabled);

        // 重開：新格式照存的讀，使用者之後啟用每日也不會被舊 mode 再蓋掉
        edt(() -> slotRefs.workIn.enabledCheckBox.doClick());
        assertTrue(config.workIn.enabled);
        build();
        edt(() -> controller.initializeFromPersistence());
        assertTrue(config.workIn.enabled);
        assertTrue(once().enabledCheckBox.isSelected());
    }

    @Test
    public void legacyDailyFileKeepsDailyAndOnceDisabled() throws Exception {
        Files.writeString(onceFile, "{\"mode\":\"daily\",\"date\":\"\",\"dateManual\":false}");
        config.workIn.enabled = true;
        build();
        edt(() -> controller.initializeFromPersistence());
        assertTrue(config.workIn.enabled);
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        assertFalse(once().enabledCheckBox.isSelected());
        assertFalse(SlotOnce.load(onceFile).isEnabled());
    }

    @Test
    public void newFormatRoundTripKeepsOnceSettings() throws Exception {
        edt(() -> {
            once().randomOffsetCheckBox.setSelected(false);
            once().hourCombo.setSelectedIndex(20);
            once().minuteCombo.setSelectedIndex(15);
            controller.dateFieldForTests().setText("2090-01-06");
        });
        edt(() -> once().enabledCheckBox.doClick());
        SlotOnce saved = SlotOnce.load(onceFile);
        assertTrue(saved.isEnabled());
        assertEquals(20, saved.hour());
        assertEquals(15, saved.minute());
        assertFalse(saved.isUseRandomOffset());
        assertEquals(LocalDate.of(2090, 1, 6), saved.date());
        assertTrue(saved.isDateManual());
        build();
        edt(() -> controller.initializeFromPersistence());
        assertTrue(once().enabledCheckBox.isSelected());
        assertEquals(20, once().hourCombo.getSelectedIndex());
        assertEquals(15, once().minuteCombo.getSelectedIndex());
        assertEquals("2090-01-06", controller.dateFieldForTests().getText());
        assertEquals(TaskStatus.SCHEDULED, onceTask().getStatus());
        assertFalse(config.workIn.enabled);
    }

    @Test
    public void todayButtonSetsOnceDateToTodayWithoutTouchingDaily() throws Exception {
        edt(() -> controller.dateFieldForTests().setText("2090-01-09"));
        edt(() -> controller.todayButtonForTests().doClick());
        assertEquals("2090-01-03", controller.dateFieldForTests().getText());
        assertEquals(LocalDate.of(2090, 1, 3), SlotOnce.load(onceFile).date());
        assertTrue(SlotOnce.load(onceFile).isDateManual());
        assertEquals(10, slotRefs.workIn.hourCombo.getSelectedIndex());
    }

    @Test
    public void simultaneousRunsAreSerialized() throws Exception {
        AtomicInteger concurrent = new AtomicInteger();
        AtomicInteger maxConcurrent = new AtomicInteger();
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CoreServices.registerCheckInEngine((url, button, browser, log) -> {
            int now = concurrent.incrementAndGet();
            maxConcurrent.accumulateAndGet(now, Math::max);
            engineRuns.incrementAndGet();
            firstEntered.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            concurrent.decrementAndGet();
            return true;
        });
        enableBoth();
        CheckInTask d = daily();
        CheckInTask o = onceTask();
        Thread t1 = new Thread(() -> controller.executeCheckInForTask(d, null));
        Thread t2 = new Thread(() -> controller.executeCheckInForTask(o, null));
        t1.start();
        assertTrue(firstEntered.await(5, TimeUnit.SECONDS));
        t2.start();
        Thread.sleep(300);
        assertEquals("第二個要等第一個跑完", 1, engineRuns.get());
        release.countDown();
        t1.join(5000);
        t2.join(5000);
        flush();
        assertEquals(2, engineRuns.get());
        assertEquals(1, maxConcurrent.get());
        assertNotNull(o.getStatus());
    }
}
