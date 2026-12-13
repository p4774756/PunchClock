package com.example.plugin.schedule;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Rectangle;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 共用設定：ID／瀏覽器／立即執行同一橫列；單次日期旁的小月曆。 */
public class SharedRowAndCalendarTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private SlotOnceLayoutTest.Built build(boolean once) throws Exception {
        SlotOnceLayoutTest layout = new SlotOnceLayoutTest();
        layout.tmp = tmp;
        return layout.build(once);
    }

    private static Rectangle boundsIn(JComponent root, Component c) {
        return SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), root);
    }

    private interface Job {
        void run() throws Exception;
    }

    private static void edt(Job job) throws Exception {
        List<Throwable> failures = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                job.run();
            } catch (Throwable t) {
                failures.add(t);
            }
        });
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.get(0));
        }
    }

    @Test
    public void idBrowserAndRunButtonShareOneRowUnderTargetUrl() throws Exception {
        edt(() -> {
            for (int width : new int[] {960, 520}) {
                SlotOnceLayoutTest.Built b = build(false);
                WindowChrome.renderOffscreen(b.tab, width, 800, ClassicBevel.FACE);
                WindowChrome.renderOffscreen(b.tab, width, 800, ClassicBevel.FACE);
                Rectangle url = boundsIn(b.tab, b.refs.urlCombo);
                Rectangle id = boundsIn(b.tab, b.refs.buttonIdCombo);
                Rectangle browser = boundsIn(b.tab, b.refs.browserCombo);
                Rectangle run = boundsIn(b.tab, b.refs.executeNowButton);
                String where = "寬 " + width;
                assertTrue(where + " ID 在網址下方", id.y >= url.y + url.height);
                assertEquals(where + " ID 與瀏覽器垂直置中對齊",
                        id.y + id.height / 2.0, browser.y + browser.height / 2.0, 3.0);
                assertEquals(where + " ID 與立即執行垂直置中對齊",
                        id.y + id.height / 2.0, run.y + run.height / 2.0, 3.0);
                assertTrue(where + " 由左到右依序", id.x + id.width <= browser.x && browser.x + browser.width <= run.x);
                assertTrue(where + " 不超出面板", run.x + run.width <= b.tab.getWidth());
                assertTrue(where + " 整列只佔一列高度", run.y + run.height - id.y < 60);
                b.scheduler.shutdown();
            }
        });
    }

    @Test
    public void sharedRowSavesVerticalSpace() throws Exception {
        edt(() -> {
            SlotOnceLayoutTest.Built b = build(false);
            WindowChrome.renderOffscreen(b.tab, 600, 800, ClassicBevel.FACE);
            WindowChrome.renderOffscreen(b.tab, 600, 800, ClassicBevel.FACE);
            Rectangle url = boundsIn(b.tab, b.refs.urlCombo);
            Rectangle run = boundsIn(b.tab, b.refs.executeNowButton);
            // 以前網址到立即執行約 150px（ID、瀏覽器、按鈕各佔一列）
            assertTrue("網址到立即執行底部 " + (run.y + run.height - url.y), run.y + run.height - url.y < 110);
            b.scheduler.shutdown();
        });
    }

    @Test
    public void calendarButtonOnlyShowsInOnceMode() throws Exception {
        edt(() -> {
            SlotOnceLayoutTest.Built daily = build(false);
            assertNotNull(daily.controller.calendarButtonForTests());
            assertFalse(daily.controller.calendarButtonForTests().getParent().isVisible());
            SlotOnceLayoutTest.Built once = build(true);
            assertTrue(once.controller.calendarButtonForTests().getParent().isVisible());
            assertTrue(once.controller.calendarButtonForTests().isEnabled());
            daily.scheduler.shutdown();
            once.scheduler.shutdown();
        });
    }

    @Test
    public void pickingADayFillsDateFieldAndKeepsManualTyping() throws Exception {
        edt(() -> {
            SlotOnceLayoutTest.Built b = build(true);
            assertNull(b.controller.calendarPopupForTests());
            b.controller.openCalendar();
            MiniCalendarPopup cal = b.controller.calendarPopupForTests();
            assertNotNull(cal);
            assertEquals(LocalDate.of(2090, 1, 3), cal.selectedDate());
            cal.nextMonth();
            cal.dayButtonForTests(LocalDate.of(2090, 2, 14)).doClick();
            assertEquals("2090-02-14", b.controller.dateFieldForTests().getText());
            // 手動輸入照舊
            b.controller.dateFieldForTests().setText("2090-03-01");
            b.controller.openCalendar();
            assertEquals(LocalDate.of(2090, 3, 1), b.controller.calendarPopupForTests().selectedDate());
            b.scheduler.shutdown();
        });
    }
}
