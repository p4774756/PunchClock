package com.example.plugin.gittools;

import com.example.plugin.ui.StateColors;
import com.example.ui.CandyTheme;
import org.junit.Test;

import java.awt.Color;

import static org.junit.Assert.assertTrue;

/** #1817：深色主題下歷史 hash 欄、選取列、線圖與差異檢視的對比。 */
public class Issue1817Test {

    private static void contrast(String what, Color fg, Color bg, double min) {
        double c = StateColors.contrast(fg, bg);
        assertTrue(what + " 對比 " + c, c >= min);
    }

    @Test
    public void hashColumnReadableOnDarkAndSelectedRows() {
        Color darkRow = new Color(0x0D, 0x11, 0x18);
        Color darkAlt = new Color(0x12, 0x18, 0x22);
        Color sel = new Color(0x00, 0x38, 0xA8);
        contrast("深色一般列 hash", GitHistoryPanel.hashForeground(false, darkRow), darkRow, 7);
        contrast("深色斑馬列 hash", GitHistoryPanel.hashForeground(false, darkAlt), darkAlt, 7);
        contrast("選取列 hash", GitHistoryPanel.hashForeground(true, sel), sel, 4.5);
        contrast("選取列文字", GitHistoryPanel.textForeground(true, sel), sel, 4.5);
        contrast("淺色一般列 hash", GitHistoryPanel.hashForeground(false, Color.WHITE), Color.WHITE, 4.5);
        contrast("目前主題選取列 hash", GitHistoryPanel.hashForeground(true, CandyTheme.ROW_SELECT), CandyTheme.ROW_SELECT, 4.5);
        assertTrue("深色列 hash 是亮青不是深藍", StateColors.luminance(GitHistoryPanel.hashForeground(false, darkRow)) > 0.4);
        for (int i = 0; i < GitHistoryPanel.LANE_COLORS.length; i++) {
            contrast("線圖 " + i, GitHistoryPanel.laneColor(i, darkRow), darkRow, 3);
            contrast("線圖選取 " + i, GitHistoryPanel.laneColor(i, sel), sel, 3);
        }
    }

    @Test
    public void diffPaletteDarkAndLight() {
        for (boolean dark : new boolean[] {true, false}) {
            DiffView.Palette p = DiffView.Palette.of(dark);
            String t = dark ? "深色 " : "淺色 ";
            contrast(t + "行號", p.gutterFg, p.gutterBg, 4.5);
            contrast(t + "新增行", p.text, p.addBg, 4.5);
            contrast(t + "刪除行", p.text, p.delBg, 4.5);
            contrast(t + "@@", p.hunkFg, p.hunkBg, 4.5);
            if (dark) {
                assertTrue("深色行號槽不是白底", StateColors.luminance(p.gutterBg) < 0.05);
                assertTrue("深色新增／刪除行是深底", StateColors.luminance(p.addBg) < 0.05 && StateColors.luminance(p.delBg) < 0.05);
                assertTrue("新增行帶綠", p.addBg.getGreen() > p.addBg.getRed());
                assertTrue("刪除行帶紅", p.delBg.getRed() > p.delBg.getGreen());
            }
        }
        assertTrue("BBS 預設主題下用深色差異配色", DiffView.DARK);
    }
}
