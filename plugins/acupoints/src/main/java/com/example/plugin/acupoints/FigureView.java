package com.example.plugin.acupoints;

import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/**
 * #1462 一張平面人形圖（#1490 起也可以是側面或頭臉、手、腳特寫）：該組穴位亮小點，選中的穴位放大並閃一下
 * （只用畫面，不出聲、不搶焦點）。
 * 點的位置只求大致正確，精確位置以取穴文字為準。
 */
final class FigureView extends JComponent {

    static final Color DOT = new Color(200, 36, 36);
    static final Color DOT_EDGE = Color.WHITE;
    static final Color RING = new Color(0, 0, 128);
    private static final int CAPTION_H = 20;
    private static final int FLASH_MS = 900;
    private static final int FLASH_TICK = 60;
    static final int HIT_RADIUS = 9;

    private final String viewId;
    private final String caption;
    private final BufferedImage image;
    private final List<AcupointData.Point> lit = new ArrayList<>();
    private AcupointData.Point selected;
    private long flashStart;
    private final Timer flashTimer;
    private Consumer<AcupointData.Point> onPick = p -> { };
    private BufferedImage scaled;

    FigureView(boolean front, String resource) {
        this(front ? "front" : "back", front ? "正面" : "背面", resource);
    }

    FigureView(String viewId, String caption, String resource) {
        this.viewId = viewId;
        this.caption = caption;
        this.image = readImage(resource);
        setOpaque(false);
        setFocusable(false);
        setPreferredSize(new Dimension(220, 420));
        setMinimumSize(new Dimension(90, 180));
        flashTimer = new Timer(FLASH_TICK, e -> {
            if (System.currentTimeMillis() - flashStart > FLASH_MS) {
                ((Timer) e.getSource()).stop();
            }
            repaint();
        });
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                AcupointData.Point hit = pointAt(e.getX(), e.getY());
                if (hit != null) {
                    onPick.accept(hit);
                }
            }
        });
    }

    private static BufferedImage readImage(String resource) {
        try (InputStream in = FigureView.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("找不到人形圖 " + resource);
            }
            BufferedImage src = ImageIO.read(in);
            // 轉成 INT_RGB：JPEG 讀進來是 3BYTE_BGR，部分 X11／XRender 環境縮放繪製會整張空白
            BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = rgb.createGraphics();
            g.drawImage(src, 0, 0, null);
            g.dispose();
            return rgb;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    boolean front() {
        return "front".equals(viewId);
    }

    String viewId() {
        return viewId;
    }

    String caption() {
        return caption;
    }

    BufferedImage image() {
        return image;
    }

    void setOnPick(Consumer<AcupointData.Point> listener) {
        onPick = listener == null ? p -> { } : listener;
    }

    void setLit(Collection<AcupointData.Point> points) {
        lit.clear();
        if (points != null) {
            lit.addAll(points);
        }
        repaint();
    }

    void setSelected(AcupointData.Point point, boolean flash) {
        selected = point;
        flashTimer.stop();
        if (flash && point != null && hasMark(point)) {
            flashStart = System.currentTimeMillis();
            flashTimer.start();
        }
        repaint();
    }

    boolean flashing() {
        return flashTimer.isRunning();
    }

    boolean hasMark(AcupointData.Point p) {
        for (AcupointData.Mark m : p.marks()) {
            if (m.on(viewId)) {
                return true;
            }
        }
        return false;
    }

    int litMarkCount() {
        int n = 0;
        for (AcupointData.Point p : lit) {
            for (AcupointData.Mark m : p.marks()) {
                if (m.on(viewId)) {
                    n++;
                }
            }
        }
        return n;
    }

    /** 圖片實際畫在元件裡的位置（等比縮放、置中，上方留標題）。 */
    Rectangle imageBounds() {
        int w = getWidth();
        int h = getHeight() - CAPTION_H;
        if (w <= 0 || h <= 0 || image == null) {
            return new Rectangle(0, CAPTION_H, 0, 0);
        }
        double scale = Math.min(w / (double) image.getWidth(), h / (double) image.getHeight());
        int dw = (int) Math.round(image.getWidth() * scale);
        int dh = (int) Math.round(image.getHeight() * scale);
        return new Rectangle((w - dw) / 2, CAPTION_H + (h - dh) / 2, dw, dh);
    }

    java.awt.Point screenPoint(AcupointData.Mark m) {
        Rectangle r = imageBounds();
        return new java.awt.Point((int) Math.round(r.x + m.x() * r.width), (int) Math.round(r.y + m.y() * r.height));
    }

    AcupointData.Point pointAt(int x, int y) {
        AcupointData.Point best = null;
        double bestD = HIT_RADIUS * HIT_RADIUS;
        List<AcupointData.Point> candidates = new ArrayList<>(lit);
        if (selected != null && !candidates.contains(selected)) {
            candidates.add(selected);
        }
        for (AcupointData.Point p : candidates) {
            for (AcupointData.Mark m : p.marks()) {
                if (!m.on(viewId)) {
                    continue;
                }
                java.awt.Point s = screenPoint(m);
                double d = (s.x - x) * (double) (s.x - x) + (s.y - y) * (double) (s.y - y);
                if (d <= bestD) {
                    bestD = d;
                    best = p;
                }
            }
        }
        return best;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Font font = UiFonts.chineseBold(12);
            g.setFont(font);
            g.setColor(CandyTheme.MUTED);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(caption, (getWidth() - fm.stringWidth(caption)) / 2, fm.getAscent() + 2);
            Rectangle r = imageBounds();
            if (r.width <= 0) {
                return;
            }
            g.setColor(Color.WHITE);
            g.fillRect(r.x, r.y, r.width, r.height);
            g.drawImage(scaledImage(r.width, r.height), r.x, r.y, null);
            g.setColor(CandyTheme.EDGE);
            g.drawRect(r.x, r.y, r.width - 1, r.height - 1);
            double unit = Math.max(0.8, r.height / 640.0);
            for (AcupointData.Point p : lit) {
                if (p == selected) {
                    continue;
                }
                for (AcupointData.Mark m : p.marks()) {
                    if (m.on(viewId)) {
                        dot(g, screenPoint(m), litRadius(r.width, unit));
                    }
                }
            }
            if (selected != null) {
                double pulse = 0;
                if (flashTimer.isRunning()) {
                    double t = (System.currentTimeMillis() - flashStart) / (double) FLASH_MS;
                    pulse = Math.max(0, Math.sin(Math.min(1, t) * Math.PI * 3)) * (1 - Math.min(1, t));
                }
                for (AcupointData.Mark m : selected.marks()) {
                    if (!m.on(viewId)) {
                        continue;
                    }
                    java.awt.Point s = screenPoint(m);
                    double ring = (8 + 8 * pulse) * unit;
                    g.setStroke(new BasicStroke((float) (2 * unit)));
                    g.setColor(Color.WHITE);
                    g.draw(new java.awt.geom.Ellipse2D.Double(s.x - ring - unit, s.y - ring - unit,
                            2 * (ring + unit), 2 * (ring + unit)));
                    g.setColor(RING);
                    g.draw(new java.awt.geom.Ellipse2D.Double(s.x - ring, s.y - ring, 2 * ring, 2 * ring));
                    dot(g, s, 4.6 * unit);
                }
            }
        } finally {
            g.dispose();
        }
    }

    /** 全身圖沿用原本大小；特寫圖的點跟著圖寬縮放（寬圖大一點好點，窄視窗小一點不重疊，#1490）。 */
    double litRadius(int imageWidth, double unit) {
        if (BODY_VIEW_IDS.contains(viewId)) {
            return 3.2 * unit;
        }
        return Math.max(1.6, Math.min(6.0, imageWidth * 0.0095));
    }

    private static final java.util.Set<String> BODY_VIEW_IDS = java.util.Set.of("front", "back", "side");

    /** 先縮成畫面大小再畫（不靠繪圖管線即時縮放），尺寸不變就重用。 */
    private BufferedImage scaledImage(int w, int h) {
        if (scaled == null || scaled.getWidth() != w || scaled.getHeight() != h) {
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(image, 0, 0, w, h, null);
            g.dispose();
            scaled = out;
        }
        return scaled;
    }

    private static void dot(Graphics2D g, java.awt.Point s, double radius) {
        java.awt.geom.Ellipse2D e = new java.awt.geom.Ellipse2D.Double(s.x - radius, s.y - radius, 2 * radius, 2 * radius);
        g.setColor(DOT);
        g.fill(e);
        g.setStroke(new BasicStroke(1.2f));
        g.setColor(DOT_EDGE);
        g.draw(e);
    }
}
