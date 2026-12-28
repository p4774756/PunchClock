package com.example.plugin.schedule;

import com.example.plugin.host.HeartbeatPort;
import com.example.service.CheckInHistoryService;
import com.example.service.ConfigPersistenceService;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.SchedulerService;
import com.example.service.TaskPersistenceService;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 跳過日期的台灣國定假日：內建資料、匯入按鈕、預設帶入與尊重使用者清除。 */
public class TaiwanNationalHolidaysTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static List<String> iso(List<LocalDate> dates) {
        List<String> out = new ArrayList<>();
        for (LocalDate d : dates) {
            out.add(d.toString());
        }
        return out;
    }

    /** 用系統時鐘建立控制器（版面測試用的是 2090 年的固定時鐘）。 */
    private SlotOnceLayoutTest.Built buildSystemClock() throws Exception {
        Path dir = tmp.newFolder().toPath();
        lastDir = dir;
        return buildSystemClockIn(dir);
    }

    private SlotOnceLayoutTest.Built buildSystemClockIn(Path dir) throws Exception {
        SlotOnceLayoutTest.Built b = new SlotOnceLayoutTest.Built();
        b.refs = new PanelFactory.SlotPanelRefs();
        PanelFactory.CheckInHistoryRefs historyRefs = new PanelFactory.CheckInHistoryRefs();
        PanelFactory.createSlotPanel(b.refs,
                UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
        b.scheduler = new SchedulerService();
        b.controller = new SlotController(null, b.refs, historyRefs, b.scheduler, HeartbeatPort.NONE,
                new TaskPersistenceService(dir.resolve("tasks.json")),
                new CheckInHistoryService(dir.resolve("history.json")),
                new ConfigPersistenceService(dir.resolve("config.json")),
                line -> { }, () -> { }, dir.resolve(SlotOnce.FILE_NAME), Clock.systemDefaultZone());
        b.controller.bindUi();
        CloudConfig config = new CloudConfig();
        config.targetUrl = "https://www.msn.com/zh-tw";
        config.buttonId = "finance";
        b.controller.loadConfigToUi(config);
        return b;
    }

    private Path lastDir;

    private boolean flagDone() throws Exception {
        Path f = lastDir.resolve(SlotController.HOLIDAY_PREFILL_FILE);
        return Files.exists(f) && Files.readString(f).contains("\"done\":true");
    }

    private SlotOnceLayoutTest.Built onEdtBuild() throws Exception {
        SlotOnceLayoutTest.Built[] holder = new SlotOnceLayoutTest.Built[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                holder[0] = buildSystemClock();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        return holder[0];
    }

    @Test
    public void datasetMatchesOfficialWeekdayHolidays() {
        List<String> expected2026 = List.of(
                "2026-01-01", "2026-02-16", "2026-02-17", "2026-02-18", "2026-02-19", "2026-02-20",
                "2026-02-27", "2026-04-03", "2026-04-06", "2026-05-01", "2026-06-19", "2026-09-25",
                "2026-09-28", "2026-10-09", "2026-10-26", "2026-12-25");
        List<String> expected2027 = List.of(
                "2027-01-01", "2027-02-04", "2027-02-05", "2027-02-08", "2027-02-09", "2027-02-10",
                "2027-03-01", "2027-04-05", "2027-04-06", "2027-04-30", "2027-06-09", "2027-09-15",
                "2027-09-28", "2027-10-11", "2027-10-25", "2027-12-24", "2027-12-31");
        List<String> all = iso(TaiwanNationalHolidays.all());
        List<String> expected = new ArrayList<>(expected2026);
        expected.addAll(expected2027);
        assertEquals(expected, all);
        assertTrue("只收平日", TaiwanNationalHolidays.allOnWeekdays());
        for (LocalDate d : TaiwanNationalHolidays.all()) {
            assertFalse(d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY);
            assertNotNull(TaiwanNationalHolidays.nameOf(d));
            assertFalse(TaiwanNationalHolidays.nameOf(d).isBlank());
        }
        assertEquals("開國紀念日", TaiwanNationalHolidays.nameOf(LocalDate.of(2027, 1, 1)));
        assertEquals("小年夜", TaiwanNationalHolidays.nameOf(LocalDate.of(2027, 2, 4)));
        assertNull(TaiwanNationalHolidays.nameOf(LocalDate.of(2027, 1, 4)));
    }

    @Test
    public void upcomingFiltersPastDatesAndMergeDeduplicates() {
        LocalDate today = LocalDate.of(2026, 12, 28);
        List<String> up = iso(TaiwanNationalHolidays.upcoming(today));
        assertEquals(17, up.size());
        assertEquals("2027-01-01", up.get(0));
        assertEquals("2027-12-31", up.get(up.size() - 1));
        assertTrue(iso(TaiwanNationalHolidays.upcoming(LocalDate.of(2026, 12, 25))).contains("2026-12-25"));
        assertFalse(iso(TaiwanNationalHolidays.upcoming(LocalDate.of(2026, 12, 26))).contains("2026-12-25"));
        assertTrue(TaiwanNationalHolidays.upcoming(LocalDate.of(2028, 1, 1)).isEmpty());

        List<LocalDate> existing = List.of(
                LocalDate.of(2027, 1, 1), LocalDate.of(2027, 3, 15), LocalDate.of(2026, 12, 30));
        List<LocalDate> merged = TaiwanNationalHolidays.mergeUpcoming(existing, today);
        assertEquals(19, merged.size());
        assertTrue(merged.contains(LocalDate.of(2027, 3, 15)));
        assertTrue(merged.contains(LocalDate.of(2026, 12, 30)));
        List<LocalDate> sorted = new ArrayList<>(merged);
        sorted.sort(LocalDate::compareTo);
        assertEquals(sorted, merged);
        assertEquals(merged, TaiwanNationalHolidays.mergeUpcoming(merged, today));

        assertEquals("2027-01-01（週五）開國紀念日", SkipDatesDialog.labelFor(LocalDate.of(2027, 1, 1)));
        assertEquals("2027-03-15（週一）", SkipDatesDialog.labelFor(LocalDate.of(2027, 3, 15)));
    }

    @Test
    public void dialogImportAddsUpcomingHolidaysOnceAndShowsNames() throws Exception {
        Assume.assumeFalse("對話框需要視窗環境（xvfb）", GraphicsEnvironment.isHeadless());
        LocalDate today = LocalDate.of(2026, 12, 28);
        SkipDatesDialog[] holder = new SkipDatesDialog[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new SkipDatesDialog(
                null, List.of(LocalDate.of(2027, 3, 15), LocalDate.of(2027, 2, 4)), today));
        SkipDatesDialog dialog = holder[0];
        try {
            assertEquals("匯入國定假日", dialog.importButtonForTests().getText());
            int[] added = new int[1];
            SwingUtilities.invokeAndWait(() -> added[0] = dialog.importHolidays());
            assertEquals(17, added[0]);
            List<LocalDate> dates = dialog.datesForTests();
            assertEquals(18, dates.size());
            assertTrue(dates.contains(LocalDate.of(2027, 3, 15)));
            List<LocalDate> sorted = new ArrayList<>(dates);
            sorted.sort(LocalDate::compareTo);
            assertEquals(sorted, dates);
            assertEquals("已加入 17 個台灣國定假日。", dialog.statusForTests());

            SwingUtilities.invokeAndWait(() -> added[0] = dialog.importHolidays());
            assertEquals(0, added[0]);
            assertEquals("今天以後的台灣國定假日都已在清單中。", dialog.statusForTests());
            assertEquals(18, dialog.datesForTests().size());
        } finally {
            dialog.dispose();
        }
    }

    @Test
    public void dialogImportAfterDatasetEndsReportsNothing() throws Exception {
        Assume.assumeFalse("對話框需要視窗環境（xvfb）", GraphicsEnvironment.isHeadless());
        SkipDatesDialog[] holder = new SkipDatesDialog[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new SkipDatesDialog(null, List.of(), LocalDate.of(2028, 1, 3)));
        try {
            assertEquals(0, holder[0].importHolidays());
            assertEquals("目前沒有可匯入的台灣國定假日。", holder[0].statusForTests());
        } finally {
            holder[0].dispose();
        }
    }

    @Test
    public void firstUsePrefillsUpcomingHolidaysOnlyOnce() throws Exception {
        SlotOnceLayoutTest.Built b = onEdtBuild();
        SlotController controller = b.controller;
        CloudConfig config = controller.getConfig();
        assertTrue(config.skipDates.isEmpty());
        assertFalse(flagDone());

        boolean[] filled = new boolean[1];
        SwingUtilities.invokeAndWait(() -> filled[0] = controller.prefillHolidaySkipDates());
        assertTrue(filled[0]);
        assertTrue(flagDone());
        assertEquals(iso(TaiwanNationalHolidays.upcoming(LocalDate.now())), config.skipDates);
        assertFalse(config.skipDates.isEmpty());
        SwingUtilities.invokeAndWait(() -> { });
        assertTrue(b.refs.skipDatesButton.getText(), b.refs.skipDatesButton.getText().startsWith("跳過日期（"));

        // 使用者清除全部並確認：之後不再自動帶入
        config.skipDates = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> filled[0] = controller.prefillHolidaySkipDates());
        assertFalse(filled[0]);
        assertTrue(config.skipDates.isEmpty());

        // 記號存在主程式設定檔旁的 schedule-skip-holidays.json，重新啟動（新的控制器）後仍然記得
        assertTrue(flagDone());
        Path dir = lastDir;
        SlotOnceLayoutTest.Built[] again = new SlotOnceLayoutTest.Built[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                again[0] = buildSystemClockIn(dir);
                again[0].controller.initializeFromPersistence();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        assertTrue(again[0].controller.getConfig().skipDates.isEmpty());
    }

    @Test
    public void existingSkipDatesAreNotReplacedByPrefill() throws Exception {
        SlotOnceLayoutTest.Built b = onEdtBuild();
        CloudConfig config = b.controller.getConfig();
        String custom = LocalDate.now().plusDays(3).toString();
        config.skipDates = new ArrayList<>(List.of(custom));
        boolean[] filled = new boolean[1];
        SwingUtilities.invokeAndWait(() -> filled[0] = b.controller.prefillHolidaySkipDates());
        assertFalse(filled[0]);
        assertEquals(List.of(custom), config.skipDates);
        assertTrue(flagDone());
    }

    @Test
    public void initializeFromPersistencePrefillsWhenEmpty() throws Exception {
        SlotOnceLayoutTest.Built b = onEdtBuild();
        SwingUtilities.invokeAndWait(() -> b.controller.initializeFromPersistence());
        CloudConfig config = b.controller.getConfig();
        assertTrue(flagDone());
        assertEquals(iso(TaiwanNationalHolidays.upcoming(LocalDate.now())), config.skipDates);
    }
}
