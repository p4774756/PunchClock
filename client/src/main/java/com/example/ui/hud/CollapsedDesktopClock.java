package com.example.ui.hud;

import com.example.ui.ClassicBevel;
import com.example.ui.UiFonts;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.Calendar;

/**
 * 收合視窗：B 版方塊 Win98 外框＋經典米白面指針桌鐘（#1207）。
 * #1240 辦公室低調化：標題列只剩「▶ 心跳燈 當天日期 釘選鈕」，沒有角色圖、品牌字樣與底部狀態列；
 * 狀態摘要改走 hover tooltip（純文字，已清掉 HTML 標籤）。
 * 只負責繪製與點擊熱區，不含視窗／計時器生命週期。
 * 繪製依目前寬高相對 {@link ShellDimensions#MINI_WIDTH}×{@link ShellDimensions#MINI_HEIGHT} 等比例縮放。
 */
public final class CollapsedDesktopClock {

    public static final Color FRAME_FACE = new Color(0xC0C0C0);
    public static final Color TITLE_NAVY = new Color(0x1A2248);
    public static final Color TITLE_NAVY_HI = new Color(0x243056);
    public static final Color CREAM = new Color(0xFAF8F0);
    public static final Color CREAM_INNER = new Color(0xF8F6EE);
    public static final Color RIM_OUTER = new Color(0x141414);
    public static final Color RIM_RING = new Color(0x5A5A5A);
    public static final Color SECOND_RED = new Color(0xD11F2A);
    public static final Color DOT_ONLINE = new Color(0x5AD882);
    /** 心跳異常／離線：橘紅。 */
    public static final Color DOT_ERROR = new Color(0xFF6A3D);
    /** 連線中：柔和琥珀。 */
    public static final Color DOT_CONNECTING = new Color(0xE9C46A);
    /** 雲端未啟用：中性灰。 */
    public static final Color DOT_DISABLED = new Color(0x9A9A9A);
    public static final Color PIN_FACE = new Color(0xD4D0C8);
    public static final Color PIN_FACE_ON = new Color(0xE8D9A8);

    /** 預設尺寸（268×300）下的外框／標題度量；實際繪製請用 {@link Metrics#of(int, int)}。 */
    public static final int FRAME = 3;
    public static final int TITLE_HEIGHT = 40;
    public static final int PIN_SIZE = 22;
    public static final int PIN_MARGIN = 6;
    private static final int TITLE_PAD = 8;
    private static final int EXPAND_GLYPH = 12;
    private static final int DOT_SIZE = 10;
    private static final int CLOCK_PAD = 8;
    private static final int TITLE_FONT = 13;

    private CollapsedDesktopClock() {
    }

    /** 依視窗寬高等比例縮放後的標題列／錶面度量。預設 268×300 時與歷史常數相同。 */
    public static final class Metrics {
        public final float scale;
        public final int frame;
        public final int titleHeight;
        public final int pinSize;
        public final int pinMargin;
        public final int titlePad;
        public final int expandGlyph;
        public final int dotSize;
        public final int clockPad;
        public final int titleFont;

        private Metrics(
                float scale,
                int frame,
                int titleHeight,
                int pinSize,
                int pinMargin,
                int titlePad,
                int expandGlyph,
                int dotSize,
                int clockPad,
                int titleFont) {
            this.scale = scale;
            this.frame = frame;
            this.titleHeight = titleHeight;
            this.pinSize = pinSize;
            this.pinMargin = pinMargin;
            this.titlePad = titlePad;
            this.expandGlyph = expandGlyph;
            this.dotSize = dotSize;
            this.clockPad = clockPad;
            this.titleFont = titleFont;
        }

        public static Metrics of(int width, int height) {
            float sx = Math.max(1, width) / (float) ShellDimensions.MINI_WIDTH;
            float sy = Math.max(1, height) / (float) ShellDimensions.MINI_HEIGHT;
            float scale = Math.max(0.4f, Math.min(sx, sy));
            return new Metrics(
                    scale,
                    Math.max(2, Math.round(FRAME * scale)),
                    Math.max(22, Math.round(TITLE_HEIGHT * scale)),
                    Math.max(14, Math.round(PIN_SIZE * scale)),
                    Math.max(3, Math.round(PIN_MARGIN * scale)),
                    Math.max(4, Math.round(TITLE_PAD * scale)),
                    Math.max(8, Math.round(EXPAND_GLYPH * scale)),
                    Math.max(6, Math.round(DOT_SIZE * scale)),
                    Math.max(4, Math.round(CLOCK_PAD * scale)),
                    Math.max(9, Math.round(TITLE_FONT * scale)));
        }
    }

    /** 標題列燈號代表的真實心跳狀態。 */
    public enum Heartbeat {
        CONNECTED(DOT_ONLINE),
        ERROR(DOT_ERROR),
        CONNECTING(DOT_CONNECTING),
        DISABLED(DOT_DISABLED);

        public final Color color;

        Heartbeat(Color color) {
            this.color = color;
        }

        /**
         * 由 {@code HomeBrief.cloudOn} 與 {@code cloudLabel}（已連上／連線異常／未連線／連線中／未啟用）
         * 判斷；也接受心跳狀態列文字「正常／異常／離線」。雲端沒開一律是 {@link #DISABLED}。
         */
        public static Heartbeat of(boolean cloudOn, String cloudLabel) {
            if (!cloudOn) {
                return DISABLED;
            }
            String label = cloudLabel == null ? "" : cloudLabel.trim();
            if (label.isEmpty()) {
                return CONNECTING;
            }
            if (label.contains("未啟用") || label.contains("已停用")) {
                return DISABLED;
            }
            if (label.contains("異常") || label.contains("未連線") || label.contains("離線")
                    || label.contains("中斷") || label.contains("失敗")) {
                return ERROR;
            }
            if (label.contains("已連上") || label.contains("已連線") || label.contains("正常")) {
                return CONNECTED;
            }
            return CONNECTING;
        }
    }

    /** 離屏繪製用的外觀狀態。{@code time} 為 null 時用現在的系統時間。 */
    public static final class View {
        public boolean pinned;
        public Heartbeat heartbeat = Heartbeat.DISABLED;
        public Calendar time;
    }

    private static final String WEEKDAYS = "日一二三四五六";

    /** 標題列日期，格式 {@code MM/dd (週)}，例如 {@code 12/02 (三)}。 */
    public static String dateTitle(Calendar time) {
        Calendar c = time == null ? Calendar.getInstance() : time;
        int dow = c.get(Calendar.DAY_OF_WEEK);
        return String.format("%02d/%02d (%s)",
                c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), WEEKDAYS.charAt(dow - 1));
    }

    /** 把狀態文字轉成純文字（去掉 {@code <html>} 等標籤與多餘空白），給 tooltip 用。 */
    public static String plainStatus(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replaceAll("(?is)<br\\s*/?>", " ")
                .replaceAll("(?s)<[^>]*>", "")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">");
        return text.replaceAll("\\s+", " ").trim();
    }

    /** 迷你時鐘 hover tooltip：展開提示＋純文字狀態摘要。 */
    public static String hoverToolTip(String statusText) {
        String plain = plainStatus(statusText);
        return plain.isEmpty() ? "點一下展開" : "點一下展開 · " + plain;
    }

    public static BufferedImage render(int width, int height, View view) {
        int w = Math.max(1, width);
        int h = Math.max(1, height);
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            paint(g, w, h, view == null ? new View() : view);
        } finally {
            g.dispose();
        }
        return image;
    }

    public static void paint(Graphics2D g, int width, int height, View view) {
        View v = view == null ? new View() : view;
        Metrics m = Metrics.of(width, height);
        Object oldAa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        Object oldText = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
        Object oldInterp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        ClassicBevel.fillRaised(g, 0, 0, width, height, FRAME_FACE);

        int innerX = m.frame;
        int innerY = m.frame;
        int innerW = Math.max(1, width - m.frame * 2);
        int innerH = Math.max(1, height - m.frame * 2);

        g.setPaint(new java.awt.GradientPaint(0, innerY, TITLE_NAVY_HI, 0, innerY + m.titleHeight, TITLE_NAVY));
        g.fillRect(innerX, innerY, innerW, m.titleHeight);
        g.setColor(TITLE_NAVY);
        g.drawLine(innerX, innerY + m.titleHeight - 1, innerX + innerW - 1, innerY + m.titleHeight - 1);

        int panelY = innerY + m.titleHeight;
        int panelH = Math.max(1, innerH - m.titleHeight);
        ClassicBevel.fillSunken(g, innerX, panelY, innerW, panelH, FRAME_FACE);

        Rectangle clockBox = clockBounds(width, height, m);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        Calendar time = v.time == null ? Calendar.getInstance() : v.time;
        paintDial(g, clockBox, time, m.scale);

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        paintTitleControls(g, width, height, m, time, v);
        paintPinButton(g, pinButtonBounds(width, height, m), v.pinned, m.scale);

        restoreHint(g, RenderingHints.KEY_ANTIALIASING, oldAa);
        restoreHint(g, RenderingHints.KEY_TEXT_ANTIALIASING, oldText);
        restoreHint(g, RenderingHints.KEY_INTERPOLATION, oldInterp);
    }

    private static void restoreHint(Graphics2D g, RenderingHints.Key key, Object value) {
        if (value != null) {
            g.setRenderingHint(key, value);
        }
    }

    /** 標題列心跳燈號的圓點範圍（▶ 之後）。預設 268×300 尺寸。 */
    public static Rectangle dotBounds() {
        return dotBounds(ShellDimensions.MINI_WIDTH, ShellDimensions.MINI_HEIGHT);
    }

    public static Rectangle dotBounds(int width, int height) {
        return dotBounds(Metrics.of(width, height));
    }

    public static Rectangle dotBounds(Metrics m) {
        int x = m.frame + m.titlePad + m.expandGlyph + Math.max(4, Math.round(7 * m.scale));
        int cy = m.frame + m.titleHeight / 2;
        return new Rectangle(x, cy - m.dotSize / 2, m.dotSize, m.dotSize);
    }

    public static Rectangle pinButtonBounds(int width, int height) {
        return pinButtonBounds(width, height, Metrics.of(width, height));
    }

    public static Rectangle pinButtonBounds(int width, int height, Metrics m) {
        int x = width - m.frame - m.pinMargin - m.pinSize;
        int y = m.frame + Math.max(0, (m.titleHeight - m.pinSize) / 2);
        return new Rectangle(x, y, m.pinSize, m.pinSize);
    }

    public static boolean hitPin(int x, int y, int width, int height) {
        return pinButtonBounds(width, height).contains(x, y);
    }

    public static String pinToolTip(boolean pinned) {
        return pinned ? "取消置頂" : "置頂在最上層";
    }

    public static Rectangle clockBounds(int width, int height) {
        return clockBounds(width, height, Metrics.of(width, height));
    }

    public static Rectangle clockBounds(int width, int height, Metrics m) {
        int innerX = m.frame;
        int innerY = m.frame;
        int innerW = Math.max(1, width - m.frame * 2);
        int innerH = Math.max(1, height - m.frame * 2);
        int panelY = innerY + m.titleHeight;
        int panelH = Math.max(1, innerH - m.titleHeight);
        int pad = m.clockPad;
        int size = Math.max(16, Math.min(innerW - pad * 2, panelH - pad * 2));
        int x = innerX + (innerW - size) / 2;
        int y = panelY + (panelH - size) / 2;
        return new Rectangle(x, y, size, size);
    }

    private static void paintTitleControls(
            Graphics2D g, int width, int height, Metrics m, Calendar time, View v) {
        int innerX = m.frame;
        int innerY = m.frame;
        int cy = innerY + m.titleHeight / 2;
        paintExpandGlyph(g, innerX + m.titlePad, cy - m.expandGlyph / 2, m.expandGlyph);
        Rectangle dotBox = dotBounds(m);
        g.setColor((v.heartbeat == null ? Heartbeat.DISABLED : v.heartbeat).color);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.fillOval(dotBox.x, dotBox.y, dotBox.width, dotBox.height);
        g.setColor(new Color(0, 0, 0, 80));
        g.drawOval(dotBox.x, dotBox.y, dotBox.width, dotBox.height);
        int x = dotBox.x + dotBox.width + Math.max(4, Math.round(6 * m.scale));
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(UiFonts.chineseBold(m.titleFont));
        g.setColor(Color.WHITE);
        String title = dateTitle(time);
        FontMetrics fm = g.getFontMetrics();
        Rectangle pin = pinButtonBounds(width, height, m);
        int max = Math.max(8, pin.x - Math.max(6, Math.round(8 * m.scale)) - x);
        g.drawString(fit(g, title, max), x, cy + (fm.getAscent() - fm.getDescent()) / 2);
    }

    private static void paintExpandGlyph(Graphics2D g, int x, int y, int size) {
        int[] xs = {x, x, x + size};
        int[] ys = {y, y + size, y + size / 2};
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillPolygon(xs, ys, 3);
        g.setColor(new Color(0x0A1028));
        g.drawPolygon(xs, ys, 3);
    }

    private static void paintPinButton(Graphics2D g, Rectangle box, boolean pinned, float scale) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        if (pinned) {
            ClassicBevel.fillSunken(g, box.x, box.y, box.width, box.height, PIN_FACE_ON);
        } else {
            ClassicBevel.fillRaised(g, box.x, box.y, box.width, box.height, PIN_FACE);
        }
        int cx = box.x + box.width / 2 + (pinned ? 1 : 0);
        int cy = box.y + box.height / 2 - Math.max(1, Math.round(scale)) + (pinned ? 1 : 0);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color pinColor = pinned ? SECOND_RED : new Color(0x222222);
        int head = Math.max(6, Math.round(10 * scale));
        int headR = head / 2;
        int shine = Math.max(2, Math.round(4 * scale));
        g.setColor(pinColor);
        g.fillOval(cx - headR, cy - Math.max(4, Math.round(7 * scale)), head, head);
        g.setColor(pinned ? new Color(0xFF8A8A) : new Color(0x9A9A9A));
        g.fillOval(cx - Math.max(2, Math.round(3 * scale)), cy - Math.max(3, Math.round(6 * scale)), shine, shine);
        g.setColor(pinColor);
        g.setStroke(new BasicStroke(Math.max(1.2f, 2.0f * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(cx, cy + Math.max(1, Math.round(scale)), cx, cy + Math.max(4, Math.round(8 * scale)));
        g.setStroke(new BasicStroke(Math.max(1.0f, 1.8f * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int bar = Math.max(2, Math.round(4 * scale));
        g.drawLine(cx - bar, cy + Math.max(1, Math.round(2 * scale)), cx + bar, cy + Math.max(1, Math.round(2 * scale)));
    }

    private static void paintDial(Graphics2D g, Rectangle box, Calendar time, float scale) {
        int size = Math.min(box.width, box.height);
        int cx = box.x + box.width / 2;
        int cy = box.y + box.height / 2;
        int r = size / 2;
        g.setColor(RIM_OUTER);
        g.fill(new Ellipse2D.Float(cx - r, cy - r, size, size));
        int ring1 = Math.max(1, Math.round(2 * scale));
        int ring2 = Math.max(2, Math.round(3 * scale));
        int ring3 = Math.max(3, Math.round(6 * scale));
        g.setColor(RIM_RING);
        g.fill(new Ellipse2D.Float(cx - r + ring1, cy - r + ring1, size - ring1 * 2, size - ring1 * 2));
        g.setColor(RIM_OUTER);
        g.fill(new Ellipse2D.Float(cx - r + ring2, cy - r + ring2, size - ring2 * 2, size - ring2 * 2));
        int faceR = r - ring3;
        g.setColor(CREAM);
        g.fill(new Ellipse2D.Float(cx - faceR, cy - faceR, faceR * 2f, faceR * 2f));
        int innerShade = Math.max(2, Math.round(3 * scale));
        g.setColor(CREAM_INNER);
        g.fill(new Ellipse2D.Float(
                cx - faceR + innerShade, cy - faceR + innerShade,
                (faceR - innerShade) * 2f, (faceR - innerShade) * 2f));

        int tickOuter = Math.max(1, Math.round(3 * scale));
        int tickCardinal = Math.max(6, Math.round(12 * scale));
        int tickHour = Math.max(5, Math.round(10 * scale));
        int tickMin = Math.max(3, Math.round(6 * scale));
        for (int i = 0; i < 60; i++) {
            double a = Math.toRadians(i * 6.0);
            boolean hour = i % 5 == 0;
            boolean cardinal = i % 15 == 0;
            int outer = faceR - tickOuter;
            int inner = hour ? (cardinal ? faceR - tickCardinal : faceR - tickHour) : faceR - tickMin;
            g.setColor(Color.BLACK);
            g.setStroke(new BasicStroke(hour ? (cardinal ? 2.2f * scale : 2.0f * scale) : Math.max(0.8f, 1.0f * scale),
                    BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            int x1 = cx + (int) Math.round(Math.sin(a) * inner);
            int y1 = cy - (int) Math.round(Math.cos(a) * inner);
            int x2 = cx + (int) Math.round(Math.sin(a) * outer);
            int y2 = cy - (int) Math.round(Math.cos(a) * outer);
            g.drawLine(x1, y1, x2, y2);
        }

        int fontSize = Math.max(Math.round(11 * scale), faceR / 6);
        g.setFont(UiFonts.latinBold(fontSize));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(Color.BLACK);
        int numR = faceR - Math.max(Math.round(16 * scale), fontSize + Math.max(4, Math.round(6 * scale)));
        String[] labels = {"12", "3", "6", "9"};
        int[] degs = {0, 90, 180, 270};
        for (int i = 0; i < labels.length; i++) {
            double a = Math.toRadians(degs[i]);
            String s = labels[i];
            int tw = fm.stringWidth(s);
            int x = cx + (int) Math.round(Math.sin(a) * numR) - tw / 2;
            int y = cy - (int) Math.round(Math.cos(a) * numR) + (fm.getAscent() - fm.getDescent()) / 2;
            g.drawString(s, x, y);
        }

        int hour = time.get(Calendar.HOUR);
        int minute = time.get(Calendar.MINUTE);
        int second = time.get(Calendar.SECOND);
        double hourA = Math.toRadians((hour + minute / 60.0 + second / 3600.0) * 30.0);
        double minA = Math.toRadians((minute + second / 60.0) * 6.0);
        double secA = Math.toRadians(second * 6.0);

        paintHand(g, cx, cy, hourA, (int) (faceR * 0.50), Math.max(2.4f, 5.0f * scale), Color.BLACK, 0);
        paintHand(g, cx, cy, minA, (int) (faceR * 0.70), Math.max(1.6f, 3.0f * scale), Color.BLACK, 0);
        paintHand(g, cx, cy, secA, (int) (faceR * 0.80), Math.max(1.0f, 1.3f * scale), SECOND_RED, (int) (faceR * 0.18));

        float hub = Math.max(5, 10 * scale);
        float cap = Math.max(2, 4 * scale);
        g.setColor(Color.BLACK);
        g.fill(new Ellipse2D.Float(cx - hub / 2f, cy - hub / 2f, hub, hub));
        g.setColor(SECOND_RED);
        g.fill(new Ellipse2D.Float(cx - cap / 2f, cy - cap / 2f, cap, cap));
    }

    private static void paintHand(
            Graphics2D g, int cx, int cy, double angle, int length, float width, Color color, int tail) {
        g.setColor(color);
        g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int x2 = cx + (int) Math.round(Math.sin(angle) * length);
        int y2 = cy - (int) Math.round(Math.cos(angle) * length);
        g.drawLine(cx, cy, x2, y2);
        if (tail > 0) {
            int x0 = cx - (int) Math.round(Math.sin(angle) * tail);
            int y0 = cy + (int) Math.round(Math.cos(angle) * tail);
            g.setStroke(new BasicStroke(Math.max(1.0f, width * 0.85f),
                    BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawLine(cx, cy, x0, y0);
        }
    }

    private static String fit(Graphics2D g, String text, int width) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        FontMetrics fm = g.getFontMetrics();
        if (fm.stringWidth(text) <= width) {
            return text;
        }
        String ellipsis = "…";
        int ew = fm.stringWidth(ellipsis);
        if (ew >= width) {
            return "";
        }
        for (int i = text.length() - 1; i >= 1; i--) {
            String cut = text.substring(0, i) + ellipsis;
            if (fm.stringWidth(cut) <= width) {
                return cut;
            }
        }
        return ellipsis;
    }
}
