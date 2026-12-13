package com.example.plugin.schedule;

import org.junit.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 單次模式小月曆：選日期、切月份、標示今天與已選。 */
public class MiniCalendarPopupTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @Test
    public void startsOnSelectedMonthAndShowsTitle() {
        MiniCalendarPopup cal = new MiniCalendarPopup(LocalDate.of(2027, 2, 9), TODAY, d -> { });
        assertEquals(YearMonth.of(2027, 2), cal.shownMonth());
        assertEquals("2027 年 2 月", cal.titleText());
        assertEquals(28, cal.dayCountForTests());
    }

    @Test
    public void withoutSelectionStartsOnTodayMonth() {
        MiniCalendarPopup cal = new MiniCalendarPopup(null, TODAY, d -> { });
        assertEquals(YearMonth.of(2026, 12), cal.shownMonth());
        assertEquals(31, cal.dayCountForTests());
        assertNull(cal.selectedDate());
    }

    @Test
    public void navigatesAcrossYearBoundaries() {
        MiniCalendarPopup cal = new MiniCalendarPopup(LocalDate.of(2026, 12, 20), TODAY, d -> { });
        cal.nextMonth();
        assertEquals(YearMonth.of(2027, 1), cal.shownMonth());
        assertEquals("2027 年 1 月", cal.titleText());
        cal.prevMonth();
        cal.prevMonth();
        assertEquals(YearMonth.of(2026, 11), cal.shownMonth());
        assertEquals(30, cal.dayCountForTests());
        // 導覽鈕本身也要接得上
        cal.nextButtonForTests().doClick();
        assertEquals(YearMonth.of(2026, 12), cal.shownMonth());
        cal.prevButtonForTests().doClick();
        assertEquals(YearMonth.of(2026, 11), cal.shownMonth());
    }

    @Test
    public void leadingBlanksStartOnSunday() {
        // 2026-12-01 是週二；2027-08-01 是週日
        assertEquals(2, MiniCalendarPopup.leadingBlanks(YearMonth.of(2026, 12)));
        assertEquals(0, MiniCalendarPopup.leadingBlanks(YearMonth.of(2027, 8)));
        assertEquals(6, MiniCalendarPopup.leadingBlanks(YearMonth.of(2027, 5))); // 5/1 週六
    }

    @Test
    public void weekdayHeadersRunSundayToSaturday() {
        assertEquals("日", MiniCalendarPopup.WEEKDAYS[0]);
        assertEquals("六", MiniCalendarPopup.WEEKDAYS[6]);
        assertEquals(7, MiniCalendarPopup.WEEKDAYS.length);
    }

    @Test
    public void marksTodayAndSelected() {
        MiniCalendarPopup cal = new MiniCalendarPopup(LocalDate.of(2026, 12, 25), TODAY, d -> { });
        assertTrue(cal.isTodayMarked(TODAY));
        assertFalse(cal.isSelectedMarked(TODAY));
        assertTrue(cal.isSelectedMarked(LocalDate.of(2026, 12, 25)));
        assertFalse(cal.isTodayMarked(LocalDate.of(2026, 12, 25)));
        cal.nextMonth();
        assertNull("下個月沒有今天", cal.dayButtonForTests(TODAY));
        assertNotNull(cal.dayButtonForTests(LocalDate.of(2027, 1, 1)));
    }

    @Test
    public void clickingADayReportsIsoDateAndCloses() {
        List<LocalDate> picked = new ArrayList<>();
        MiniCalendarPopup cal = new MiniCalendarPopup(LocalDate.of(2026, 12, 14), TODAY, picked::add);
        cal.nextMonth();
        cal.dayButtonForTests(LocalDate.of(2027, 1, 5)).doClick();
        assertEquals(1, picked.size());
        assertEquals("2027-01-05", picked.get(0).toString());
        assertEquals(LocalDate.of(2027, 1, 5), cal.selectedDate());
        assertFalse(cal.isVisible());
    }
}
