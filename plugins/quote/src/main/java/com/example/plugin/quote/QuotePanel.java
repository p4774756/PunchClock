package com.example.plugin.quote;

import com.example.ui.CandyButton;
import com.example.ui.CandyTextField;
import com.example.ui.CandyTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.HierarchyEvent;
import java.text.DecimalFormat;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;

/**
 * 「行情」分頁（#1546）：自選清單（代號、名稱、現價、漲跌、漲跌幅、資料時間）＋ K 線（日／週／月）。
 * 只在分頁看得到時抓資料：開盤中約 45 秒一次，全部收盤就停；失敗安靜顯示在狀態列並退避重試。
 * 不跳窗、不搶焦點、不出聲。
 */
public final class QuotePanel extends JPanel {

    static final String ADD_LABEL = "加入";
    static final String REMOVE_LABEL = "移除";
    static final String UP_LABEL = "上移";
    static final String DOWN_LABEL = "下移";
    static final String REFRESH_LABEL = "重新整理";
    static final String INPUT_HINT = "代號，例如 2330 或 AAPL";
    static final int POLL_MS = 45_000;
    static final int MAX_BACKOFF_MS = 300_000;

    private final Watchlist watchlist;
    private final QuoteSource source;
    private final LongSupplier clock;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "quote");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, ChartData> quotes = new HashMap<>();
    private final Map<String, String> errors = new HashMap<>();
    private final RowModel model = new RowModel();
    private final JTable table = new JTable(model);
    private final HintField input = new HintField(INPUT_HINT, 12);
    private final JLabel status = new JLabel(" ");
    private final JLabel chartTitle = new JLabel(" ");
    private final KLineChart chart = new KLineChart();
    private final CandyButton[] periodButtons = new CandyButton[Candles.Period.values().length];
    private final Timer timer;
    private Candles.Period period = Candles.Period.DAY;
    private int failures;
    private boolean refreshing;
    private int chartGeneration;
    private long lastRefreshSec = -1;
    private boolean lastAnyOpen;

    public QuotePanel(Watchlist watchlist, QuoteSource source) {
        this(watchlist, source, () -> System.currentTimeMillis() / 1000L);
    }

    QuotePanel(Watchlist watchlist, QuoteSource source, LongSupplier clock) {
        super(new BorderLayout(0, 6));
        this.watchlist = watchlist;
        this.source = source;
        this.clock = clock;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 4));
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);

        input.setFont(main);
        input.addActionListener(e -> addSymbol());
        CandyButton add = button(ADD_LABEL, CandyButton.Variant.PRIMARY, bold, "加入自選（台股輸入代號即可，會自動判斷上市或上櫃）");
        CandyButton remove = button(REMOVE_LABEL, CandyButton.Variant.SECONDARY, bold, "從自選移除選取的那一檔");
        CandyButton up = button(UP_LABEL, CandyButton.Variant.SECONDARY, bold, "往上移一格");
        CandyButton down = button(DOWN_LABEL, CandyButton.Variant.SECONDARY, bold, "往下移一格");
        CandyButton refresh = button(REFRESH_LABEL, CandyButton.Variant.SECONDARY, bold, "重新抓取報價");
        add.addActionListener(e -> addSymbol());
        remove.addActionListener(e -> removeSelected());
        up.addActionListener(e -> moveSelected(-1));
        down.addActionListener(e -> moveSelected(1));
        refresh.addActionListener(e -> refreshQuotes(true));

        JPanel bar = new JPanel(new BorderLayout(6, 0));
        bar.setOpaque(false);
        JPanel barLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        barLeft.setOpaque(false);
        input.setPreferredSize(new Dimension(170, add.getPreferredSize().height));
        barLeft.add(input);
        barLeft.add(add);
        barLeft.add(remove);
        barLeft.add(up);
        barLeft.add(down);
        bar.add(barLeft, BorderLayout.CENTER);
        JPanel barRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        barRight.setOpaque(false);
        barRight.add(refresh);
        bar.add(barRight, BorderLayout.EAST);

        table.setRowHeight(24);
        table.setFont(main);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setBackground(CandyTheme.FIELD);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setFont(bold);
        table.getTableHeader().setReorderingAllowed(false);
        table.setDefaultRenderer(Object.class, new CellRenderer(main));
        int[] widths = {70, 190, 80, 80, 80, 120};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                loadChart();
            }
        });
        JScrollPane ts = new JScrollPane(table);
        ts.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        ts.getViewport().setBackground(CandyTheme.FIELD);
        ts.setMinimumSize(new Dimension(100, 80));

        JPanel list = PanelFactory.createGroupPanel("自選", bold);
        list.setLayout(new BorderLayout(0, 6));
        list.add(bar, BorderLayout.NORTH);
        list.add(ts, BorderLayout.CENTER);
        status.setFont(UiFonts.chinesePlain(12));
        status.setForeground(CandyTheme.MUTED);
        list.add(status, BorderLayout.SOUTH);

        JPanel chartBox = PanelFactory.createGroupPanel("K 線", bold);
        chartBox.setLayout(new BorderLayout(0, 6));
        JPanel chartBar = new JPanel(new BorderLayout(6, 0));
        chartBar.setOpaque(false);
        chartTitle.setFont(bold);
        chartBar.add(chartTitle, BorderLayout.CENTER);
        JPanel periods = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        periods.setOpaque(false);
        for (Candles.Period p : Candles.Period.values()) {
            CandyButton b = new CandyButton(p.label, CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
            b.setFont(bold);
            b.setFocusable(false);
            b.setToolTipText("切換成" + p.label);
            b.addActionListener(e -> setPeriod(p));
            periodButtons[p.ordinal()] = b;
            periods.add(b);
        }
        chartBar.add(periods, BorderLayout.EAST);
        chartBox.add(chartBar, BorderLayout.NORTH);
        chart.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        chartBox.add(chart, BorderLayout.CENTER);
        chartBox.setMinimumSize(new Dimension(100, 160));
        updatePeriodButtons();

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, list, chartBox);
        split.setResizeWeight(0.42);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setOpaque(false);
        split.setContinuousLayout(true);
        split.setDividerSize(6);
        add(split, BorderLayout.CENTER);
        setPreferredSize(new Dimension(640, 480));

        timer = new Timer(POLL_MS, e -> {
            if (isShowing()) {
                refreshQuotes(false);
            } else {
                ((Timer) e.getSource()).stop();
            }
        });
        timer.setRepeats(true);
        // 只在看得到時輪詢：顯示時立刻抓一次並開始計時，隱藏就停
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (isShowing()) {
                    // 很快切回來（15 秒內剛抓過）就不重抓，只恢復盤中輪詢
                    long now = clock.getAsLong();
                    if (lastRefreshSec >= 0 && now - lastRefreshSec < 15) {
                        scheduleNext(lastAnyOpen);
                    } else {
                        refreshQuotes(false);
                    }
                } else {
                    timer.stop();
                }
            }
        });
        model.reload();
        status.setText(watchlist.list().isEmpty() ? "輸入代號加入自選，例如 2330、0050、AAPL" : " ");
    }

    private static CandyButton button(String text, CandyButton.Variant v, Font f, String tip) {
        CandyButton b = new CandyButton(text, v, CandyButton.Size.COMPACT);
        b.setFont(f);
        b.setToolTipText(tip);
        b.setFocusable(false);
        return b;
    }

    // ---- 自選清單 ----

    private String selectedSymbol() {
        int i = table.getSelectedRow();
        List<String> l = watchlist.list();
        return i >= 0 && i < l.size() ? l.get(i) : null;
    }

    void addSymbol() {
        String raw = input.getText().trim();
        List<String> cands = Symbols.candidates(raw);
        if (cands.isEmpty()) {
            status.setText(raw.isEmpty() ? "請先輸入代號" : "看不懂這個代號：" + raw);
            return;
        }
        for (String c : cands) {
            if (watchlist.contains(c)) {
                status.setText(Symbols.display(c) + " 已在自選裡");
                selectSymbol(c);
                return;
            }
        }
        status.setText("查詢 " + raw + "…");
        submit(() -> {
            ChartData found = null;
            String err = null;
            for (String c : cands) {
                try {
                    found = source.daily(c, "5d");
                    break;
                } catch (ChartData.NotFoundException nf) {
                    err = "查無此代號：" + raw;
                } catch (Exception ex) {
                    err = quietError(ex);
                    break;
                }
            }
            ChartData f = found;
            String e = err;
            SwingUtilities.invokeLater(() -> {
                if (f == null) {
                    status.setText(e == null ? "查無此代號：" + raw : e);
                    return;
                }
                String sym = f.symbol.isEmpty() ? cands.get(0) : f.symbol;
                if (watchlist.add(sym)) {
                    quotes.put(sym, f);
                    errors.remove(sym);
                    model.reload();
                    input.setText("");
                    status.setText("已加入 " + Symbols.display(sym) + " " + f.name);
                    selectSymbol(sym);
                } else {
                    status.setText(Symbols.display(sym) + " 已在自選裡");
                }
            });
        });
    }

    private void selectSymbol(String sym) {
        int i = watchlist.list().indexOf(sym);
        if (i >= 0) {
            table.setRowSelectionInterval(i, i);
        }
    }

    private void removeSelected() {
        String s = selectedSymbol();
        if (s == null) {
            return;
        }
        watchlist.remove(s);
        quotes.remove(s);
        errors.remove(s);
        model.reload();
        chart.setMessage("點一檔股票查看 K 線");
        chartTitle.setText(" ");
        status.setText("已移除 " + Symbols.display(s));
    }

    private void moveSelected(int delta) {
        String s = selectedSymbol();
        if (s == null) {
            return;
        }
        int j = watchlist.move(s, delta);
        model.reload();
        if (j >= 0) {
            table.setRowSelectionInterval(j, j);
        }
    }

    // ---- 報價 ----

    /** @param manual 使用者按「重新整理」：失敗退避歸零。 */
    void refreshQuotes(boolean manual) {
        if (manual) {
            failures = 0;
        }
        List<String> symbols = new ArrayList<>(watchlist.list());
        if (symbols.isEmpty() || refreshing) {
            if (symbols.isEmpty()) {
                timer.stop();
            }
            return;
        }
        refreshing = true;
        status.setText("更新中…");
        submit(() -> {
            Map<String, ChartData> got = new HashMap<>();
            Map<String, String> errs = new HashMap<>();
            for (String s : symbols) {
                try {
                    got.put(s, source.daily(s, "5d"));
                } catch (Exception ex) {
                    errs.put(s, quietError(ex));
                }
            }
            SwingUtilities.invokeLater(() -> {
                refreshing = false;
                quotes.putAll(got);
                for (String s : got.keySet()) {
                    errors.remove(s);
                }
                errors.putAll(errs);
                model.reload();
                long now = clock.getAsLong();
                boolean anyOpen = false;
                for (ChartData d : got.values()) {
                    anyOpen |= d.isOpen(now);
                }
                String time = DateTimeFormatter.ofPattern("HH:mm:ss")
                        .format(Instant.ofEpochSecond(now).atZone(java.time.ZoneId.systemDefault()));
                if (!got.isEmpty()) {
                    lastRefreshSec = now;
                    lastAnyOpen = anyOpen;
                }
                if (got.isEmpty() && !errs.isEmpty()) {
                    failures++;
                    status.setText(errs.values().iterator().next() + "（稍後自動重試）");
                } else {
                    failures = 0;
                    status.setText("更新於 " + time + (anyOpen ? "，盤中每 45 秒自動更新" : "，目前都已收盤")
                            + (errs.isEmpty() ? "" : "；" + errs.size() + " 檔讀取失敗"));
                }
                scheduleNext(anyOpen || (got.isEmpty() && !errs.isEmpty()));
            });
        });
    }

    private void scheduleNext(boolean keepPolling) {
        if (!keepPolling || !isShowing()) {
            timer.stop();
            return;
        }
        int delay = (int) Math.min(MAX_BACKOFF_MS, (long) POLL_MS << Math.min(failures, 3));
        timer.setInitialDelay(delay);
        timer.setDelay(delay);
        timer.restart();
    }

    static String quietError(Exception ex) {
        if (ex instanceof ChartData.NotFoundException) {
            return "查無此代號";
        }
        String m = ex.getMessage();
        if (m == null || m.isEmpty() || ex instanceof java.net.http.HttpTimeoutException
                || ex instanceof java.net.ConnectException || ex instanceof java.net.UnknownHostException) {
            return "行情來源暫時無法連線";
        }
        return m;
    }

    // ---- K 線 ----

    private void setPeriod(Candles.Period p) {
        if (p == period) {
            return;
        }
        period = p;
        updatePeriodButtons();
        loadChart();
    }

    private void updatePeriodButtons() {
        for (Candles.Period p : Candles.Period.values()) {
            CandyButton b = periodButtons[p.ordinal()];
            boolean on = p == period;
            b.setText(on ? "● " + p.label : p.label);
        }
    }

    private void loadChart() {
        String s = selectedSymbol();
        if (s == null) {
            return;
        }
        ChartData q = quotes.get(s);
        chartTitle.setText(Symbols.display(s) + "  " + (q == null ? "" : q.name) + "  " + period.label);
        chart.setMessage("讀取中…");
        final int gen = ++chartGeneration;
        final Candles.Period p = period;
        submit(() -> {
            try {
                ChartData d = source.daily(s, p.range);
                List<Candle> c = Candles.aggregate(d.candles, p, d.gmtOffset);
                SwingUtilities.invokeLater(() -> {
                    if (gen == chartGeneration) {
                        chart.setData(c, d.gmtOffset, p);
                    }
                });
            } catch (Exception ex) {
                String msg = quietError(ex);
                SwingUtilities.invokeLater(() -> {
                    if (gen == chartGeneration) {
                        chart.setMessage(msg);
                    }
                });
            }
        });
    }

    /** 背景工作；外掛已停止（onStop）後的晚到事件直接略過。 */
    private void submit(Runnable job) {
        if (worker.isShutdown()) {
            return;
        }
        try {
            worker.submit(job);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // 已停止
        }
    }

    public void stop() {
        timer.stop();
        worker.shutdownNow();
    }

    // ---- 測試用 ----

    int rowCountForTest() {
        return model.getRowCount();
    }

    Object valueForTest(int row, int col) {
        return model.getValueAt(row, col);
    }

    void setInputForTest(String s) {
        input.setText(s);
    }

    String statusForTest() {
        return status.getText();
    }

    void selectRowForTest(int i) {
        table.setRowSelectionInterval(i, i);
    }

    void setPeriodForTest(Candles.Period p) {
        setPeriod(p);
    }

    KLineChart chartForTest() {
        return chart;
    }

    boolean timerRunningForTest() {
        return timer.isRunning();
    }

    boolean refreshingForTest() {
        return refreshing;
    }

    // ---- 表格 ----

    static final DecimalFormat PRICE = new DecimalFormat("#,##0.00");
    static final DecimalFormat CHANGE = new DecimalFormat("+#,##0.00;-#,##0.00");
    static final DecimalFormat PCT = new DecimalFormat("+0.00'%';-0.00'%'");

    /** 漲跌方向：1 漲、-1 跌、0 平或未知。 */
    static int direction(double change) {
        if (Double.isNaN(change) || Math.abs(change) < 1e-9) {
            return 0;
        }
        return change > 0 ? 1 : -1;
    }

    static String changeText(double change) {
        if (Double.isNaN(change)) {
            return "—";
        }
        return direction(change) == 0 ? "0.00" : CHANGE.format(change);
    }

    static String percentText(double pct) {
        if (Double.isNaN(pct)) {
            return "—";
        }
        return direction(pct) == 0 ? "0.00%" : PCT.format(pct);
    }

    /** 資料時間：「12/08 13:30 收盤」或「盤中 10:21」（交易所當地時間）。 */
    static String timeText(ChartData d, long nowSec) {
        if (d == null || d.marketTime == 0) {
            return "";
        }
        java.time.ZonedDateTime t = Instant.ofEpochSecond(d.marketTime)
                .atOffset(ZoneOffset.ofTotalSeconds(d.gmtOffset)).toZonedDateTime();
        if (d.isOpen(nowSec)) {
            return "盤中 " + t.format(DateTimeFormatter.ofPattern("HH:mm"));
        }
        return t.format(DateTimeFormatter.ofPattern("MM/dd HH:mm")) + " 收盤";
    }

    private final class RowModel extends AbstractTableModel {
        private final String[] cols = {"代號", "名稱", "現價", "漲跌", "漲跌幅", "資料時間"};

        void reload() {
            String sel = selectedSymbol();
            fireTableDataChanged();
            if (sel != null) {
                int i = watchlist.list().indexOf(sel);
                if (i >= 0) {
                    table.getSelectionModel().setValueIsAdjusting(true);
                    table.setRowSelectionInterval(i, i);
                    table.getSelectionModel().setValueIsAdjusting(false);
                }
            }
        }

        @Override
        public int getRowCount() {
            return watchlist.list().size();
        }

        @Override
        public int getColumnCount() {
            return cols.length;
        }

        @Override
        public String getColumnName(int c) {
            return cols[c];
        }

        @Override
        public Object getValueAt(int r, int c) {
            String s = watchlist.list().get(r);
            ChartData d = quotes.get(s);
            switch (c) {
                case 0: return Symbols.display(s);
                case 1:
                    if (d == null) {
                        return errors.containsKey(s) ? errors.get(s) : "讀取中…";
                    }
                    return d.name;
                case 2: return d == null || Double.isNaN(d.price) ? "—" : PRICE.format(d.price);
                case 3: return d == null ? "—" : changeText(d.change());
                case 4: return d == null ? "—" : percentText(d.changePercent());
                default: return timeText(d, clock.getAsLong());
            }
        }

        int directionAt(int r) {
            ChartData d = quotes.get(watchlist.list().get(r));
            return d == null ? 0 : direction(d.change());
        }

        String tooltipAt(int r) {
            String s = watchlist.list().get(r);
            ChartData d = quotes.get(s);
            String base = s + "（" + Symbols.market(s) + "）";
            return d == null ? base : base + " " + d.name + (d.currency.isEmpty() ? "" : "，幣別 " + d.currency);
        }
    }

    private final class CellRenderer extends DefaultTableCellRenderer {
        private final Font font;

        CellRenderer(Font font) {
            this.font = font;
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, r, c);
            setFont(c >= 2 && c <= 4 ? UiFonts.latinBold(12) : font);
            setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
            setHorizontalAlignment(c >= 2 && c <= 4 ? SwingConstants.RIGHT : SwingConstants.LEFT);
            setBackground(sel ? CandyTheme.ROW_SELECT : (r % 2 == 0 ? CandyTheme.ROW : CandyTheme.ROW_ALT));
            Color fg = CandyTheme.INK;
            if (c >= 2 && c <= 4) {
                int dir = model.directionAt(r);
                fg = dir > 0 ? KLineChart.UP : (dir < 0 ? KLineChart.DOWN : KLineChart.FLAT);
                if (sel) {
                    fg = dir > 0 ? new Color(255, 150, 150) : (dir < 0 ? new Color(140, 255, 140) : Color.WHITE);
                }
            } else if (sel) {
                fg = CandyTheme.PINK_INK;
            } else if (c == 5) {
                fg = CandyTheme.MUTED;
            }
            setForeground(fg);
            setToolTipText(model.tooltipAt(r));
            return this;
        }
    }

    /** 灰色提示字的輸入框：內容空白時顯示提示。 */
    static final class HintField extends CandyTextField {
        private final String hint;

        HintField(String hint, int columns) {
            super("", columns);
            this.hint = hint;
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            super.paintComponent(g);
            if (getText().isEmpty() && hint != null) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                        java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(UiFonts.chinesePlain(12));
                g2.setColor(new Color(128, 128, 128));
                java.awt.Insets in = getInsets();
                java.awt.FontMetrics fm = g2.getFontMetrics();
                g2.drawString(hint, in.left + 2, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
                g2.dispose();
            }
        }
    }
}
