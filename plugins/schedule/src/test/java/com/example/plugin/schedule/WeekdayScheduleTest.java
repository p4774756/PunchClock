package com.example.plugin.schedule;

import com.example.model.CheckInTask;
import com.example.model.TaskStatus;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1929 每日排程的星期勾選：預設一到五、存檔、跳過沒勾的星期與跳過日期、全部不勾、啟用中切換立即重排。 */
public class WeekdayScheduleTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path dir;
    private SchedulerService scheduler;
    private PanelFactory.SlotPanelRefs refs;
    private SlotController controller;
    private ConfigPersistenceService configs;
    private CloudConfig config;

    @Before
    public void setUp() throws Exception {
        dir = tmp.newFolder().toPath();
        scheduler = new SchedulerService();
        configs = new ConfigPersistenceService(dir.resolve("config.json"));
        config = new CloudConfig();
        config.targetUrl = "https://example.invalid/w";
        config.buttonId = "#go";
        config.workIn.hour = 10;
        config.workIn.minute = 0;
        config.workIn.enabled = false;
        config.workIn.useRandomOffset = false;
    }

    @After
    public void tearDown() {
        scheduler.shutdown();
    }

    private void build(boolean loadConfig) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            refs = new PanelFactory.SlotPanelRefs();
            PanelFactory.CheckInHistoryRefs h = new PanelFactory.CheckInHistoryRefs();
            PanelFactory.createSlotPanel(refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            PanelFactory.createCheckInHistoryPanel(h, UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            controller = new SlotController(null, refs, h, scheduler, HeartbeatPort.NONE,
                    new TaskPersistenceService(dir.resolve("tasks.json")),
                    new CheckInHistoryService(dir.resolve("history.json")), configs, m -> { }, () -> { },
                    dir.resolve(SlotOnce.FILE_NAME), Clock.systemDefaultZone());
            controller.bindUi();
            if (loadConfig) {
                controller.loadConfigToUi(config);
            }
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

    private CheckInTask daily() {
        return scheduler.getTask("work-in");
    }

    private Path weekdaysFile() {
        return dir.resolve(Weekdays.FILE_NAME);
    }

    @Test
    public void persistenceDefaultsToMondayThroughFriday() throws Exception {
        Weekdays w = Weekdays.load(weekdaysFile());
        assertEquals(Weekdays.DEFAULT_MASK, w.mask());
        for (DayOfWeek d : DayOfWeek.values()) {
            assertEquals(d.toString(), d.getValue() <= 5, w.isSelected(d));
        }
        Files.writeString(weekdaysFile(), "{\"weekdays\":[6,7]}");
        w = Weekdays.load(weekdaysFile());
        assertTrue(w.isSelected(DayOfWeek.SATURDAY));
        assertTrue(w.isSelected(DayOfWeek.SUNDAY));
        assertFalse(w.isSelected(DayOfWeek.MONDAY));
        Files.writeString(weekdaysFile(), "{\"weekdays\":[]}");
        assertTrue(Weekdays.load(weekdaysFile()).noneSelected());
        Files.writeString(weekdaysFile(), "not json");
        assertEquals(Weekdays.DEFAULT_MASK, Weekdays.load(weekdaysFile()).mask());
        w = new Weekdays();
        w.setSelected(DayOfWeek.WEDNESDAY, false);
        assertTrue(w.save(weekdaysFile()));
        assertFalse(Weekdays.load(weekdaysFile()).isSelected(DayOfWeek.WEDNESDAY));
        assertTrue(Weekdays.load(weekdaysFile()).isSelected(DayOfWeek.MONDAY));
    }

    @Test
    public void uiDefaultsToMondayThroughFridayAndKeepsSkipDates() throws Exception {
        build(true);
        String[] labels = {"一", "二", "三", "四", "五", "六", "日"};
        for (int i = 0; i < 7; i++) {
            assertNotNull(controller.weekdayBoxForTests(i));
            assertEquals(labels[i], controller.weekdayBoxForTests(i).getText());
            assertEquals("星期" + labels[i], i < 5, controller.weekdayBoxForTests(i).isSelected());
        }
        assertNotNull(refs.skipDatesButton);
        assertEquals(controller.weekdayBoxForTests(0).getParent(), refs.skipDatesButton.getParent());
        assertTrue(refs.skipDatesButton.getText().startsWith("跳過日期"));
    }

    @Test
    public void defaultSkipsWeekend() throws Exception {
        build(true);
        edt(() -> refs.workIn.enabledCheckBox.doClick());
        edt(() -> controller.initializeFromPersistence());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        DayOfWeek d = daily().getTargetTime().getDayOfWeek();
        assertTrue(d.toString(), d.getValue() <= 5);
        assertTrue(daily().getTargetTime().isAfter(LocalDateTime.now()));
    }

    @Test
    public void togglingWeekdayWhileEnabledReschedulesAndPersists() throws Exception {
        build(true);
        edt(() -> refs.workIn.enabledCheckBox.doClick());
        edt(() -> controller.initializeFromPersistence());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());

        // 只留週日
        edt(() -> {
            for (int i = 0; i < 5; i++) {
                if (controller.weekdayBoxForTests(i).isSelected()) {
                    controller.weekdayBoxForTests(i).doClick();
                }
            }
            controller.weekdayBoxForTests(6).doClick();
        });
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        assertEquals(DayOfWeek.SUNDAY, daily().getTargetTime().getDayOfWeek());
        assertTrue(daily().getActualTriggerTime().isAfter(LocalDateTime.now()));
        Weekdays saved = Weekdays.load(weekdaysFile());
        assertTrue(saved.isSelected(DayOfWeek.SUNDAY));
        assertFalse(saved.isSelected(DayOfWeek.MONDAY));
        edt(() -> controller.refreshSlotCards());
        assertTrue(refs.workIn.triggerLabel.getText(),
                refs.workIn.triggerLabel.getText().startsWith(daily().getTargetTime().toLocalDate().toString()));

        // 再改成只留週六
        edt(() -> {
            controller.weekdayBoxForTests(6).doClick();
            controller.weekdayBoxForTests(5).doClick();
        });
        assertEquals(DayOfWeek.SATURDAY, daily().getTargetTime().getDayOfWeek());
    }

    @Test
    public void skipDatesAreAlsoSkipped() throws Exception {
        build(true);
        // 只勾今天之後最近的那一天的星期，並把接下來連續三個該星期都設為跳過日期
        LocalDate today = LocalDate.now();
        DayOfWeek pick = today.plusDays(1).getDayOfWeek();
        edt(() -> {
            for (int i = 0; i < 7; i++) {
                boolean want = i == pick.getValue() - 1;
                if (controller.weekdayBoxForTests(i).isSelected() != want) {
                    controller.weekdayBoxForTests(i).doClick();
                }
            }
        });
        List<String> skips = new ArrayList<>();
        LocalDate first = today.plusDays(1);
        skips.add(first.toString());
        skips.add(first.plusWeeks(1).toString());
        config.skipDates = skips;
        configs.saveConfig(config, null);
        edt(() -> controller.loadConfigToUi(config));
        edt(() -> refs.workIn.enabledCheckBox.doClick());
        edt(() -> controller.initializeFromPersistence());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        assertEquals(pick, daily().getTargetTime().getDayOfWeek());
        assertEquals(first.plusWeeks(2), daily().getTargetTime().toLocalDate());
    }

    @Test
    public void allUncheckedShowsHintAndDoesNotSchedule() throws Exception {
        build(true);
        edt(() -> refs.workIn.enabledCheckBox.doClick());
        edt(() -> controller.initializeFromPersistence());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        edt(() -> {
            for (int i = 0; i < 7; i++) {
                if (controller.weekdayBoxForTests(i).isSelected()) {
                    controller.weekdayBoxForTests(i).doClick();
                }
            }
            controller.refreshSlotCards();
        });
        assertTrue(refs.workIn.enabledCheckBox.isSelected());
        assertNotEquals(TaskStatus.SCHEDULED, daily().getStatus());
        assertEquals(SlotController.NO_WEEKDAY_MESSAGE, daily().getResultMessage());
        assertTrue(Weekdays.load(weekdaysFile()).noneSelected());

        // 重新啟動也一樣不會排、不會出錯
        scheduler.shutdown();
        scheduler = new SchedulerService();
        build(true);
        edt(() -> controller.initializeFromPersistence());
        for (int i = 0; i < 7; i++) {
            assertFalse(controller.weekdayBoxForTests(i).isSelected());
        }
        assertTrue(refs.workIn.enabledCheckBox.isSelected());
        assertNotEquals(TaskStatus.SCHEDULED, daily().getStatus());

        // 勾回一天就重新排
        edt(() -> controller.weekdayBoxForTests(2).doClick());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
        assertEquals(DayOfWeek.WEDNESDAY, daily().getTargetTime().getDayOfWeek());
    }

    @Test
    public void savedWeekdaysAreLoadedOnNextStart() throws Exception {
        Files.writeString(weekdaysFile(), "{\"weekdays\":[2,4,6]}");
        build(true);
        assertFalse(controller.weekdayBoxForTests(0).isSelected());
        assertTrue(controller.weekdayBoxForTests(1).isSelected());
        assertFalse(controller.weekdayBoxForTests(2).isSelected());
        assertTrue(controller.weekdayBoxForTests(3).isSelected());
        assertFalse(controller.weekdayBoxForTests(4).isSelected());
        assertTrue(controller.weekdayBoxForTests(5).isSelected());
        edt(() -> refs.workIn.enabledCheckBox.doClick());
        edt(() -> controller.initializeFromPersistence());
        DayOfWeek d = daily().getTargetTime().getDayOfWeek();
        assertTrue(d.toString(), d == DayOfWeek.TUESDAY || d == DayOfWeek.THURSDAY || d == DayOfWeek.SATURDAY);
    }
}
