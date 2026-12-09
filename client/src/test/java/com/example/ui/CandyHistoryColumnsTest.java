package com.example.ui;

import com.example.model.CheckInHistoryEntry;
import com.example.model.TaskStatus;
import org.junit.Test;

import javax.swing.DefaultListModel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.time.LocalDateTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CandyHistoryColumnsTest {

    private static final String SEP = CheckInHistoryEntry.DISPLAY_SEPARATOR;

    private static String line(String status, String result, String technical) {
        return String.join(SEP, "2026-12-06 08:30:02", "每日工作", status, "手動", result, technical);
    }

    @Test
    public void widthsNeverExceedTheViewportAndShrinkTogetherWhenNarrow() {
        for (int total = 120; total <= 900; total += 20) {
            int[] w = CandyHistoryColumns.widths(total);
            int sum = 0;
            for (int v : w) {
                assertTrue("column width must not be negative", v >= 0);
                sum += v;
            }
            assertTrue("total " + total + " sum " + sum, sum + 8 * 2 + 6 * 3 <= total);
        }
        // 預設視窗寬度（約 340）內的表格寬度，四欄都還有字可看
        int[] atDefault = CandyHistoryColumns.widths(320);
        for (int v : atDefault) {
            assertTrue(v >= 40);
        }
    }

    @Test
    public void shortTimeDropsYearAndSeconds() {
        assertEquals("12-06 08:30", CandyHistoryColumns.shortTime("2026-12-06 08:30:02"));
        assertEquals("not a time", CandyHistoryColumns.shortTime("not a time"));
    }

    @Test
    public void detailIsOneItemPerLineAndTechnicalDetailComesLast() {
        String text = CandyHistoryColumns.plainDetail(line("失敗", "找不到 Microsoft Edge", "Error { raw }"));
        String[] lines = text.split("\n");
        assertEquals("時間：2026-12-06 08:30:02", lines[0]);
        assertEquals("名稱：每日工作", lines[1]);
        assertEquals("狀態：失敗", lines[2]);
        assertEquals("來源：手動", lines[3]);
        assertEquals("結果：找不到 Microsoft Edge", lines[4]);
        assertEquals("技術細節：", lines[5]);
        assertEquals("Error { raw }", lines[6]);
        assertFalse(CandyHistoryColumns.plainDetail(line("成功", "ok", "")).contains("技術細節"));
    }

    @Test
    public void clickingARowShowsDetailAndRightClickCopiesTheResult() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultListModel<String> model = new DefaultListModel<>();
            model.addElement(line("失敗", "connection reset by peer", "raw"));
            CandyHistoryColumns.View view = new CandyHistoryColumns.View(model);
            JPanel holder = CandyHistoryColumns.wrapWithDetail(view, UiFonts.chineseBold(13));
            holder.setSize(320, 200);
            assertFalse(view.detailPane().isVisible());
            view.setSize(320, CandyHistoryColumns.ROW_HEIGHT);
            view.setSelectedIndex(0);
            assertTrue(view.detailPane().isVisible());
            assertTrue(view.detailPane().getText().contains("結果：connection reset by peer"));
            assertTrue(view.detailPane().getText().contains("raw"));
            assertFalse(view.detailPane().isEditable());
            assertEquals("複製結果", ((javax.swing.JMenuItem) view.rowMenu().getComponent(0)).getText());
            assertEquals("connection reset by peer\nraw", CandyHistoryColumns.resultForCopy(view.selectedLine()));
            // 清單重新整理（清空再加入）後，詳細資料收起來
            model.clear();
            assertFalse(view.detailPane().isVisible());
        });
    }

    @Test
    public void selectedRowIsNavyAndStatusColorsAreReadableOnWhite() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultListModel<String> model = new DefaultListModel<>();
            model.addElement(line("失敗", "x", ""));
            model.addElement(line("成功", "y", ""));
            CandyHistoryColumns.View view = new CandyHistoryColumns.View(model);
            view.setFont(UiFonts.chinesePlain(13));
            view.setSize(320, CandyHistoryColumns.ROW_HEIGHT * 2);
            view.setSelectedIndex(0);
            assertEquals(java.awt.Color.WHITE, view.getSelectionForeground());
            assertTrue(contrast(CandyHistoryColumns.STATUS_OK, java.awt.Color.WHITE) >= 4.5);
            assertTrue(contrast(CandyHistoryColumns.STATUS_FAIL, java.awt.Color.WHITE) >= 4.5);
            assertTrue(contrast(CandyHistoryColumns.STATUS_OK, CandyHistoryColumns.ROW_ODD) >= 4.5);
            assertTrue(contrast(CandyHistoryColumns.STATUS_FAIL, CandyHistoryColumns.ROW_ODD) >= 4.5);
            assertTrue(contrast(java.awt.Color.WHITE, CandyTheme.ROW_SELECT) >= 7);
            // 實際畫一次不會丟例外，且選取列底色是深藍
            BufferedImage image = new BufferedImage(320, CandyHistoryColumns.ROW_HEIGHT * 2, BufferedImage.TYPE_INT_RGB);
            view.paint(image.createGraphics());
            assertEquals(CandyTheme.ROW_SELECT.getRGB(), image.getRGB(2, 4));
        });
    }

    @Test
    public void statusColoursStayReadableOnSelectedHoverAndStripedRows() {
        java.awt.Color[] fills = {java.awt.Color.WHITE, CandyHistoryColumns.ROW_ODD, CandyHistoryColumns.ROW_HOVER,
                CandyTheme.ROW_SELECT};
        for (java.awt.Color fill : fills) {
            for (String status : new String[] {"成功", "失敗", "略過"}) {
                java.awt.Color fg = CandyHistoryColumns.statusTextColor(status, fill);
                assertTrue(status + " on " + fill + " = " + contrast(fg, fill), contrast(fg, fill) >= 4.5);
            }
        }
        // 選取（深藍底）時成功仍偏綠、失敗仍偏紅，不是一律變白
        java.awt.Color ok = CandyHistoryColumns.statusTextColor("成功", CandyTheme.ROW_SELECT);
        java.awt.Color bad = CandyHistoryColumns.statusTextColor("失敗", CandyTheme.ROW_SELECT);
        assertTrue(ok.getGreen() > ok.getRed() && ok.getGreen() > ok.getBlue());
        assertTrue(bad.getRed() > bad.getGreen() && bad.getRed() > bad.getBlue());
        assertEquals(CandyHistoryColumns.STATUS_OK, CandyHistoryColumns.statusTextColor("成功", java.awt.Color.WHITE));
    }

    @Test
    public void entryDisplayDropsDuplicatedStatusWords() {
        CheckInHistoryEntry old = new CheckInHistoryEntry(
                LocalDateTime.of(2026, 12, 6, 8, 30, 2), "每日工作", TaskStatus.FAILED,
                "[失敗] 執行失敗：逾時 (觸發: 08:30:02, 耗時: 1.0秒)", false);
        String[] columns = CandyHistoryColumns.split(old.toDisplayLine());
        assertEquals("失敗", columns[2]);
        assertEquals("定時", columns[3]);
        assertEquals("逾時 (觸發: 08:30:02, 耗時: 1.0秒)", columns[4]);
        CheckInHistoryEntry bare = new CheckInHistoryEntry(
                LocalDateTime.of(2026, 12, 6, 8, 30, 2), "每日工作", TaskStatus.FAILED,
                "[失敗] 執行失敗 (觸發: 08:30:02, 耗時: 1.0秒)", false);
        assertEquals("(觸發: 08:30:02, 耗時: 1.0秒)", CandyHistoryColumns.split(bare.toDisplayLine())[4]);
    }

    private static double contrast(java.awt.Color a, java.awt.Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(java.awt.Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }
}
