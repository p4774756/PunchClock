package com.example.plugin.schedule;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Rectangle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1917 單次模式日期旁的「今天」按鈕。固定時鐘：2090-01-01 09:00。 */
public class TodayButtonTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private SlotOnceLayoutTest.Built build(boolean once) throws Exception {
        SlotOnceLayoutTest layout = new SlotOnceLayoutTest();
        layout.tmp = tmp;
        return layout.build(once);
    }

    private interface Job {
        void run() throws Exception;
    }

    private static void edt(Job job) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                job.run();
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void todayButtonOnlyShowsInOnceMode() throws Exception {
        edt(() -> {
            SlotOnceLayoutTest.Built daily = build(false);
            JButton today = daily.controller.todayButtonForTests();
            assertNotNull(today);
            assertEquals("今天", today.getText());
            assertFalse("每日模式不顯示日期那一組", today.getParent().isVisible());
            daily.controller.modeComboForTests().setSelectedIndex(1);
            assertTrue("切到單次後顯示", today.getParent().isVisible());
            daily.controller.modeComboForTests().setSelectedIndex(0);
            assertFalse("切回每日又隱藏", today.getParent().isVisible());

            SlotOnceLayoutTest.Built once = build(true);
            assertTrue(once.controller.todayButtonForTests().getParent().isVisible());
            assertTrue(once.controller.todayButtonForTests().isEnabled());
            daily.scheduler.shutdown();
            once.scheduler.shutdown();
        });
    }

    @Test
    public void clickingTodaySetsDateToToday() throws Exception {
        edt(() -> {
            SlotOnceLayoutTest.Built b = build(true);
            assertEquals("2090-01-03", b.controller.dateFieldForTests().getText());
            b.controller.openCalendar();
            b.controller.todayButtonForTests().doClick();
            assertEquals("2090-01-01", b.controller.dateFieldForTests().getText());
            assertFalse("按今天後月曆關掉",
                    b.controller.calendarPopupForTests() != null && b.controller.calendarPopupForTests().isVisible());
            // 存成手動指定的日期，切回每日再切回單次仍保留今天
            b.controller.modeComboForTests().setSelectedIndex(0);
            b.controller.modeComboForTests().setSelectedIndex(1);
            assertEquals("2090-01-01", b.controller.dateFieldForTests().getText());
            b.scheduler.shutdown();
        });
    }

    @Test
    public void todayButtonIsDisabledWhileEnabled() throws Exception {
        edt(() -> {
            SlotOnceLayoutTest.Built b = build(true);
            b.refs.workIn.enabledCheckBox.doClick();
            assertFalse(b.controller.dateFieldForTests().isEnabled());
            assertFalse(b.controller.todayButtonForTests().isEnabled());
            b.refs.workIn.enabledCheckBox.doClick();
            b.scheduler.shutdown();
        });
    }

    @Test
    public void todayButtonSitsRightOfCalendarAndFitsAtNarrowWidth() throws Exception {
        edt(() -> {
            for (int width : new int[] {960, 520}) {
                SlotOnceLayoutTest.Built b = build(true);
                WindowChrome.renderOffscreen(b.tab, width, 800, ClassicBevel.FACE);
                WindowChrome.renderOffscreen(b.tab, width, 800, ClassicBevel.FACE);
                Component cal = b.controller.calendarButtonForTests();
                Component today = b.controller.todayButtonForTests();
                Rectangle c = SwingUtilities.convertRectangle(cal.getParent(), cal.getBounds(), b.tab);
                Rectangle t = SwingUtilities.convertRectangle(today.getParent(), today.getBounds(), b.tab);
                String where = "寬 " + width;
                assertTrue(where + " 今天在月曆鈕右邊", t.x >= c.x + c.width);
                assertEquals(where + " 垂直置中對齊", c.y + c.height / 2.0, t.y + t.height / 2.0, 3.0);
                assertTrue(where + " 不超出面板", t.x + t.width <= b.tab.getWidth());
                assertTrue(where + " 文字放得下", today.getWidth() >= today.getPreferredSize().width
                        || today.getWidth() >= 48);
                b.scheduler.shutdown();
            }
        });
    }
}
