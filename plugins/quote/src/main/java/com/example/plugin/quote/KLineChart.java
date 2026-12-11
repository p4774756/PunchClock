package com.example.plugin.quote;

import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.DecimalFormat;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** K 線圖（#1546）：蠟燭圖＋成交量，紅漲綠跌；滑鼠移上顯示當根開高低收量。 */
public final class KLineChart extends JComponent {

    static final Color UP = new Color(200, 0, 0);
    static final Color DOWN = new Color(0, 128, 0);
    static final Color FLAT = new Color(96, 96, 96);
    private static final Color GRID = new Color(224, 224, 224);
    private static final int MIN_BAR = 3;
    private static final int MAX_BAR = 14;

    private List<Candle> candles = new ArrayList<>();
    private int gmtOffset;
    private Candles.Period period = Candles.Period.DAY;
    private String message = "點一檔股票查看 K 線";
    private int hover = -1;
    private int first;
    private int barW = 8;
    /** 均線（#1690）：MA5／MA20／MA60，顏色在白底上對比都 ≥ 4.5。 */
    static final Color[] MA_COLORS = {new Color(176, 84, 0), new Color(0, 90, 190), new Color(130, 0, 150)};
    private final boolean[] maOn = {true, true, true};
    private double[][] ma = new double[Indicators.MA_DAYS.length][0];

    public KLineChart() {
        setOpaque(true);
        setBackground(Color.WHITE);
        setPreferredSize(new Dimension(400, 220));
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int i = indexAt(e.getX());
                if (i != hover) {
                    hover = i;
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (hover >= 0) {
                    hover = -1;
                    repaint();
                }
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
    }

    void setData(List<Candle> candles, int gmtOffset, Candles.Period period) {
        this.candles = new ArrayList<>(candles);
        for (int i = 0; i < ma.length; i++) {
            ma[i] = Indicators.movingAverage(this.candles, Indicators.MA_DAYS[i]);
        }
        this.gmtOffset = gmtOffset;
        this.period = period;
        this.message = candles.isEmpty() ? "沒有資料" : null;
        this.hover = -1;
        repaint();
    }

    /** 勾選／取消疊加第 i 條均線（0＝MA5、1＝MA20、2＝MA60）。 */
    void setMaVisible(int i, boolean on) {
        if (i >= 0 && i < maOn.length && maOn[i] != on) {
            maOn[i] = on;
            repaint();
        }
    }

    boolean maVisible(int i) {
        return i >= 0 && i < maOn.length && maOn[i];
    }

    /** 最後一根的均線值（測試用）。 */
    double lastMaForTest(int i) {
        return ma[i].length == 0 ? Double.NaN : ma[i][ma[i].length - 1];
    }

    void setMessage(String message) {
        this.message = message;
        this.candles = new ArrayList<>();
        for (int i = 0; i < ma.length; i++) {
            ma[i] = new double[0];
        }
        this.hover = -1;
        repaint();
    }

    String messageForTest() {
        return message;
    }

    int candleCountForTest() {
        return candles.size();
    }

    void hoverForTest(int indexFromEnd) {
        hover = Math.max(0, candles.size() - 1 - indexFromEnd);
        repaint();
    }

    private static final int LEFT = 8;
    private static final int RIGHT_AXIS = 64;
    private static final int LINE_H = 15;

    private int plotRight() {
        return getWidth() - RIGHT_AXIS;
    }

    private int indexAt(int x) {
        if (candles.isEmpty() || x < LEFT || x > plotRight()) {
            return -1;
        }
        int i = first + (x - LEFT) / barW;
        return i >= 0 && i < candles.size() ? i : -1;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font small = UiFonts.latinPlain(11);
        Font info = UiFonts.chinesePlain(12);
        if (message != null || candles.isEmpty()) {
            g.setFont(UiFonts.chinesePlain(13));
            g.setColor(CandyTheme.MUTED);
            String s = message == null ? "沒有資料" : message;
            FontMetrics fm = g.getFontMetrics();
            g.drawString(s, (getWidth() - fm.stringWidth(s)) / 2, getHeight() / 2);
            g.dispose();
            return;
        }
        int w = plotRight() - LEFT;
        int h = getHeight();
        int n = candles.size();
        barW = Math.max(MIN_BAR, Math.min(MAX_BAR, w / Math.max(1, Math.min(n, 120))));
        int visible = Math.max(1, Math.min(n, w / barW));
        first = n - visible;
        // 頂部說明：當根開高低收量＋均線值；寬度不夠就換行，不截字
        int show = hover >= first && hover < n ? hover : n - 1;
        Candle sc = candles.get(show);
        DecimalFormat f = priceFormat(sc.high);
        Color tone = sc.up() ? UP : (sc.down() ? DOWN : CandyTheme.INK);
        List<Object[]> tokens = new ArrayList<>();
        tokens.add(new Object[] {Candles.localDate(sc.time, gmtOffset).format(DateTimeFormatter.ofPattern("yyyy/MM/dd")), tone});
        tokens.add(new Object[] {"開 " + f.format(sc.open), tone});
        tokens.add(new Object[] {"高 " + f.format(sc.high), tone});
        tokens.add(new Object[] {"低 " + f.format(sc.low), tone});
        tokens.add(new Object[] {"收 " + f.format(sc.close), tone});
        tokens.add(new Object[] {"量 " + volumeText(sc.volume), tone});
        List<Object[]> maTokens = new ArrayList<>();
        for (int i = 0; i < ma.length; i++) {
            if (maOn[i] && show < ma[i].length) {
                double v = ma[i][show];
                maTokens.add(new Object[] {"MA" + Indicators.MA_DAYS[i] + " " + (Double.isNaN(v) ? "—" : f.format(v)), MA_COLORS[i]});
            }
        }
        g.setFont(info);
        FontMetrics im = g.getFontMetrics();
        List<List<Object[]>> lines = wrap(tokens, im, getWidth() - LEFT - 4);
        if (!maTokens.isEmpty()) {
            lines.addAll(wrap(maTokens, im, getWidth() - LEFT - 4));
        }
        int headerH = 8 + lines.size() * LINE_H;
        int volH = Math.max(30, (h - headerH) / 4);
        int priceTop = headerH;
        int priceBottom = h - volH - 22;
        int volTop = priceBottom + 8;
        int volBottom = h - 16;
        double hi = -Double.MAX_VALUE;
        double lo = Double.MAX_VALUE;
        long vmax = 1;
        for (int i = first; i < n; i++) {
            Candle c = candles.get(i);
            hi = Math.max(hi, c.high);
            lo = Math.min(lo, c.low);
            vmax = Math.max(vmax, c.volume);
            for (int k = 0; k < ma.length; k++) {
                if (maOn[k] && i < ma[k].length && !Double.isNaN(ma[k][i])) {
                    hi = Math.max(hi, ma[k][i]);
                    lo = Math.min(lo, ma[k][i]);
                }
            }
        }
        if (hi <= lo) {
            hi = lo + 1;
        }
        double pad = (hi - lo) * 0.05;
        hi += pad;
        lo -= pad;
        // 格線與右側價格刻度
        g.setFont(small);
        FontMetrics sm = g.getFontMetrics();
        DecimalFormat pf = priceFormat(hi);
        for (int k = 0; k <= 4; k++) {
            int y = priceTop + (priceBottom - priceTop) * k / 4;
            g.setColor(GRID);
            g.drawLine(LEFT, y, plotRight(), y);
            double val = hi - (hi - lo) * k / 4;
            g.setColor(CandyTheme.MUTED);
            g.drawString(pf.format(val), plotRight() + 4, y + sm.getAscent() / 2 - 1);
        }
        g.setColor(GRID);
        g.drawLine(LEFT, volBottom, plotRight(), volBottom);
        g.setColor(CandyTheme.EDGE);
        g.drawRect(LEFT - 1, priceTop - 1, w + 1, priceBottom - priceTop + 2);
        // 日期刻度（約每 80px 一個）
        DateTimeFormatter df = period == Candles.Period.DAY ? DateTimeFormatter.ofPattern("MM/dd")
                : DateTimeFormatter.ofPattern("yyyy/MM");
        int lastLabelX = -1000;
        g.setColor(CandyTheme.MUTED);
        for (int i = first; i < n; i++) {
            int x = LEFT + (i - first) * barW;
            if (x - lastLabelX >= 80) {
                String s = Candles.localDate(candles.get(i).time, gmtOffset).format(df);
                if (x + sm.stringWidth(s) <= plotRight()) {
                    g.drawString(s, x, h - 3);
                    lastLabelX = x;
                }
            }
        }
        // 蠟燭與量
        g.setStroke(new BasicStroke(1f));
        for (int i = first; i < n; i++) {
            Candle c = candles.get(i);
            int x = LEFT + (i - first) * barW;
            int cx = x + barW / 2;
            Color col = c.up() ? UP : (c.down() ? DOWN : FLAT);
            int yH = y(c.high, hi, lo, priceTop, priceBottom);
            int yL = y(c.low, hi, lo, priceTop, priceBottom);
            int yO = y(c.open, hi, lo, priceTop, priceBottom);
            int yC = y(c.close, hi, lo, priceTop, priceBottom);
            g.setColor(col);
            g.drawLine(cx, yH, cx, yL);
            int bw = Math.max(1, barW - 2);
            int top = Math.min(yO, yC);
            int bh = Math.max(1, Math.abs(yO - yC));
            g.fillRect(cx - bw / 2, top, bw, bh);
            int vh = (int) Math.round((double) c.volume / vmax * (volBottom - volTop));
            g.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 150));
            g.fillRect(cx - bw / 2, volBottom - vh, bw, vh);
        }
        // 均線
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(1.6f));
        for (int k = 0; k < ma.length; k++) {
            if (!maOn[k]) {
                continue;
            }
            g.setColor(MA_COLORS[k]);
            int px = Integer.MIN_VALUE;
            int py = 0;
            for (int i = first; i < n && i < ma[k].length; i++) {
                double v = ma[k][i];
                if (Double.isNaN(v)) {
                    px = Integer.MIN_VALUE;
                    continue;
                }
                int x = LEFT + (i - first) * barW + barW / 2;
                int yy = y(v, hi, lo, priceTop, priceBottom);
                if (px != Integer.MIN_VALUE) {
                    g.drawLine(px, py, x, yy);
                }
                px = x;
                py = yy;
            }
        }
        g.setStroke(new BasicStroke(1f));
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        // 滑鼠所在那根
        if (hover >= first && hover < n) {
            int cx = LEFT + (hover - first) * barW + barW / 2;
            g.setColor(new Color(0, 0, 128, 90));
            g.drawLine(cx, priceTop, cx, volBottom);
        }
        g.setFont(info);
        int ly = 4 + im.getAscent();
        for (List<Object[]> line : lines) {
            int x = LEFT;
            for (Object[] t : line) {
                g.setColor((Color) t[1]);
                g.drawString((String) t[0], x, ly);
                x += im.stringWidth((String) t[0]) + GAP_TOKEN;
            }
            ly += LINE_H;
        }
        g.dispose();
    }

    private static final int GAP_TOKEN = 10;

    /** 依寬度把字串段落換行。 */
    static List<List<Object[]>> wrap(List<Object[]> tokens, FontMetrics fm, int width) {
        List<List<Object[]>> lines = new ArrayList<>();
        List<Object[]> cur = new ArrayList<>();
        int x = 0;
        for (Object[] t : tokens) {
            int tw = fm.stringWidth((String) t[0]);
            if (!cur.isEmpty() && x + tw > width) {
                lines.add(cur);
                cur = new ArrayList<>();
                x = 0;
            }
            cur.add(t);
            x += tw + GAP_TOKEN;
        }
        if (!cur.isEmpty()) {
            lines.add(cur);
        }
        return lines;
    }

    private static int y(double v, double hi, double lo, int top, int bottom) {
        return top + (int) Math.round((hi - v) / (hi - lo) * (bottom - top));
    }

    static DecimalFormat priceFormat(double magnitude) {
        return new DecimalFormat(magnitude >= 100_000 ? "#,##0" : magnitude >= 1000 ? "#,##0.0" : (magnitude >= 10 ? "#,##0.00" : "0.000"));
    }

    /** 成交量：台股習慣張數不在這裡換算，只縮寫成 萬／億。 */
    static String volumeText(long v) {
        if (v >= 100_000_000L) {
            return new DecimalFormat("0.00").format(v / 100_000_000.0) + " 億";
        }
        if (v >= 10_000L) {
            return new DecimalFormat("#,##0").format(v / 10_000.0) + " 萬";
        }
        return String.valueOf(v);
    }
}
