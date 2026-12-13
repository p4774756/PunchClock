package com.example.plugin.quote;

import com.example.plugin.ui.StateColors;

import java.awt.Color;

/**
 * 「指標與說明」與上方分頁鈕的配色（#1817）：依目前主題的深淺取一組高對比顏色。
 * BBS 深黑：卡片深灰黑底＋細框、亮字數值、分組標題亮青；選中分頁深藍底＋青框＋亮黃字。
 * 經典灰底：白卡黑字、分組標題深藍；選中分頁深藍底白字。所有文字對自己的底色對比都 ≥ 4.5。
 */
final class QuotePalette {

    /** 深色主題的亮青、亮黃、深藍（與核心 BBS 主題同色，不直接引用新版核心才有的類別）。 */
    static final Color BBS_CYAN = new Color(0x00, 0xD7, 0xD7);
    static final Color BBS_YELLOW = new Color(0xFF, 0xF0, 0x66);
    static final Color BBS_BLUE = new Color(0x00, 0x38, 0xA8);

    final boolean dark;
    final Color pageBg;
    final Color cardBg;
    final Color cardBorder;
    final Color name;
    final Color value;
    final Color muted;
    final Color help;
    final Color header;
    final Color headerRule;
    final Color popupBg;
    final Color popupFg;
    final Color popupBorder;
    final Color tabBg;
    final Color tabFg;
    final Color tabBorder;
    final Color tabSelBg;
    final Color tabSelFg;
    final Color tabSelBorder;
    /** 自選搜尋自動補全下拉清單：底色、細邊框、名稱、代號、市場、訊息列、選取底、選取字。 */
    final Color acBg;
    final Color acBorder;
    final Color acName;
    final Color acCode;
    final Color acMarket;
    final Color acMuted;
    final Color acSelBg;
    final Color acSelFg;

    private QuotePalette(boolean dark, Color page) {
        this.dark = dark;
        this.pageBg = page;
        if (dark) {
            cardBg = new Color(0x16, 0x1D, 0x29);
            cardBorder = new Color(0x3B, 0x4A, 0x60);
            name = new Color(0xCB, 0xD5, 0xE1);
            value = new Color(0xF8, 0xFA, 0xFC);
            muted = new Color(0x94, 0xA3, 0xB8);
            help = new Color(0x7D, 0xD3, 0xFC);
            header = BBS_CYAN;
            headerRule = new Color(0x1F, 0x6F, 0x7A);
            popupBg = new Color(0x1A, 0x22, 0x30);
            popupFg = new Color(0xF1, 0xF5, 0xF9);
            popupBorder = BBS_CYAN;
            tabBg = new Color(0x13, 0x19, 0x23);
            tabFg = new Color(0xCB, 0xD5, 0xE1);
            tabBorder = new Color(0x33, 0x41, 0x55);
            tabSelBg = BBS_BLUE;
            tabSelFg = BBS_YELLOW;
            tabSelBorder = BBS_CYAN;
            acBg = new Color(0x11, 0x18, 0x24);
            acBorder = BBS_CYAN;
            acName = new Color(0xF8, 0xFA, 0xFC);
            acCode = BBS_CYAN;
            acMarket = new Color(0xCB, 0xD5, 0xE1);
            acMuted = new Color(0xCB, 0xD5, 0xE1);
            acSelBg = BBS_BLUE;
            acSelFg = Color.WHITE;
        } else {
            cardBg = Color.WHITE;
            cardBorder = new Color(128, 128, 128);
            name = Color.BLACK;
            value = Color.BLACK;
            muted = new Color(0x55, 0x55, 0x55);
            help = new Color(0x00, 0x00, 0xA0);
            header = new Color(0, 0, 128);
            headerRule = new Color(128, 128, 128);
            popupBg = new Color(0xFF, 0xFF, 0xE1);
            popupFg = Color.BLACK;
            popupBorder = Color.BLACK;
            tabBg = new Color(0xD4, 0xD4, 0xD4);
            tabFg = Color.BLACK;
            tabBorder = new Color(128, 128, 128);
            tabSelBg = new Color(0, 0, 128);
            tabSelFg = Color.WHITE;
            tabSelBorder = Color.BLACK;
            acBg = Color.WHITE;
            acBorder = new Color(128, 128, 128);
            acName = Color.BLACK;
            acCode = new Color(0, 0, 128);
            acMarket = new Color(0x40, 0x40, 0x40);
            acMuted = new Color(0x40, 0x40, 0x40);
            acSelBg = new Color(0, 0, 128);
            acSelFg = Color.WHITE;
        }
    }

    /** 依指定底色判斷深淺（WCAG 相對亮度 &lt; 0.179 算深色，與外掛 API 的 PluginTheme 一致）。 */
    static QuotePalette forBackground(Color page) {
        Color bg = page == null ? Color.WHITE : page;
        return new QuotePalette(StateColors.luminance(bg) < 0.179, bg);
    }

    /** 目前主題（看核心的面板底色：BBS 深黑是深色，經典灰底是淺灰）。 */
    static QuotePalette current() {
        return forBackground(com.example.ui.ClassicBevel.FACE);
    }

    static QuotePalette of(boolean dark) {
        return forBackground(dark ? new Color(0x0D, 0x11, 0x18) : Color.WHITE);
    }
}
