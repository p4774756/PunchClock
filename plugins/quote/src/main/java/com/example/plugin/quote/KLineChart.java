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
        this.gmtOffset = gmtOffset;
        this.period = period;
        this.message = candles.isEmpty() ? "沒有資料" : null;
        this.hover = -1;
        repaint();
    }

    void setMessage(String message) {
        this.message = message;
        this.candles = new ArrayList<>();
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
    private static final int TOP = 24;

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
        int volH = Math.max(30, (h - TOP) / 4);
        int priceTop = TOP;
        int priceBottom = h - volH - 22;
        int volTop = priceBottom + 8;
        int volBottom = h - 16;
        int n = candles.size();
        barW = Math.max(MIN_BAR, Math.min(MAX_BAR, w / Math.max(1, Math.min(n, 120))));
        int visible = Math.max(1, Math.min(n, w / barW));
        first = n - visible;
        double hi = -Double.MAX_VALUE;
        double lo = Double.MAX_VALUE;
        long vmax = 1;
        for (int i = first; i < n; i++) {
            Candle c = candles.get(i);
            hi = Math.max(hi, c.high);
            lo = Math.min(lo, c.low);
            vmax = Math.max(vmax, c.volume);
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
        // 滑鼠所在那根
        int show = hover >= first && hover < n ? hover : n - 1;
        if (hover >= first && hover < n) {
            int cx = LEFT + (hover - first) * barW + barW / 2;
            g.setColor(new Color(0, 0, 128, 90));
            g.drawLine(cx, priceTop, cx, volBottom);
        }
        Candle c = candles.get(show);
        String date = Candles.localDate(c.time, gmtOffset).format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        DecimalFormat f = priceFormat(c.high);
        String text = date + "  開 " + f.format(c.open) + "  高 " + f.format(c.high) + "  低 " + f.format(c.low)
                + "  收 " + f.format(c.close) + "  量 " + volumeText(c.volume);
        g.setFont(info);
        g.setColor(c.up() ? UP : (c.down() ? DOWN : CandyTheme.INK));
        g.drawString(text, LEFT, 16);
        g.dispose();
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
