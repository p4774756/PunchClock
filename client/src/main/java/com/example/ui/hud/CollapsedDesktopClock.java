package com.example.ui.hud;

import com.example.ui.AppBranding;
import com.example.ui.ClassicBevel;
import com.example.ui.UiFonts;

import java.awt.AlphaComposite;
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
 * 只負責繪製與點擊熱區，不含視窗／計時器生命週期。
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
    public static final Color DOT_OFFLINE = new Color(0xA094BC);
    public static final Color PIN_FACE = new Color(0xD4D0C8);
    public static final Color PIN_FACE_ON = new Color(0xE8D9A8);

    public static final int FRAME = 3;
    public static final int TITLE_HEIGHT = 40;
    public static final int STATUS_HEIGHT = 24;
    public static final int PIN_SIZE = 22;
    public static final int PIN_MARGIN = 6;

    private CollapsedDesktopClock() {
    }

    /** 離屏繪製用的外觀狀態。{@code time} 為 null 時用現在的系統時間。 */
    public static final class View {
        public boolean pinned;
        public boolean online = true;
        public String statusText = "";
        public String title = AppBranding.DISPLAY_NAME;
        public BufferedImage girl;
        public Calendar time;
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
        Object oldAa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        Object oldText = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
        Object oldInterp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        ClassicBevel.fillRaised(g, 0, 0, width, height, FRAME_FACE);

        int innerX = FRAME;
        int innerY = FRAME;
        int innerW = Math.max(1, width - FRAME * 2);
        int innerH = Math.max(1, height - FRAME * 2);

        g.setPaint(new java.awt.GradientPaint(0, innerY, TITLE_NAVY_HI, 0, innerY + TITLE_HEIGHT, TITLE_NAVY));
        g.fillRect(innerX, innerY, innerW, TITLE_HEIGHT);
        g.setColor(TITLE_NAVY);
        g.drawLine(innerX, innerY + TITLE_HEIGHT - 1, innerX + innerW - 1, innerY + TITLE_HEIGHT - 1);

        int statusY = innerY + Math.max(TITLE_HEIGHT, innerH - STATUS_HEIGHT);
        int panelY = innerY + TITLE_HEIGHT;
        int panelH = Math.max(1, statusY - panelY);
        ClassicBevel.fillSunken(g, innerX, panelY, innerW, panelH, FRAME_FACE);

        ClassicBevel.fillSunken(g, innerX, statusY, innerW, Math.max(1, innerY + innerH - statusY), FRAME_FACE);
        paintStatusText(g, innerX, statusY, innerW, Math.max(1, innerY + innerH - statusY), v.statusText);

        Rectangle clockBox = clockBounds(width, height);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        Calendar time = v.time == null ? Calendar.getInstance() : v.time;
        paintDial(g, clockBox, time);

        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Rectangle clip = g.getClipBounds();
        g.setClip(innerX, innerY, innerW, innerH);
        int titleRight = paintGirl(g, v.girl, innerX, innerY, TITLE_HEIGHT);
        g.setClip(clip);

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        paintTitleControls(g, width, height, innerX, innerY, TITLE_HEIGHT, titleRight, v);
        paintPinButton(g, pinButtonBounds(width, height), v.pinned);

        restoreHint(g, RenderingHints.KEY_ANTIALIASING, oldAa);
        restoreHint(g, RenderingHints.KEY_TEXT_ANTIALIASING, oldText);
        restoreHint(g, RenderingHints.KEY_INTERPOLATION, oldInterp);
    }

    private static void restoreHint(Graphics2D g, RenderingHints.Key key, Object value) {
        if (value != null) {
            g.setRenderingHint(key, value);
        }
    }

    public static Rectangle pinButtonBounds(int width, int height) {
        int x = width - FRAME - PIN_MARGIN - PIN_SIZE;
        int y = FRAME + Math.max(0, (TITLE_HEIGHT - PIN_SIZE) / 2);
        return new Rectangle(x, y, PIN_SIZE, PIN_SIZE);
    }

    public static boolean hitPin(int x, int y, int width, int height) {
        return pinButtonBounds(width, height).contains(x, y);
    }

    public static String pinToolTip(boolean pinned) {
        return pinned ? "取消置頂" : "置頂在最上層";
    }

    public static Rectangle clockBounds(int width, int height) {
        int innerX = FRAME;
        int innerY = FRAME;
        int innerW = Math.max(1, width - FRAME * 2);
        int innerH = Math.max(1, height - FRAME * 2);
        int statusY = innerY + Math.max(TITLE_HEIGHT, innerH - STATUS_HEIGHT);
        int panelY = innerY + TITLE_HEIGHT;
        int panelH = Math.max(1, statusY - panelY);
        int pad = 8;
        int size = Math.max(16, Math.min(innerW - pad * 2, panelH - pad * 2));
        int x = innerX + (innerW - size) / 2;
        int y = panelY + (panelH - size) / 2;
        return new Rectangle(x, y, size, size);
    }

    private static void paintStatusText(Graphics2D g, int x, int y, int w, int h, String text) {
        String line = text == null ? "" : text.trim();
        g.setColor(Color.BLACK);
        g.setFont(UiFonts.chinesePlain(11));
        FontMetrics fm = g.getFontMetrics();
        int max = Math.max(8, w - 12);
        String shown = fit(g, line, max);
        int ty = y + (h + fm.getAscent() - fm.getDescent()) / 2;
        g.drawString(shown, x + 6, ty);
    }

    private static BufferedImage girlCacheSrc;
    private static int girlCacheW;
    private static int girlCacheH;
    private static BufferedImage girlCache;

    private static int paintGirl(Graphics2D g, BufferedImage girl, int innerX, int innerY, int titleH) {
        if (girl == null) {
            return innerX + 4;
        }
        int ih = girl.getHeight();
        int iw = girl.getWidth();
        if (ih <= 0 || iw <= 0) {
            return innerX + 4;
        }
        // 頭不裁切：從標題列頂對齊，多餘高度往下疊到錶面，讓可愛妹子更清楚。
        int targetH = 72;
        int targetW = Math.max(1, targetH * iw / ih);
        int maxW = 118;
        if (targetW > maxW) {
            targetW = maxW;
            targetH = Math.max(1, targetW * ih / iw);
        }
        int x = innerX + 2;
        int y = innerY + 1;
        g.drawImage(scaledGirl(girl, targetW, targetH), x, y, null);
        return x + targetW + 6;
    }

    private static synchronized BufferedImage scaledGirl(BufferedImage src, int tw, int th) {
        if (src == girlCacheSrc && tw == girlCacheW && th == girlCacheH && girlCache != null) {
            return girlCache;
        }
        BufferedImage cur = src;
        int w = src.getWidth();
        int h = src.getHeight();
        while (w / 2 >= tw && h / 2 >= th) {
            w /= 2;
            h /= 2;
            cur = copyScaled(cur, w, h);
        }
        BufferedImage out = copyScaled(cur, tw, th);
        girlCacheSrc = src;
        girlCacheW = tw;
        girlCacheH = th;
        girlCache = out;
        return out;
    }

    private static BufferedImage copyScaled(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static void paintTitleControls(
            Graphics2D g, int width, int height, int innerX, int innerY, int titleH, int afterGirl, View v) {
        int x = Math.max(innerX + 4, afterGirl);
        int cy = innerY + titleH / 2;
        int glyph = 12;
        paintExpandGlyph(g, x, cy - glyph / 2, glyph);
        x += glyph + 7;
        int dot = 10;
        g.setColor(v.online ? DOT_ONLINE : DOT_OFFLINE);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.fillOval(x, cy - dot / 2, dot, dot);
        g.setColor(new Color(0, 0, 0, 80));
        g.drawOval(x, cy - dot / 2, dot, dot);
        x += dot + 6;
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(UiFonts.chineseBold(13));
        g.setColor(Color.WHITE);
        String title = v.title == null || v.title.isBlank() ? AppBranding.DISPLAY_NAME : v.title;
        FontMetrics fm = g.getFontMetrics();
        Rectangle pin = pinButtonBounds(width, height);
        int max = Math.max(8, pin.x - 8 - x);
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

    private static void paintPinButton(Graphics2D g, Rectangle box, boolean pinned) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        if (pinned) {
            ClassicBevel.fillSunken(g, box.x, box.y, box.width, box.height, PIN_FACE_ON);
        } else {
            ClassicBevel.fillRaised(g, box.x, box.y, box.width, box.height, PIN_FACE);
        }
        int cx = box.x + box.width / 2 + (pinned ? 1 : 0);
        int cy = box.y + box.height / 2 - 1 + (pinned ? 1 : 0);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color pinColor = pinned ? SECOND_RED : new Color(0x222222);
        // 圖釘頭
        g.setColor(pinColor);
        g.fillOval(cx - 5, cy - 7, 10, 10);
        g.setColor(pinned ? new Color(0xFF8A8A) : new Color(0x9A9A9A));
        g.fillOval(cx - 3, cy - 6, 4, 4);
        g.setColor(pinColor);
        g.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(cx, cy + 1, cx, cy + 8);
        // 針腳橫檔
        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(cx - 4, cy + 2, cx + 4, cy + 2);
    }

    private static void paintDial(Graphics2D g, Rectangle box, Calendar time) {
        int size = Math.min(box.width, box.height);
        int cx = box.x + box.width / 2;
        int cy = box.y + box.height / 2;
        int r = size / 2;
        g.setColor(RIM_OUTER);
        g.fill(new Ellipse2D.Float(cx - r, cy - r, size, size));
        g.setColor(RIM_RING);
        g.fill(new Ellipse2D.Float(cx - r + 2, cy - r + 2, size - 4, size - 4));
        g.setColor(RIM_OUTER);
        g.fill(new Ellipse2D.Float(cx - r + 3, cy - r + 3, size - 6, size - 6));
        int faceR = r - 6;
        g.setColor(CREAM);
        g.fill(new Ellipse2D.Float(cx - faceR, cy - faceR, faceR * 2f, faceR * 2f));
        // 內圈極淺陰影，讓錶面更立體
        g.setColor(CREAM_INNER);
        g.fill(new Ellipse2D.Float(cx - faceR + 3, cy - faceR + 3, (faceR - 3) * 2f, (faceR - 3) * 2f));

        for (int i = 0; i < 60; i++) {
            double a = Math.toRadians(i * 6.0);
            boolean hour = i % 5 == 0;
            boolean cardinal = i % 15 == 0;
            int outer = faceR - 3;
            int inner = hour ? (cardinal ? faceR - 12 : faceR - 10) : faceR - 6;
            g.setColor(Color.BLACK);
            g.setStroke(new BasicStroke(hour ? (cardinal ? 2.2f : 2.0f) : 1.0f,
                    BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            int x1 = cx + (int) Math.round(Math.sin(a) * inner);
            int y1 = cy - (int) Math.round(Math.cos(a) * inner);
            int x2 = cx + (int) Math.round(Math.sin(a) * outer);
            int y2 = cy - (int) Math.round(Math.cos(a) * outer);
            g.drawLine(x1, y1, x2, y2);
        }

        int fontSize = Math.max(11, faceR / 6);
        g.setFont(UiFonts.latinBold(fontSize));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(Color.BLACK);
        int numR = faceR - Math.max(16, fontSize + 6);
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

        paintHand(g, cx, cy, hourA, (int) (faceR * 0.50), 5.0f, Color.BLACK, 0);
        paintHand(g, cx, cy, minA, (int) (faceR * 0.70), 3.0f, Color.BLACK, 0);
        paintHand(g, cx, cy, secA, (int) (faceR * 0.80), 1.3f, SECOND_RED, (int) (faceR * 0.18));

        g.setColor(Color.BLACK);
        g.fill(new Ellipse2D.Float(cx - 5, cy - 5, 10, 10));
        g.setColor(SECOND_RED);
        g.fill(new Ellipse2D.Float(cx - 2, cy - 2, 4, 4));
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
