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
    /** #1506 走向連線：低調的藍灰色半透明，畫在紅點下面，不搶穴位的視線。 */
    static final Color FLOW = new Color(52, 96, 168, 190);
    static final Color FLOW_TAG_BG = new Color(255, 255, 255, 215);
    /** 走向箭頭：線段至少這麼長（像素）才畫箭頭，太短的只會擠成一團。 */
    static final int FLOW_ARROW_MIN_PX = 26;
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
    private List<List<AcupointData.Point>> flowPaths = new ArrayList<>();
    private java.util.function.Function<String, String> viewNamer = id -> id;
    private FlowGeometry flowGeometry = FlowGeometry.EMPTY;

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

    /**
     * #1506 設定要畫的走向路線（照流注順序排好的穴位）；傳 null 或空就是不畫。
     *
     * @param viewName 圖 id → 顯示名稱，跨圖接續標示用（「往背面」）
     */
    void setFlow(List<List<AcupointData.Point>> paths, java.util.function.Function<String, String> viewName) {
        flowPaths = paths == null ? new ArrayList<>() : new ArrayList<>(paths);
        viewNamer = viewName == null ? id -> id : viewName;
        flowGeometry = flowPaths.isEmpty() || image == null ? FlowGeometry.EMPTY
                : FlowGeometry.compute(flowPaths, viewId, image.getWidth() / (double) image.getHeight(), viewNamer);
        repaint();
    }

    /** 這張圖上目前的走向連線與接續標示（測試用）。 */
    FlowGeometry flowGeometry() {
        return flowGeometry;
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
            paintFlow(g, r, unit);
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
                    double ring = selectedRing(r, unit) * (1 + pulse);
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

    /** #1506 走向連線、箭頭與跨圖接續標示。點擊判斷只看穴位點，連線不會擋到。 */
    private void paintFlow(Graphics2D g, Rectangle r, double unit) {
        FlowGeometry geo = flowGeometry;
        if (geo.segs.isEmpty() && geo.tags.isEmpty()) {
            return;
        }
        java.awt.Shape oldClip = g.getClip();
        g.clipRect(r.x, r.y, r.width, r.height);
        g.setColor(FLOW);
        g.setStroke(new BasicStroke((float) Math.max(1.3, 1.6 * unit), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (FlowGeometry.Seg s : geo.segs) {
            double x1 = r.x + s.x1 * r.width;
            double y1 = r.y + s.y1 * r.height;
            double x2 = r.x + s.x2 * r.width;
            double y2 = r.y + s.y2 * r.height;
            g.draw(new java.awt.geom.Line2D.Double(x1, y1, x2, y2));
        }
        // 箭頭：每段夠長就在中間放一個；整張圖都沒有夠長的段時，只在最長那段放一個，至少看得出方向
        FlowGeometry.Seg longest = null;
        double longestLen = 0;
        boolean any = false;
        for (FlowGeometry.Seg s : geo.segs) {
            double len = Math.hypot((s.x2 - s.x1) * r.width, (s.y2 - s.y1) * r.height);
            if (len > longestLen) {
                longestLen = len;
                longest = s;
            }
            if (len >= FLOW_ARROW_MIN_PX) {
                arrowHead(g, r, s, unit);
                any = true;
            }
        }
        if (!any && longest != null && longestLen >= 8) {
            arrowHead(g, r, longest, unit);
        }
        g.setClip(oldClip);
        Font tagFont = UiFonts.chinesePlain(11);
        g.setFont(tagFont);
        FontMetrics fm = g.getFontMetrics();
        for (PlacedTag pt : placeTags(r, unit, fm)) {
            Rectangle box = pt.box;
            String text = pt.text;
            int bx = box.x;
            int by = box.y;
            int tw = box.width;
            int th = box.height;
            g.setColor(FLOW_TAG_BG);
            g.fillRoundRect(bx, by, tw, th, 6, 6);
            g.setColor(FLOW);
            g.setStroke(new BasicStroke(1f));
            g.drawRoundRect(bx, by, tw, th, 6, 6);
            g.setColor(new Color(40, 70, 130));
            g.drawString(text, bx + 4, by + fm.getAscent() + 1);
        }
    }

    /** 一個要畫出來的跨圖接續標示。 */
    static final class PlacedTag {
        final String text;
        final Rectangle box;

        PlacedTag(String text, Rectangle box) {
            this.text = text;
            this.box = box;
        }
    }

    /**
     * #1532 接續標示（「自背面」等）擺放：先放在朝圖邊那側，壓到穴位點或選取圈就換到另一側、上下或再往外移；
     * 怎麼放都會壓到點就不畫（點比標示重要）；彼此擠在一起時只畫一個。
     */
    List<PlacedTag> placeTags(Rectangle r, double unit, FontMetrics fm) {
        List<PlacedTag> out = new ArrayList<>();
        if (flowGeometry.tags.isEmpty() || r.width <= 0) {
            return out;
        }
        List<Rectangle> obstacles = dotBounds(r, unit);
        List<Rectangle> drawn = new ArrayList<>();
        for (FlowGeometry.Tag t : flowGeometry.tags) {
            String text = (t.outgoing ? t.text + " ›" : "‹ " + t.text);
            int tw = fm.stringWidth(text) + 8;
            int th = fm.getHeight() + 2;
            double ax = r.x + t.x * r.width;
            double ay = r.y + t.y * r.height;
            int[][] dirs = {{t.dx, t.dy}, {-t.dx, -t.dy}, {t.dy, t.dx}, {-t.dy, -t.dx}};
            Rectangle chosen = null;
            for (int gap : new int[]{7, 16, 28}) {
                for (int[] d : dirs) {
                    double cx = ax + d[0] * (tw / 2.0 + gap);
                    double cy = ay + d[1] * (th / 2.0 + gap);
                    int bx = (int) Math.round(Math.max(r.x + 1, Math.min(r.x + r.width - tw - 1, cx - tw / 2.0)));
                    int by = (int) Math.round(Math.max(r.y + 1, Math.min(r.y + r.height - th - 1, cy - th / 2.0)));
                    Rectangle box = new Rectangle(bx, by, tw, th);
                    if (!hits(box, obstacles) && !hits(box, drawn)) {
                        chosen = box;
                        break;
                    }
                }
                if (chosen != null) {
                    break;
                }
            }
            if (chosen == null) {
                continue;
            }
            drawn.add(chosen);
            out.add(new PlacedTag(text, chosen));
        }
        return out;
    }

    private static boolean hits(Rectangle box, List<Rectangle> others) {
        for (Rectangle o : others) {
            if (o.intersects(box)) {
                return true;
            }
        }
        return false;
    }

    /** 這張圖上所有亮著的點與選取圈佔的範圍（螢幕座標）。 */
    List<Rectangle> dotBounds(Rectangle r, double unit) {
        List<Rectangle> out = new ArrayList<>();
        double lr = litRadius(r.width, unit) + 1.5;
        for (AcupointData.Point p : lit) {
            if (p == selected) {
                continue;
            }
            for (AcupointData.Mark m : p.marks()) {
                if (m.on(viewId)) {
                    java.awt.Point s = screenPoint(m);
                    int e = (int) Math.ceil(lr);
                    out.add(new Rectangle(s.x - e, s.y - e, 2 * e, 2 * e));
                }
            }
        }
        if (selected != null) {
            double ring = selectedRing(r, unit) + 2 * unit;
            for (AcupointData.Mark m : selected.marks()) {
                if (m.on(viewId)) {
                    java.awt.Point s = screenPoint(m);
                    int e = (int) Math.ceil(ring);
                    out.add(new Rectangle(s.x - e, s.y - e, 2 * e, 2 * e));
                }
            }
        }
        return out;
    }

    /**
     * #1532 選取圈半徑：平常 8；同一張圖上這個穴位的兩點（左右對稱）靠很近時縮小，兩個圈不重疊，
     * 但至少比紅點大一圈看得出來。
     */
    double selectedRing(Rectangle r, double unit) {
        double ring = 8 * unit;
        if (selected == null) {
            return ring;
        }
        List<java.awt.Point> pts = new ArrayList<>();
        for (AcupointData.Mark m : selected.marks()) {
            if (m.on(viewId)) {
                pts.add(screenPoint(m));
            }
        }
        double minD = Double.MAX_VALUE;
        for (int i = 0; i < pts.size(); i++) {
            for (int j = i + 1; j < pts.size(); j++) {
                minD = Math.min(minD, pts.get(i).distance(pts.get(j)));
            }
        }
        if (minD < Double.MAX_VALUE) {
            // 外圈還有一圈白邊（+unit）與筆寬，留 2 單位空隙
            double fit = minD / 2 - 2.5 * unit;
            ring = Math.min(ring, Math.max(5.6 * unit, fit));
        }
        return ring;
    }

    private void arrowHead(Graphics2D g, Rectangle r, FlowGeometry.Seg s, double unit) {
        double x1 = r.x + s.x1 * r.width;
        double y1 = r.y + s.y1 * r.height;
        double x2 = r.x + s.x2 * r.width;
        double y2 = r.y + s.y2 * r.height;
        double len = Math.hypot(x2 - x1, y2 - y1);
        if (len < 1) {
            return;
        }
        double ux = (x2 - x1) / len;
        double uy = (y2 - y1) / len;
        double mx = (x1 + x2) / 2;
        double my = (y1 + y2) / 2;
        double size = Math.max(4.5, 5.5 * unit);
        double tipX = mx + ux * size * 0.6;
        double tipY = my + uy * size * 0.6;
        double baseX = mx - ux * size * 0.6;
        double baseY = my - uy * size * 0.6;
        java.awt.geom.Path2D.Double head = new java.awt.geom.Path2D.Double();
        head.moveTo(tipX, tipY);
        head.lineTo(baseX - uy * size * 0.5, baseY + ux * size * 0.5);
        head.lineTo(baseX + uy * size * 0.5, baseY - ux * size * 0.5);
        head.closePath();
        g.setColor(FLOW);
        g.fill(head);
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
