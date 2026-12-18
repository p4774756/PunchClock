package com.example.plugin.peers;

import com.example.ui.CandyTheme;

import java.awt.Color;

/**
 * 依目前外觀主題選色（BBS 深黑／經典灰底）。
 *
 * <p>不直接用 {@code com.example.ui.UiTheme}：好友與傳檔外掛宣告 API v3，舊版主程式（例如 v4.4.30）
 * 還沒有 UiTheme，外掛一旦參照就會在舊主程式載入失敗（相容性檢查會擋下）。
 * 這裡改看 API v3 就有的 {@link CandyTheme#NIGHT}：深色代表 BBS 深黑主題。
 */
final class PeerThemeColors {

    static final Color BBS_BLUE = new Color(0x00, 0x38, 0xA8);
    static final Color BBS_CYAN = new Color(0x00, 0xD7, 0xD7);
    static final Color BBS_YELLOW = new Color(0xF5, 0xE0, 0x50);
    static final Color BBS_GREEN = new Color(0x4A, 0xDE, 0x80);
    static final Color BBS_EDGE = new Color(0x33, 0x41, 0x55);
    static final Color BBS_FIELD = new Color(0x0D, 0x11, 0x18);
    static final Color BBS_TEXT = new Color(0xF1, 0xF5, 0xF9);
    static final Color BBS_MUTED = new Color(0x94, 0xA3, 0xB8);

    private PeerThemeColors() {
    }

    /** 目前是否為 BBS 深黑主題。 */
    static boolean bbs() {
        Color night = CandyTheme.NIGHT;
        return night.getRed() + night.getGreen() + night.getBlue() < 3 * 0x40;
    }

    /** BBS 深黑用 {@code bbs}，經典灰底用 {@code classic}。 */
    static Color pick(Color bbs, Color classic) {
        return bbs() ? bbs : classic;
    }
}
