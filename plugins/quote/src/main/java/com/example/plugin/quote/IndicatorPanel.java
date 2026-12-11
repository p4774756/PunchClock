package com.example.plugin.quote;

import com.example.ui.CandyTheme;
import com.example.ui.ClassicBevel;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

/**
 * 「指標與說明」子分頁（#1690）：可捲動、分區的資訊格，每格有名稱、數值與一行白話說明，
 * 滑鼠移上去看完整說明。寬度夠時兩欄，窄時自動改一欄；文字自動換行，不截字。
 */
final class IndicatorPanel extends JPanel implements Scrollable {

    static final String SECTION_MARKET = "盤面與均線";
    static final String SECTION_VALUE = "估值與獲利";
    static final String SECTION_DIVIDEND = "股息與存股";
    static final String SECTION_CHIPS = "籌碼與營收（台股）";
    static final String LOADING = "讀取中…";
    static final String EMPTY_MESSAGE = "點一檔股票查看指標與說明";
    static final String INDEX_NOTE = "指數是一籃子股票的綜合表現，沒有單一公司的財報與股利，這區顯示 —。";
    static final String CHIPS_NOTE = "月營收與三大法人是證交所／櫃買公布的台股資料，其他市場與指數不提供，顯示 —。";
    static final String SOURCE_NOTE = "資料來源：Yahoo Finance、臺灣證券交易所與證券櫃檯買賣中心公開資料，可能有延遲；僅供參考，不構成投資建議。";
    /** 兩欄所需的最小寬度。 */
    static final int TWO_COLUMN_WIDTH = 520;
    static final int GAP = 6;
    static final int PAD = 8;

    private final Font nameFont = UiFonts.chineseBold(13);
    private final Font valueFont = UiFonts.chineseBold(13);
    private final Font briefFont = UiFonts.chinesePlain(12);
    private final Font headerFont = UiFonts.chineseBold(14);
    private final List<Card> cards = new ArrayList<>();

    IndicatorPanel() {
        setLayout(new GridFlow());
        setOpaque(true);
        setBackground(ClassicBevel.FACE);
        setBorder(BorderFactory.createEmptyBorder(PAD, PAD, PAD, PAD));
        showMessage(EMPTY_MESSAGE);
    }

    /** 沒有選股票或讀取失敗時，整頁只顯示一行說明。 */
    void showMessage(String message) {
        removeAll();
        cards.clear();
        add(new Note(message == null ? EMPTY_MESSAGE : message, true));
        revalidate();
        repaint();
    }

    /**
     * 依目前資料重畫。
     * @param d 日 K 資料（可為 null：顯示讀取中）
     * @param f 基本面（null 且 loading：顯示讀取中；null 且不 loading：全部「—」）
     */
    void update(String symbol, String title, ChartData d, Fundamentals f, boolean loading) {
        removeAll();
        cards.clear();
        String currency = d == null ? "" : d.currency;
        boolean index = symbol != null && symbol.startsWith("^");
        boolean taiwan = Symbols.isTaiwan(symbol);
        Fundamentals fu = f == null ? Fundamentals.EMPTY : f;
        boolean waitInfo = loading && f == null && !index;

        add(new Note(title == null ? "" : title, UiFonts.chineseBold(15), CandyTheme.INK));

        add(new Header(SECTION_MARKET));
        String chartWait = d == null ? LOADING : null;
        double[] day = Indicators.dayRange(d);
        double[] r52 = Indicators.range52(d);
        double pos = Indicators.position52(d);
        card(MetricText.DAY_RANGE, chartWait != null ? chartWait : MetricText.priceRange(day[0], day[1], currency), "");
        card(MetricText.VOLUME, chartWait != null ? chartWait : MetricText.volume(Indicators.dayVolume(d), symbol), "");
        card(MetricText.RANGE_52, chartWait != null ? chartWait : MetricText.priceRange(r52[0], r52[1], currency), "");
        card(MetricText.POSITION_52, chartWait != null ? chartWait : (MetricText.missing(pos) ? MetricText.DASH
                : MetricText.PCT.format(pos) + "%"), MetricText.positionHint(pos));
        double price = d == null ? Double.NaN : d.price;
        double[] ma = new double[Indicators.MA_DAYS.length];
        MetricText.Metric[] maMetric = {MetricText.MA5, MetricText.MA20, MetricText.MA60};
        for (int i = 0; i < ma.length; i++) {
            ma[i] = d == null ? Double.NaN : Indicators.lastMovingAverage(d.candles, Indicators.MA_DAYS[i]);
            card(maMetric[i], chartWait != null ? chartWait : MetricText.price(ma[i], currency), MetricText.maHint(price, ma[i]));
        }
        String align = MetricText.alignmentHint(ma[0], ma[1], ma[2]);
        if (!align.isEmpty()) {
            add(new Note(align, false));
        }

        add(new Header(SECTION_VALUE));
        if (index) {
            add(new Note(INDEX_NOTE, false));
        }
        String cur = fu.currency.isEmpty() ? currency : fu.currency;
        String peHint = taiwan && !fu.valuationDate.isEmpty() && !MetricText.missing(fu.pe) ? "資料日 " + fu.valuationDate + "。" : "";
        card(MetricText.MARKET_CAP, waitInfo ? LOADING : MetricText.money(fu.marketCap, cur), "");
        card(MetricText.PE, waitInfo ? LOADING : MetricText.ratio(fu.pe), peHint);
        card(MetricText.EPS, waitInfo ? LOADING : MetricText.perShare(fu.eps, cur), "");
        card(MetricText.PB, waitInfo ? LOADING : MetricText.ratio(fu.pb), "");
        card(MetricText.ROE, waitInfo ? LOADING : MetricText.percent(fu.roe), "");

        add(new Header(SECTION_DIVIDEND));
        if (index) {
            add(new Note(INDEX_NOTE, false));
        }
        card(MetricText.YIELD, waitInfo ? LOADING : MetricText.percent(fu.dividendYield), "");
        card(MetricText.DIVIDEND, waitInfo ? LOADING : MetricText.perShare(fu.dividendPerShare, cur), "");
        card(MetricText.EX_DIVIDEND, waitInfo ? LOADING : MetricText.text(fu.exDividendDate), "");

        add(new Header(SECTION_CHIPS));
        if (!taiwan) {
            add(new Note(CHIPS_NOTE, false));
        }
        boolean waitChips = waitInfo && taiwan;
        card(MetricText.REVENUE, waitChips ? LOADING : MetricText.signedPercent(fu.revenueYoY),
                fu.revenueMonth.isEmpty() || MetricText.missing(fu.revenueYoY) ? "" : "資料月份 " + fu.revenueMonth + "。");
        card(MetricText.INSTITUTIONAL, waitChips ? LOADING : MetricText.institutional(fu.institutionalNet),
                fu.institutionalDate.isEmpty() || MetricText.missing(fu.institutionalNet) ? "" : "資料日 " + fu.institutionalDate + "。");

        add(new Note(SOURCE_NOTE, false));
        revalidate();
        repaint();
    }

    private void card(MetricText.Metric m, String value, String hint) {
        Card c = new Card(m, value == null || value.isEmpty() ? MetricText.DASH : value, hint);
        cards.add(c);
        add(c);
    }

    // ---- 測試用 ----

    /** 某個指標格目前顯示的數值；找不到回 null。 */
    String valueForTest(String metricName) {
        for (Card c : cards) {
            if (c.metric.name.equals(metricName)) {
                return c.value.getText();
            }
        }
        return null;
    }

    String briefForTest(String metricName) {
        for (Card c : cards) {
            if (c.metric.name.equals(metricName)) {
                return c.brief.getText();
            }
        }
        return null;
    }

    List<JComponent> cardsForTest() {
        return new ArrayList<>(cards);
    }

    /** 全部看得到的文字（含標題與說明），測試檢查用詞與不出現 null／NaN。 */
    String allTextForTest() {
        StringBuilder sb = new StringBuilder();
        for (Component c : getComponents()) {
            if (c instanceof Card) {
                Card k = (Card) c;
                sb.append(k.name.getText()).append('|').append(k.value.getText()).append('|').append(k.brief.getText()).append('\n');
            } else if (c instanceof Header) {
                sb.append(((Header) c).getText()).append('\n');
            } else if (c instanceof Note) {
                sb.append(((Note) c).getText()).append('\n');
            }
        }
        return sb.toString();
    }

    int columnsForTest() {
        return columns(getWidth());
    }

    static int columns(int width) {
        return width >= TWO_COLUMN_WIDTH ? 2 : 1;
    }

    // ---- Scrollable ----

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) {
        return 18;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) {
        return Math.max(18, r.height - 36);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() instanceof JViewport && getParent().getHeight() > getPreferredSize().height;
    }

    // ---- 元件 ----

    private interface Flow {
        /** 整列（標題、說明）或格子。 */
        boolean fullRow();

        int heightFor(int width);
    }

    private static JTextArea wrapText(String s, Font f, Color fg) {
        JTextArea t = new JTextArea(s);
        t.setFont(f);
        t.setForeground(fg);
        t.setLineWrap(true);
        t.setWrapStyleWord(false);
        t.setEditable(false);
        t.setFocusable(false);
        t.setOpaque(false);
        t.setBorder(BorderFactory.createEmptyBorder());
        t.setMargin(new Insets(0, 0, 0, 0));
        return t;
    }

    private static int textHeight(JTextArea t, int width) {
        t.setSize(Math.max(1, width), Short.MAX_VALUE);
        return t.getPreferredSize().height;
    }

    private final class Header extends JLabel implements Flow {
        Header(String text) {
            super(text);
            setFont(headerFont);
            setForeground(CandyTheme.PINK);
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0),
                    BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, CandyTheme.EDGE),
                            BorderFactory.createEmptyBorder(0, 2, 3, 2))));
        }

        @Override
        public boolean fullRow() {
            return true;
        }

        @Override
        public int heightFor(int width) {
            return getPreferredSize().height;
        }
    }

    private final class Note extends JPanel implements Flow {
        private final JTextArea text;

        Note(String s, boolean big) {
            this(s, big ? UiFonts.chinesePlain(13) : UiFonts.chinesePlain(12), CandyTheme.MUTED);
        }

        Note(String s, Font font, Color fg) {
            super(null);
            setOpaque(false);
            text = wrapText(s, font, fg);
            add(text);
        }

        String getText() {
            return text.getText();
        }

        @Override
        public boolean fullRow() {
            return true;
        }

        @Override
        public int heightFor(int width) {
            return textHeight(text, width - 4) + 4;
        }

        @Override
        public void doLayout() {
            text.setBounds(2, 2, getWidth() - 4, Math.max(0, getHeight() - 4));
        }
    }

    /** 一個指標格：上排名稱（左）與數值（右，太窄就換到下一行），下面一行白話說明。 */
    private final class Card extends JPanel implements Flow {
        final MetricText.Metric metric;
        final JLabel name;
        final JLabel value;
        final JTextArea brief;

        Card(MetricText.Metric m, String v, String hint) {
            super(null);
            this.metric = m;
            setOpaque(true);
            setBackground(Color.WHITE);
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(CandyTheme.EDGE),
                    BorderFactory.createEmptyBorder(5, 8, 6, 8)));
            name = new JLabel(m.name);
            name.setFont(nameFont);
            name.setForeground(CandyTheme.INK);
            value = new JLabel(v);
            value.setFont(valueFont);
            value.setForeground(MetricText.DASH.equals(v) || LOADING.equals(v) ? CandyTheme.MUTED : CandyTheme.INK);
            String b = (hint == null || hint.isEmpty() ? "" : hint) + m.brief;
            brief = wrapText(b, briefFont, CandyTheme.MUTED);
            String tip = "<html><div style='width:300px'><b>" + m.name + "</b><br>" + m.brief + "<br><br>" + m.detail + "</div></html>";
            setToolTipText(tip);
            name.setToolTipText(tip);
            value.setToolTipText(tip);
            brief.setToolTipText(tip);
            add(name);
            add(value);
            add(brief);
        }

        @Override
        public boolean fullRow() {
            return false;
        }

        private boolean stacked(int inner) {
            return name.getPreferredSize().width + 12 + value.getPreferredSize().width > inner;
        }

        @Override
        public int heightFor(int width) {
            Insets in = getInsets();
            int inner = Math.max(1, width - in.left - in.right);
            int top = stacked(inner) ? name.getPreferredSize().height + value.getPreferredSize().height
                    : Math.max(name.getPreferredSize().height, value.getPreferredSize().height);
            return in.top + top + 3 + textHeight(brief, inner) + in.bottom;
        }

        @Override
        public void doLayout() {
            Insets in = getInsets();
            int inner = Math.max(1, getWidth() - in.left - in.right);
            Dimension np = name.getPreferredSize();
            Dimension vp = value.getPreferredSize();
            int y = in.top;
            if (stacked(inner)) {
                name.setBounds(in.left, y, inner, np.height);
                y += np.height;
                value.setBounds(in.left, y, inner, vp.height);
                value.setHorizontalAlignment(JLabel.LEFT);
                y += vp.height;
            } else {
                int h = Math.max(np.height, vp.height);
                name.setBounds(in.left, y, np.width, h);
                value.setBounds(in.left + inner - vp.width, y, vp.width, h);
                value.setHorizontalAlignment(JLabel.RIGHT);
                y += h;
            }
            y += 3;
            brief.setBounds(in.left, y, inner, textHeight(brief, inner));
        }
    }

    /** 標題／說明佔整列，格子依寬度排成一或兩欄；同一列的格子等高。 */
    private final class GridFlow implements LayoutManager {
        @Override
        public void addLayoutComponent(String name, Component comp) {
        }

        @Override
        public void removeLayoutComponent(Component comp) {
        }

        private int width(Container parent) {
            int w = parent.getWidth();
            if (parent.getParent() instanceof JViewport && parent.getParent().getWidth() > 0) {
                w = parent.getParent().getWidth();
            }
            return w > 0 ? w : 600;
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            int w = width(parent);
            return new Dimension(Math.min(w, 600), place(parent, w, false));
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            return new Dimension(200, 100);
        }

        @Override
        public void layoutContainer(Container parent) {
            place(parent, parent.getWidth() > 0 ? parent.getWidth() : width(parent), true);
        }

        /** 排版（apply=false 只算高度）。 */
        private int place(Container parent, int width, boolean apply) {
            Insets in = parent.getInsets();
            int inner = Math.max(1, width - in.left - in.right);
            int cols = columns(width);
            int cellW = cols == 1 ? inner : (inner - GAP * (cols - 1)) / cols;
            int y = in.top;
            List<Component> row = new ArrayList<>();
            for (Component c : parent.getComponents()) {
                Flow f = (Flow) c;
                if (f.fullRow()) {
                    y = flushRow(row, in.left, y, cellW, apply);
                    int h = f.heightFor(inner);
                    if (apply) {
                        c.setBounds(in.left, y, inner, h);
                    }
                    y += h + GAP;
                } else {
                    row.add(c);
                    if (row.size() == cols) {
                        y = flushRow(row, in.left, y, cellW, apply);
                    }
                }
            }
            y = flushRow(row, in.left, y, cellW, apply);
            return y - GAP + in.bottom;
        }

        private int flushRow(List<Component> row, int x0, int y, int cellW, boolean apply) {
            if (row.isEmpty()) {
                return y;
            }
            int h = 0;
            for (Component c : row) {
                h = Math.max(h, ((Flow) c).heightFor(cellW));
            }
            if (apply) {
                int x = x0;
                for (Component c : row) {
                    c.setBounds(x, y, cellW, h);
                    x += cellW + GAP;
                }
            }
            row.clear();
            return y + h + GAP;
        }
    }
}
