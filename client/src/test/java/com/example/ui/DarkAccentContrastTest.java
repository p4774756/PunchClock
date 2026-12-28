package com.example.ui;

import org.junit.Test;

import java.awt.Color;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 「共用設定」標題右側「點擊折疊收起」與下拉箭頭在 BBS 深黑主題下原本是深藍 #0038A8，
 * 配近黑底只有約 1.9:1；改亮後兩種主題都要 ≥ 4.5:1，經典灰底維持原本深藍。
 */
public class DarkAccentContrastTest {

    private static double lum(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(Color a, Color b) {
        double la = lum(a);
        double lb = lum(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static final Color CLASSIC_FACE = new Color(192, 192, 192);
    private static final Color NAVY = new Color(0, 0, 128);

    @Test
    public void oldDarkBlueFailsOnDarkBackground() {
        assertTrue(contrast(UiTheme.BBS_BLUE, UiTheme.BBS_SURFACE) < 4.5);
        assertTrue(contrast(UiTheme.BBS_BLUE, UiTheme.BBS_FIELD) < 4.5);
    }

    @Test
    public void collapseHintHasContrastInBothThemes() {
        for (boolean bbs : new boolean[] {true, false}) {
            Color header = bbs ? UiTheme.BBS_SURFACE : CLASSIC_FACE;
            Color hot = bbs ? new Color(0x1A, 0x22, 0x30) : new Color(0xD4, 0xD4, 0xD4);
            Color fg = PanelFactory.collapseHintColor(bbs);
            assertTrue("bbs=" + bbs + " header ratio=" + contrast(fg, header), contrast(fg, header) >= 4.5);
            assertTrue("bbs=" + bbs + " hover ratio=" + contrast(fg, hot), contrast(fg, hot) >= 4.5);
        }
        assertEquals(UiTheme.BBS_CYAN, PanelFactory.collapseHintColor(true));
        assertEquals(NAVY, PanelFactory.collapseHintColor(false));
    }

    @Test
    public void comboArrowHasContrastInBothThemes() {
        for (boolean bbs : new boolean[] {true, false}) {
            Color field = bbs ? UiTheme.BBS_FIELD : Color.WHITE;
            for (float hover : new float[] {0f, 1f}) {
                Color fg = CandyComboBox.arrowColor(bbs, hover);
                assertTrue("bbs=" + bbs + " hover=" + hover + " ratio=" + contrast(fg, field),
                        contrast(fg, field) >= 4.5);
            }
        }
        assertEquals(UiTheme.BBS_CYAN, CandyComboBox.arrowColor(true, 0f));
        // 經典灰底沿用原本的 LAVENDER／PINK_HI（這兩個常數跟著執行中的主題走，所以直接比對原本的算式）。
        assertEquals(CandyTheme.mix(CandyTheme.LAVENDER, CandyTheme.PINK_HI, 0f), CandyComboBox.arrowColor(false, 0f));
        assertEquals(CandyTheme.PINK_HI, CandyComboBox.arrowColor(false, 1f));
    }
}
