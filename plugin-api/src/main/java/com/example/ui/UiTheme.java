package com.example.ui;

import java.awt.Color;
import java.util.Locale;

/**
 * 桌面端外觀主題（#1809）：預設「BBS 深黑」，也可在「設定 → 外觀」切回「經典灰底」。
 *
 * <p>{@link CandyTheme}、{@link ClassicBevel} 的顏色常數在類別載入時依這裡選定的主題決定，
 * 所以主題在程式啟動、建立任何視窗之前選好（{@link #select}），之後切換要重新啟動才套用。
 * 第一次讀取主題後就鎖定；沒人選過時看系統屬性 {@code syshelper.theme}（bbs／classic），再不然用 BBS 深黑。
 */
public final class UiTheme {

    /** 系統屬性：強制指定主題（測試或除錯用）。 */
    public static final String PROPERTY = "syshelper.theme";

    /** 可選的外觀主題。 */
    public enum Mode {
        BBS("bbs", "BBS 深黑"),
        CLASSIC("classic", "經典灰底");

        private final String id;
        private final String label;

        Mode(String id, String label) {
            this.id = id;
            this.label = label;
        }

        /** 存進設定檔的代號。 */
        public String id() {
            return id;
        }

        /** 畫面上的名稱。 */
        public String label() {
            return label;
        }

        /** 預設主題。 */
        public static Mode defaultMode() {
            return BBS;
        }

        /** 依代號（或名稱）找主題；認不得就回預設（BBS 深黑）。 */
        public static Mode fromId(String value) {
            if (value != null) {
                String v = value.trim().toLowerCase(Locale.ROOT);
                for (Mode m : values()) {
                    if (m.id.equals(v) || m.label.equals(value.trim())) {
                        return m;
                    }
                }
            }
            return defaultMode();
        }
    }

    /** BBS 深黑的 ANSI 強調色（經典灰底下也有對應的可讀色）。 */
    public static final Color BBS_CANVAS = new Color(0x0A, 0x0D, 0x12);
    public static final Color BBS_SURFACE = new Color(0x0F, 0x14, 0x1C);
    public static final Color BBS_FIELD = new Color(0x0D, 0x11, 0x18);
    public static final Color BBS_EDGE = new Color(0x33, 0x41, 0x55);
    public static final Color BBS_GRID = new Color(0x2D, 0x37, 0x48);
    public static final Color BBS_BLUE = new Color(0x00, 0x38, 0xA8);
    public static final Color BBS_CYAN = new Color(0x00, 0xD7, 0xD7);
    public static final Color BBS_YELLOW = new Color(0xF5, 0xE0, 0x50);
    public static final Color BBS_BRIGHT_YELLOW = new Color(0xFF, 0xF0, 0x66);
    public static final Color BBS_GREEN = new Color(0x4A, 0xDE, 0x80);
    public static final Color BBS_AMBER = new Color(0xD9, 0x77, 0x06);
    public static final Color BBS_TEXT = new Color(0xF1, 0xF5, 0xF9);
    public static final Color BBS_MUTED = new Color(0x94, 0xA3, 0xB8);

    private static volatile Mode selected;
    private static volatile boolean locked;

    private UiTheme() {
    }

    /**
     * 選定主題；只在第一次讀取主題（{@link #current()}）之前有效。
     *
     * @return 是否生效（已鎖定時回 false，畫面維持啟動時的主題）
     */
    public static synchronized boolean select(Mode mode) {
        if (locked || mode == null) {
            return false;
        }
        selected = mode;
        return true;
    }

    /** 目前生效的主題；第一次呼叫後鎖定。 */
    public static Mode current() {
        Mode m = selected;
        if (m != null && locked) {
            return m;
        }
        synchronized (UiTheme.class) {
            if (selected == null) {
                String forced = System.getProperty(PROPERTY);
                selected = forced == null || forced.isBlank() ? Mode.defaultMode() : Mode.fromId(forced);
            }
            locked = true;
            return selected;
        }
    }

    /** 是否 BBS 深黑（平面細框、深底亮字）。 */
    public static boolean bbs() {
        return current() == Mode.BBS;
    }

    /** 依主題選色：BBS 深黑用 {@code bbs}，經典灰底用 {@code classic}。 */
    public static Color pick(Color bbs, Color classic) {
        return bbs() ? bbs : classic;
    }

    /** 標題、作用中分頁等強調文字（BBS：亮黃；經典：白）。 */
    public static Color accentTitle() {
        return pick(BBS_YELLOW, Color.WHITE);
    }

    /** 區段標題、已安裝等次強調文字（BBS：青；經典：深藍）。 */
    public static Color accentInfo() {
        return pick(BBS_CYAN, new Color(0, 0, 128));
    }

    /** 成功／已連線（BBS：亮綠；經典：深綠）。 */
    public static Color accentOk() {
        return pick(BBS_GREEN, new Color(0x1B, 0x6B, 0x2A));
    }

    /** 停用、警告（BBS：琥珀；經典：深橘）。 */
    public static Color accentWarn() {
        return pick(BBS_AMBER, new Color(150, 80, 0));
    }
}
