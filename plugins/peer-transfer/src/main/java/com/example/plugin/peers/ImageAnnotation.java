package com.example.plugin.peers;

import com.example.ui.UiFonts;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * #1334 聊天圖片標註的資料模型：筆畫座標都存「原圖像素」座標，
 * 畫面縮放平移只影響顯示，合成輸出永遠是原圖解析度。沒有任何 Swing 元件，可直接單元測試。
 */
public final class ImageAnnotation {

    public enum Tool { BRUSH, CIRCLE, ARROW, TEXT }

    /** 3 種顏色：紅（預設）、黃、藍。 */
    public static final Color[] PALETTE = {
            new Color(0xE5, 0x39, 0x35), new Color(0xFB, 0xC0, 0x2D), new Color(0x1E, 0x88, 0xE5)
    };
    public static final String[] PALETTE_NAMES = {"紅", "黃", "藍"};
    /** 2 種粗細，佔長邊的比例（大圖照比例變粗，小圖至少 2px）。 */
    public static final double[] WIDTHS = {0.004, 0.010};
    public static final String[] WIDTH_NAMES = {"細", "粗"};
    /** 回傳時附的短句，讓對方知道這是針對哪張圖的回覆。 */
    public static final String REPLY_TEXT = "↩ 標註了你傳的圖片";
    public static final int MAX_TEXT_CHARS = 40;
    public static final int MAX_ITEMS = 500;

    public static final class Item {
        public final Tool tool;
        public final Color color;
        public final double widthFraction;
        public final List<Point2D.Double> points = new ArrayList<>();
        public String text = "";

        Item(Tool tool, Color color, double widthFraction) {
            this.tool = tool;
            this.color = color;
            this.widthFraction = widthFraction;
        }
    }

    private final List<Item> items = new ArrayList<>();

    public synchronized Item begin(Tool tool, int colorIndex, int widthIndex, double x, double y) {
        Color color = PALETTE[Math.max(0, Math.min(PALETTE.length - 1, colorIndex))];
        double w = WIDTHS[Math.max(0, Math.min(WIDTHS.length - 1, widthIndex))];
        Item item = new Item(tool, color, w);
        item.points.add(new Point2D.Double(x, y));
        if (tool != Tool.BRUSH && tool != Tool.TEXT) {
            item.points.add(new Point2D.Double(x, y));
        }
        if (items.size() >= MAX_ITEMS) {
            items.remove(0);
        }
        items.add(item);
        return item;
    }

    /** 拖曳中更新：筆刷加點，圓圈／箭頭更新終點。 */
    public synchronized void drag(Item item, double x, double y) {
        if (item == null) {
            return;
        }
        if (item.tool == Tool.BRUSH) {
            Point2D.Double last = item.points.get(item.points.size() - 1);
            if (Math.abs(last.x - x) + Math.abs(last.y - y) >= 1.0) {
                item.points.add(new Point2D.Double(x, y));
            }
        } else if (item.tool != Tool.TEXT) {
            item.points.set(1, new Point2D.Double(x, y));
        }
    }

    public synchronized void addText(String text, int colorIndex, int widthIndex, double x, double y) {
        String clean = text == null ? "" : text.replaceAll("[\\r\\n]+", " ").trim();
        if (clean.isEmpty()) {
            return;
        }
        if (clean.length() > MAX_TEXT_CHARS) {
            clean = clean.substring(0, MAX_TEXT_CHARS);
        }
        Item item = begin(Tool.TEXT, colorIndex, widthIndex, x, y);
        item.text = clean;
    }

    /** 沒拉出面積的圓圈／箭頭（只是點一下）不算，收尾時丟掉。 */
    public synchronized void finish(Item item) {
        if (item == null || item.tool == Tool.BRUSH || item.tool == Tool.TEXT) {
            return;
        }
        Point2D.Double a = item.points.get(0);
        Point2D.Double b = item.points.get(1);
        if (Math.abs(a.x - b.x) < 3 && Math.abs(a.y - b.y) < 3) {
            items.remove(item);
        }
    }

    public synchronized boolean undo() {
        if (items.isEmpty()) {
            return false;
        }
        items.remove(items.size() - 1);
        return true;
    }

    public synchronized void clear() {
        items.clear();
    }

    public synchronized boolean isEmpty() {
        return items.isEmpty();
    }

    public synchronized int size() {
        return items.size();
    }

    public synchronized List<Item> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(items));
    }

    /** 在原圖座標系畫出全部標註。scale 只是讓畫面預覽時筆寬跟著縮放。 */
    public void paint(Graphics2D g, int imageW, int imageH) {
        int maxEdge = Math.max(imageW, imageH);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        for (Item item : snapshot()) {
            float width = (float) Math.max(2.0, maxEdge * item.widthFraction);
            g.setColor(item.color);
            g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (item.tool) {
                case BRUSH:
                    paintBrush(g, item);
                    break;
                case CIRCLE:
                    paintCircle(g, item);
                    break;
                case ARROW:
                    paintArrow(g, item, width);
                    break;
                default:
                    paintText(g, item, maxEdge);
                    break;
            }
        }
    }

    private static void paintBrush(Graphics2D g, Item item) {
        List<Point2D.Double> pts = item.points;
        if (pts.size() == 1) {
            Point2D.Double p = pts.get(0);
            float w = ((BasicStroke) g.getStroke()).getLineWidth();
            g.fill(new Ellipse2D.Double(p.x - w / 2, p.y - w / 2, w, w));
            return;
        }
        Path2D.Double path = new Path2D.Double();
        path.moveTo(pts.get(0).x, pts.get(0).y);
        for (int i = 1; i < pts.size(); i++) {
            path.lineTo(pts.get(i).x, pts.get(i).y);
        }
        g.draw(path);
    }

    private static void paintCircle(Graphics2D g, Item item) {
        Point2D.Double a = item.points.get(0);
        Point2D.Double b = item.points.get(1);
        double x = Math.min(a.x, b.x);
        double y = Math.min(a.y, b.y);
        g.draw(new Ellipse2D.Double(x, y, Math.abs(a.x - b.x), Math.abs(a.y - b.y)));
    }

    private static void paintArrow(Graphics2D g, Item item, float width) {
        Point2D.Double a = item.points.get(0);
        Point2D.Double b = item.points.get(1);
        double dx = b.x - a.x;
        double dy = b.y - a.y;
        double len = Math.hypot(dx, dy);
        if (len < 1) {
            return;
        }
        double head = Math.min(len * 0.6, Math.max(width * 4.5, 14));
        double ux = dx / len;
        double uy = dy / len;
        // 線只畫到箭頭根部，避免粗線把箭頭尖端戳鈍
        g.draw(new java.awt.geom.Line2D.Double(a.x, a.y, b.x - ux * head * 0.6, b.y - uy * head * 0.6));
        double angle = Math.toRadians(26);
        Path2D.Double tip = new Path2D.Double();
        tip.moveTo(b.x, b.y);
        tip.lineTo(b.x - head * (ux * Math.cos(angle) - uy * Math.sin(angle)),
                b.y - head * (uy * Math.cos(angle) + ux * Math.sin(angle)));
        tip.lineTo(b.x - head * (ux * Math.cos(-angle) - uy * Math.sin(-angle)),
                b.y - head * (uy * Math.cos(-angle) + ux * Math.sin(-angle)));
        tip.closePath();
        g.fill(tip);
    }

    private static void paintText(Graphics2D g, Item item, int maxEdge) {
        if (item.text.isEmpty()) {
            return;
        }
        Point2D.Double p = item.points.get(0);
        int size = (int) Math.max(14, Math.round(maxEdge * (item.widthFraction < 0.006 ? 0.028 : 0.042)));
        Font font = UiFonts.chineseBold(size);
        g.setFont(font);
        // 白色描邊，讓字在任何底色上都看得清楚
        g.setColor(new Color(255, 255, 255, 220));
        for (int ox = -2; ox <= 2; ox += 2) {
            for (int oy = -2; oy <= 2; oy += 2) {
                if (ox != 0 || oy != 0) {
                    g.drawString(item.text, (float) p.x + ox, (float) p.y + oy);
                }
            }
        }
        g.setColor(item.color);
        g.drawString(item.text, (float) p.x, (float) p.y);
    }

    /** 合成：回傳與原圖同尺寸的新圖，原圖不被改動。 */
    public BufferedImage render(BufferedImage original) {
        BufferedImage out = new BufferedImage(original.getWidth(), original.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.drawImage(original, 0, 0, null);
            paint(g, out.getWidth(), out.getHeight());
        } finally {
            g.dispose();
        }
        return out;
    }
}
