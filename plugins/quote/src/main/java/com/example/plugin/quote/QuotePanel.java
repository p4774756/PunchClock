package com.example.plugin.quote;

import com.example.plugin.ui.StateColors;
import com.example.plugin.ui.WrapLayout;

import com.example.ui.CandyButton;
import com.example.ui.CandyTextField;
import com.example.ui.CandyTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.ListCellRenderer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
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
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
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
    static final String INPUT_HINT = "輸入代號或名稱";
    static final String NOT_FOUND = "找不到符合的股票";
    static final int SEARCH_DEBOUNCE_MS = 250;
    /** 選取列：淺色底，漲跌色再依底色調到對比 ≥ 4.5。 */
    static final Color SELECT_BG = new Color(204, 224, 255);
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
    private final JTable table = new QuoteTable(model);
    private final HintField input = new HintField(INPUT_HINT, 12);
    private final JLabel status = new JLabel(" ");
    private final JLabel chartTitle = new JLabel(" ");
    /** K 線上方、股票名稱旁的現價／漲跌／漲跌幅（#1855），顏色跟自選清單一致（紅漲綠跌）。 */
    private final JLabel chartQuote = new JLabel(" ");
    /** K 線下方的淡色操作提示（#1855）。 */
    private final JLabel chartHint = new JLabel(" ");
    private final KLineChart chart = new KLineChart();
    /** 下半部子分頁（#1690）：K 線／指標與說明。 */
    static final String TAB_CHART = "K 線";
    static final String TAB_INDICATORS = "指標與說明";
    static final String TAB_LIST = "自選";
    static final int TAB_CHART_INDEX = 1;
    static final int TAB_INDICATORS_INDEX = 2;
    private final javax.swing.JTabbedPane mainTabs = new javax.swing.JTabbedPane();
    /** K 線、指標分頁上方的自選標的下拉選單（與自選表格的選取雙向同步）。 */
    private final javax.swing.JComboBox<String> chartPicker = new javax.swing.JComboBox<>();
    private final javax.swing.JComboBox<String> indicatorPicker = new javax.swing.JComboBox<>();
    private boolean syncingPickers;
    private final IndicatorPanel indicators = new IndicatorPanel();
    private final JScrollPane indicatorScroll = new JScrollPane(indicators);
    private final JPanel stats = new JPanel(new WrapLayout(FlowLayout.LEFT, 8, 2));
    private final javax.swing.JCheckBox[] maBoxes = new javax.swing.JCheckBox[Indicators.MA_DAYS.length];
    private final FundamentalsSource fundamentals;
    private final ExecutorService infoWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "quote-info");
        t.setDaemon(true);
        return t;
    });
    /** 各檔最近一次 K 線用的日 K（算均線、52 週）；基本面快取與讀取中名單。 */
    private final Map<String, ChartData> dailyBySymbol = new HashMap<>();
    private final Map<String, Fundamentals> infoBySymbol = new HashMap<>();
    private final Map<String, Long> infoAt = new HashMap<>();
    private final java.util.Set<String> infoLoading = new java.util.HashSet<>();
    static final long INFO_REFRESH_SEC = 30 * 60L;
    private CandyButton zoomInBtn;
    private CandyButton zoomOutBtn;
    private CandyButton zoomAllBtn;
    private final CandyButton[] periodButtons = new CandyButton[Candles.Period.values().length];
    private final Timer timer;
    private final NameSearch names;
    private final ExecutorService searchWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "quote-search");
        t.setDaemon(true);
        return t;
    });
    private final Timer searchTimer;
    private final JPopupMenu popup = new JPopupMenu();
    private final DefaultListModel<Object> candModel = new DefaultListModel<>();
    private final JList<Object> candList = new JList<>(candModel);
    private int searchGeneration;
    private boolean suppressSearch;
    private boolean requireFocus = true;
    private boolean warmed;
    private Candles.Period period = Candles.Period.DAY;
    private int failures;
    private boolean refreshing;
    private int chartGeneration;
    /** 目前 K 線顯示（或正在讀取）的代號與週期；null＝沒有。 */
    private String chartSymbol;
    private Candles.Period chartPeriod;
    private boolean chartLoading;
    private long lastRefreshSec = -1;
    private boolean lastAnyOpen;

    public QuotePanel(Watchlist watchlist, QuoteSource source) {
        this(watchlist, source, new DefaultNameSearch(), new DefaultFundamentals(), () -> System.currentTimeMillis() / 1000L);
    }

    QuotePanel(Watchlist watchlist, QuoteSource source, LongSupplier clock) {
        this(watchlist, source, null, clock);
    }

    QuotePanel(Watchlist watchlist, QuoteSource source, NameSearch names, LongSupplier clock) {
        this(watchlist, source, names, null, clock);
    }

    /** @param fundamentals 基本面來源（#1690）；null 時「指標與說明」只顯示由 K 線算得出的指標，其他顯示「—」。 */
    QuotePanel(Watchlist watchlist, QuoteSource source, NameSearch names, FundamentalsSource fundamentals, LongSupplier clock) {
        super(new BorderLayout(0, 6));
        this.names = names;
        this.fundamentals = fundamentals;
        this.watchlist = watchlist;
        this.source = source;
        this.clock = clock;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 4));
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);

        input.setFont(main);
        input.addActionListener(e -> onEnter());
        searchTimer = new Timer(SEARCH_DEBOUNCE_MS, e -> runSearch());
        searchTimer.setRepeats(false);
        setupCandidates();
        CandyButton add = button(ADD_LABEL, CandyButton.Variant.PRIMARY, bold, "加入自選（可輸入代號或公司名稱；台股輸入代號會自動判斷上市或上櫃；日股加 .T、韓股加 .KS／.KQ）");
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
        JPanel barLeft = new JPanel(new WrapLayout(FlowLayout.LEFT, 4, 2));
        barLeft.setOpaque(false);
        input.setPreferredSize(new Dimension(190, add.getPreferredSize().height));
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
        // 核心的主題（NightTheme）會把表格的預設 renderer 換掉，所以也逐欄安裝；
        // 最後顏色由 QuoteTable.prepareRenderer 再定一次，不管用的是哪個 renderer 都一樣（#1565）
        CellRenderer perColumn = new CellRenderer(main);
        for (int i = 0; i < model.getColumnCount(); i++) {
            table.getColumnModel().getColumn(i).setCellRenderer(perColumn);
        }
        int[] widths = {84, 170, 84, 80, 76, 120};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                // 報價更新或名稱載入會 model.reload()，重設同一列的選取也會發出事件；
                // 同一檔已顯示（或讀取中）就不要重讀 K 線，否則會清掉 Shift 拖曳的區間與縮放
                String s = selectedSymbol();
                if (s != null && s.equals(chartSymbol) && period == chartPeriod
                        && (chartLoading || chart.candleCountForTest() > 0)) {
                    return;
                }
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

        JPanel chartBox = new JPanel(new BorderLayout(0, 4));
        chartBox.setOpaque(true);
        chartBox.setBackground(com.example.ui.ClassicBevel.FACE);
        chartBox.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        // 標題、縮放按鈕、週期按鈕放在會換行的一列：窄視窗時往下換行，不會被擠掉或截斷
        JPanel chartBar = new JPanel(new WrapLayout(FlowLayout.LEFT, 6, 2));
        chartBar.setOpaque(false);
        chartTitle.setFont(bold);
        chartBar.add(chartTitle);
        chartQuote.setFont(UiFonts.chineseBold(12));
        chartBar.add(chartQuote);
        // 縮放 K 線 X 軸間距（#1699）：滾輪也可以縮放，放大後按住左右拖曳平移
        zoomOutBtn = zoomButton("−", "縮小：看更多根 K 棒（滾輪往下）", chart::zoomOut);
        zoomInBtn = zoomButton("+", "放大：看更少根、K 棒更寬（滾輪往上）", chart::zoomIn);
        zoomAllBtn = zoomButton("全部", "一次看完整段歷史", chart::zoomAll);
        JPanel zoomGroup = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        zoomGroup.setOpaque(false);
        zoomGroup.add(zoomOutBtn);
        zoomGroup.add(zoomInBtn);
        zoomGroup.add(zoomAllBtn);
        chartBar.add(zoomGroup);
        chart.setViewListener(() -> {
            updateZoomButtons();
            updateChartHint();
        });
        updateZoomButtons();
        JPanel periods = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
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
        chartBar.add(periods);
        // 均線勾選＋精簡數值條（今高／今低、52 週高低、成交量），窄視窗自動換行
        stats.setOpaque(false);
        // #1817：右側留白，最後一項（52週低）在 macOS 字型下不會被切到尾巴
        stats.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 10));
        String[] maTips = {"在 K 線上疊加 5 日均線（約一週）", "在 K 線上疊加 20 日均線（約一個月）", "在 K 線上疊加 60 日均線（約一季）"};
        for (int i = 0; i < maBoxes.length; i++) {
            final int k = i;
            javax.swing.JCheckBox cb = new javax.swing.JCheckBox("MA" + Indicators.MA_DAYS[i], true);
            cb.setOpaque(false);
            cb.setFocusable(false);
            cb.setFont(UiFonts.latinBold(12));
            cb.setForeground(StateColors.ensureContrast(KLineChart.MA_COLORS[i], com.example.ui.ClassicBevel.FACE, StateColors.MIN_CONTRAST));
            cb.setToolTipText(maTips[i]);
            cb.addActionListener(e -> chart.setMaVisible(k, cb.isSelected()));
            maBoxes[i] = cb;
        }
        JPanel north = new JPanel(new BorderLayout(0, 2));
        north.setOpaque(false);
        north.add(chartBar, BorderLayout.NORTH);
        north.add(stats, BorderLayout.CENTER);
        chartBox.add(north, BorderLayout.NORTH);
        chart.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        chartBox.add(chart, BorderLayout.CENTER);
        chartHint.setFont(UiFonts.chinesePlain(11));
        chartHint.setForeground(StateColors.ensureContrast(CandyTheme.MUTED, com.example.ui.ClassicBevel.FACE, StateColors.MIN_CONTRAST));
        chartBox.add(chartHint, BorderLayout.SOUTH);
        updateChartHint();
        updatePeriodButtons();
        updateStats(null, null);

        indicatorScroll.setBorder(BorderFactory.createEmptyBorder());
        indicatorScroll.setOpaque(true);
        indicatorScroll.setBackground(com.example.ui.ClassicBevel.FACE);
        indicatorScroll.getViewport().setBackground(com.example.ui.ClassicBevel.FACE);
        indicatorScroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        indicatorScroll.getVerticalScrollBar().setUnitIncrement(18);

        // 三個分頁各自吃滿整個主區域高度（自選｜K 線｜指標與說明），不再上下擠壓
        mainTabs.setFont(bold);
        // #1817：分頁鈕自己畫（深色主題下選中分頁深藍底＋青框＋亮黃字），不吃系統外觀的白底分頁
        mainTabs.setUI(new QuoteTabsUI(QuotePalette.current()));
        mainTabs.addTab(TAB_LIST, list);
        mainTabs.setToolTipTextAt(0, "自選清單；雙擊一檔（或按 Enter）直接看它的 K 線");
        mainTabs.addTab(TAB_CHART, withPicker(chartPicker, chartBox, main));
        mainTabs.setToolTipTextAt(1, "日／週／月 K 線、均線與成交量");
        mainTabs.addTab(TAB_INDICATORS, withPicker(indicatorPicker, indicatorScroll, main));
        mainTabs.setToolTipTextAt(2, "基本面、股息、均線與籌碼，每項附白話說明");
        mainTabs.addChangeListener(e -> {
            if (mainTabs.getSelectedIndex() == TAB_INDICATORS_INDEX) {
                refreshIndicators();
            }
        });
        setupPicker(chartPicker, main);
        setupPicker(indicatorPicker, main);
        // 自選：雙擊一檔切到 K 線看大圖；Enter 也一樣（單擊仍只是選取，方便上移、下移、移除）
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() == 2) {
                    int row = table.rowAtPoint(e.getPoint());
                    if (row >= 0) {
                        table.setRowSelectionInterval(row, row);
                        openChartTab();
                    }
                }
            }
        });
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openChart");
        table.getActionMap().put("openChart", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (table.getSelectedRow() >= 0) {
                    openChartTab();
                }
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                syncPickerSelection();
            }
        });
        add(mainTabs, BorderLayout.CENTER);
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
                    warmNames();
                } else {
                    timer.stop();
                    hideCandidates();
                }
            }
        });
        model.reload();
        status.setText(watchlist.list().isEmpty() ? "輸入代號或名稱加入自選，例如 2330、國巨、AAPL、7203.T、005930.KS" : " ");
    }

    private static CandyButton button(String text, CandyButton.Variant v, Font f, String tip) {
        CandyButton b = new CandyButton(text, v, CandyButton.Size.COMPACT);
        b.setFont(f);
        b.setToolTipText(tip);
        b.setFocusable(false);
        return b;
    }

    // ---- 自選清單 ----

    /** 分頁內容：上方一列「標的」下拉選單，下方是原本的內容。 */
    private JPanel withPicker(javax.swing.JComboBox<String> picker, Component body, Font f) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setOpaque(true);
        p.setBackground(com.example.ui.ClassicBevel.FACE);
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row.setOpaque(false);
        JLabel l = new JLabel("標的");
        l.setFont(f);
        row.add(l);
        row.add(picker);
        p.add(row, BorderLayout.NORTH);
        p.add(body, BorderLayout.CENTER);
        return p;
    }

    private void setupPicker(javax.swing.JComboBox<String> picker, Font f) {
        picker.setFont(f);
        picker.setMaximumRowCount(12);
        picker.setToolTipText("切換自選裡的標的（和「自選」分頁的選取同步）");
        picker.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> l, Object v, int i, boolean sel, boolean focus) {
                Component c = super.getListCellRendererComponent(l, v, i, sel, focus);
                if (v instanceof String) {
                    ((JLabel) c).setText(pickerText((String) v));
                }
                return c;
            }
        });
        picker.setPrototypeDisplayValue("0000000.TW  的的的的的的的的");
        picker.addActionListener(e -> {
            if (syncingPickers) {
                return;
            }
            Object s = picker.getSelectedItem();
            if (s instanceof String && !s.equals(selectedSymbol())) {
                selectSymbol((String) s);
            }
        });
    }

    /** 下拉選單顯示：代號＋名稱。 */
    private String pickerText(String symbol) {
        ChartData q = quotes.get(symbol);
        String name = displayName(symbol, q == null ? "" : q.name);
        return name == null || name.isEmpty() ? Symbols.display(symbol) : Symbols.display(symbol) + "  " + name;
    }

    /** 自選清單變動後重建兩個下拉選單的項目。 */
    private void rebuildPickers() {
        List<String> now = watchlist.list();
        boolean same = chartPicker.getItemCount() == now.size();
        for (int i = 0; same && i < now.size(); i++) {
            same = now.get(i).equals(chartPicker.getItemAt(i));
        }
        if (same) {
            // 清單沒變（例如只是報價更新）：不重建，免得展開中的下拉被收掉；名稱可能剛載入，重畫即可
            chartPicker.repaint();
            indicatorPicker.repaint();
            syncPickerSelection();
            return;
        }
        syncingPickers = true;
        try {
            for (javax.swing.JComboBox<String> pk : java.util.Arrays.asList(chartPicker, indicatorPicker)) {
                pk.removeAllItems();
                for (String s : watchlist.list()) {
                    pk.addItem(s);
                }
            }
        } finally {
            syncingPickers = false;
        }
        syncPickerSelection();
    }

    private void syncPickerSelection() {
        String s = selectedSymbol();
        syncingPickers = true;
        try {
            chartPicker.setSelectedItem(s);
            indicatorPicker.setSelectedItem(s);
            if (s == null) {
                chartPicker.setSelectedIndex(-1);
                indicatorPicker.setSelectedIndex(-1);
            }
        } finally {
            syncingPickers = false;
        }
    }

    private void openChartTab() {
        mainTabs.setSelectedIndex(TAB_CHART_INDEX);
    }

    private String selectedSymbol() {
        int i = table.getSelectedRow();
        List<String> l = watchlist.list();
        return i >= 0 && i < l.size() ? l.get(i) : null;
    }

    /** Enter：下拉有選到一筆就用它，否則照輸入的內容加入。 */
    private void onEnter() {
        Object sel = popup.isVisible() ? candList.getSelectedValue() : null;
        if (sel instanceof StockEntry) {
            pick((StockEntry) sel);
        } else {
            addSymbol();
        }
    }

    void addSymbol() {
        hideCandidates();
        String raw = input.getText().trim();
        List<String> cands = Symbols.candidates(raw);
        if (cands.isEmpty() && names != null && !raw.isEmpty()) {
            // 不是代號：當成名稱，取本機名單最相符的一筆
            List<StockEntry> hit = names.local(raw);
            if (!hit.isEmpty()) {
                cands = new ArrayList<>();
                cands.add(hit.get(0).symbol);
            } else {
                status.setText(NOT_FOUND + "：" + raw);
                return;
            }
        }
        addCandidates(raw, cands);
    }

    private void pick(StockEntry e) {
        hideCandidates();
        List<String> cands = new ArrayList<>();
        cands.add(e.symbol);
        addCandidates(e.name.isEmpty() ? e.code() : e.name, cands);
    }

    private void addCandidates(String raw, List<String> cands) {
        if (cands.isEmpty()) {
            status.setText(raw.isEmpty() ? "請先輸入代號或名稱" : "看不懂這個代號：" + raw);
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
                    setInput("");
                    status.setText("已加入 " + Symbols.display(sym) + " " + displayName(sym, f.name));
                    selectSymbol(sym);
                } else {
                    status.setText(Symbols.display(sym) + " 已在自選裡");
                }
            });
        });
    }

    /** 台股用中文簡稱（名單載入後），其他用報價來源給的名稱。 */
    private String displayName(String symbol, String fallback) {
        String zh = names == null ? null : names.nameOf(symbol);
        return zh != null ? zh : fallback;
    }

    // ---- 名稱查詢（#1556） ----

    private void setupCandidates() {
        popup.setFocusable(false);
        applyCandidateTheme();
        popup.setLayout(new BorderLayout());
        candList.setFocusable(false);
        candList.setFont(UiFonts.chinesePlain(13));
        candList.setFixedCellHeight(22);
        candList.setCellRenderer(new CandidateRenderer());
        candList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        candList.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int i = candList.locationToIndex(e.getPoint());
                if (i >= 0 && candModel.get(i) instanceof StockEntry) {
                    pick((StockEntry) candModel.get(i));
                }
            }
        });
        popup.add(candList, BorderLayout.CENTER);
        if (names == null) {
            return;
        }
        input.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                onTyped();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onTyped();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onTyped();
            }
        });
        input.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (!popup.isVisible()) {
                    if (e.getKeyCode() == KeyEvent.VK_DOWN && !input.getText().trim().isEmpty()) {
                        runSearch();
                    }
                    return;
                }
                int n = candModel.size();
                int i = candList.getSelectedIndex();
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_DOWN:
                        if (n > 0 && candModel.get(0) instanceof StockEntry) {
                            candList.setSelectedIndex(Math.min(n - 1, i + 1));
                        }
                        e.consume();
                        break;
                    case KeyEvent.VK_UP:
                        if (i >= 0) {
                            if (i == 0) {
                                candList.clearSelection();
                            } else {
                                candList.setSelectedIndex(i - 1);
                            }
                        }
                        e.consume();
                        break;
                    case KeyEvent.VK_ESCAPE:
                        hideCandidates();
                        e.consume();
                        break;
                    default:
                        break;
                }
            }
        });
        input.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                hideCandidates();
            }
        });
    }

    private void onTyped() {
        if (suppressSearch) {
            return;
        }
        if (input.getText().trim().isEmpty()) {
            searchTimer.stop();
            searchGeneration++;
            hideCandidates();
            return;
        }
        searchTimer.restart();
    }

    private void setInput(String text) {
        suppressSearch = true;
        try {
            input.setText(text);
        } finally {
            suppressSearch = false;
        }
    }

    private void warmNames() {
        if (names == null || warmed) {
            return;
        }
        warmed = true;
        searchWork(() -> {
            if (names.warmUp()) {
                SwingUtilities.invokeLater(this::refreshNames);
            } else {
                SwingUtilities.invokeLater(model::reload);
            }
        });
    }

    private void refreshNames() {
        model.reload();
        loadChartTitle();
    }

    private void runSearch() {
        if (names == null) {
            return;
        }
        String q = input.getText().trim();
        if (q.isEmpty() || (q.length() < 2 && q.chars().allMatch(c -> c < 128))) {
            hideCandidates();
            return;
        }
        final int gen = ++searchGeneration;
        searchWork(() -> {
            List<StockEntry> local = names.local(q);
            boolean remote = names.needsRemote(q);
            SwingUtilities.invokeLater(() -> {
                if (gen == searchGeneration) {
                    showCandidates(local, !remote);
                }
            });
            if (!remote) {
                return;
            }
            List<StockEntry> merged = new ArrayList<>(local);
            boolean failed = false;
            try {
                for (StockEntry e : names.remote(q)) {
                    if (!merged.contains(e) && merged.size() < 10) {
                        merged.add(e);
                    }
                }
            } catch (Exception ex) {
                failed = true;
            }
            boolean f = failed;
            SwingUtilities.invokeLater(() -> {
                if (gen == searchGeneration) {
                    if (f && merged.isEmpty()) {
                        status.setText("目前無法連線查詢名稱，可以直接輸入代號");
                    }
                    showCandidates(merged, true);
                }
            });
        });
    }

    private void searchWork(Runnable job) {
        if (searchWorker.isShutdown()) {
            return;
        }
        try {
            searchWorker.submit(job);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // 已停止
        }
    }

    /** 顯示候選；只在輸入框有焦點時出現。done=false 且還沒有結果時先不顯示。 */
    private void showCandidates(List<StockEntry> items, boolean done) {
        if (items.isEmpty() && !done) {
            return;
        }
        Object sel = candList.getSelectedValue();
        candModel.clear();
        if (items.isEmpty()) {
            candModel.addElement(NOT_FOUND);
        } else {
            for (StockEntry e : items) {
                candModel.addElement(e);
            }
            int keep = sel == null ? -1 : candModel.indexOf(sel);
            if (keep >= 0) {
                candList.setSelectedIndex(keep);
            }
        }
        if (requireFocus && !input.isFocusOwner()) {
            hideCandidates();
            return;
        }
        if (!input.isShowing()) {
            return;
        }
        applyCandidateTheme();
        int w = Math.max(input.getWidth(), 340);
        popup.setPopupSize(w, candModel.size() * 22 + 2);
        try {
            popup.show(input, 0, input.getHeight());
        } catch (RuntimeException ignored) {
            // 元件還沒真正顯示在螢幕上（例如視窗剛關閉）：這次不彈出
        }
    }

    private void hideCandidates() {
        if (popup.isVisible()) {
            popup.setVisible(false);
        }
    }

    /**
     * 自選搜尋下拉清單跟著目前主題（BBS 深黑／經典灰底）：原本底色寫死白色，BBS 深黑下亮字壓白底幾乎看不見。
     * 名稱用主文字色，代號用亮青（經典：深藍），市場用次要文字色；選取列整列換成選取底＋亮白字。
     */
    private void applyCandidateTheme() {
        QuotePalette pal = QuotePalette.current();
        popup.setOpaque(true);
        popup.setBackground(pal.acBg);
        popup.setBorder(BorderFactory.createLineBorder(pal.acBorder));
        candList.setOpaque(true);
        candList.setBackground(pal.acBg);
        candList.setForeground(pal.acName);
        candList.setSelectionBackground(pal.acSelBg);
        candList.setSelectionForeground(pal.acSelFg);
    }

    @Override
    public void updateUI() {
        super.updateUI();
        // 外觀（主題）重新套用時，彈出清單不在元件樹裡，要自己再跟著目前主題上色
        if (popup != null && candList != null) {
            applyCandidateTheme();
        }
    }

    static String candidateHtml(Object v, boolean sel, QuotePalette pal) {
        if (!(v instanceof StockEntry)) {
            return "<html><font color=\"" + hex(pal.acMuted) + "\">" + escapeHtml(String.valueOf(v)) + "</font></html>";
        }
        StockEntry e = (StockEntry) v;
        String name = sel ? hex(pal.acSelFg) : hex(pal.acName);
        String code = sel ? hex(pal.acSelFg) : hex(pal.acCode);
        String market = sel ? hex(pal.acSelFg) : hex(pal.acMarket);
        StringBuilder sb = new StringBuilder("<html>");
        if (!e.name.isEmpty()) {
            sb.append("<font color=\"").append(name).append("\">").append(escapeHtml(e.name)).append("</font>&nbsp;&nbsp;");
        }
        sb.append("<font color=\"").append(code).append("\">").append(escapeHtml(e.code())).append("</font>");
        if (!e.market.isEmpty()) {
            sb.append("&nbsp;&nbsp;<font color=\"").append(market).append("\">").append(escapeHtml(e.market)).append("</font>");
        }
        return sb.append("</html>").toString();
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static final class CandidateRenderer extends javax.swing.JLabel implements ListCellRenderer<Object> {
        CandidateRenderer() {
            setOpaque(true);
            setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object v, int index, boolean sel, boolean focus) {
            QuotePalette pal = QuotePalette.current();
            boolean entry = v instanceof StockEntry;
            boolean hot = sel && entry;
            setText(candidateHtml(v, hot, pal));
            setFont(list.getFont());
            setBackground(hot ? pal.acSelBg : pal.acBg);
            setForeground(hot ? pal.acSelFg : (entry ? pal.acName : pal.acMuted));
            return this;
        }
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
        chartQuote.setText(" ");
        dailyBySymbol.remove(s);
        updateStats(null, null);
        indicators.showMessage(IndicatorPanel.EMPTY_MESSAGE);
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
                boolean anyLive = false;
                for (ChartData d : got.values()) {
                    anyOpen |= d.isOpen(now);
                    anyLive |= d.isIntraday(now);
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
                    status.setText("更新於 " + time + (anyLive ? "，盤中每 45 秒自動更新"
                            : (anyOpen ? "，交易時段內每 45 秒自動更新（資料可能延遲）" : "，目前都已收盤"))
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

    private CandyButton zoomButton(String text, String tip, Runnable action) {
        CandyButton b = new CandyButton(text, CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        b.setFont(UiFonts.chineseBold(12));
        b.setFocusable(false);
        b.setToolTipText(tip);
        b.addActionListener(e -> action.run());
        return b;
    }

    private void updateZoomButtons() {
        if (zoomInBtn == null) {
            return;
        }
        zoomInBtn.setEnabled(chart.canZoomIn());
        zoomOutBtn.setEnabled(chart.canZoomOut());
        zoomAllBtn.setEnabled(chart.canZoomOut());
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
        setChartTitle(s);
        chartSymbol = s;
        chartPeriod = period;
        chartLoading = true;
        chart.setMessage("讀取中…");
        updateStats(s, dailyBySymbol.get(s));
        loadInfo(s);
        refreshIndicators();
        final int gen = ++chartGeneration;
        final Candles.Period p = period;
        submit(() -> {
            try {
                ChartData d = source.daily(s, p.range);
                List<Candle> c = Candles.aggregate(d.candles, p, d.gmtOffset);
                SwingUtilities.invokeLater(() -> {
                    if (gen == chartGeneration) {
                        chartLoading = false;
                        chart.setData(c, d.gmtOffset, p);
                        dailyBySymbol.put(s, d);
                        updateStats(s, d);
                        refreshIndicators();
                    }
                });
            } catch (Exception ex) {
                String msg = quietError(ex);
                SwingUtilities.invokeLater(() -> {
                    if (gen == chartGeneration) {
                        chartLoading = false;
                        chart.setMessage(msg);
                    }
                });
            }
        });
    }

    // ---- 指標（#1690） ----

    /** 背景抓基本面；30 分鐘內抓過就不重抓。指數與沒有來源時不抓。 */
    private void loadInfo(String s) {
        if (fundamentals == null || s.startsWith("^") || infoLoading.contains(s)) {
            return;
        }
        Long at = infoAt.get(s);
        long now = clock.getAsLong();
        if (at != null && now - at < INFO_REFRESH_SEC) {
            return;
        }
        if (infoWorker.isShutdown()) {
            return;
        }
        infoLoading.add(s);
        try {
            infoWorker.submit(() -> {
                Fundamentals f;
                try {
                    f = fundamentals.fetch(s);
                } catch (Exception ex) {
                    f = null;
                }
                Fundamentals got = f == null ? Fundamentals.EMPTY.copy() : f;
                SwingUtilities.invokeLater(() -> {
                    infoLoading.remove(s);
                    infoBySymbol.put(s, got);
                    infoAt.put(s, clock.getAsLong());
                    if (s.equals(selectedSymbol())) {
                        refreshIndicators();
                    }
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            infoLoading.remove(s);
        }
    }

    /** 重畫「指標與說明」（選股、K 線或基本面讀完時）。 */
    private void refreshIndicators() {
        String s = selectedSymbol();
        if (s == null) {
            indicators.showMessage(IndicatorPanel.EMPTY_MESSAGE);
            return;
        }
        ChartData d = dailyBySymbol.get(s);
        ChartData q = quotes.get(s);
        String name = displayName(s, d != null ? d.name : (q == null ? "" : q.name));
        String title = Symbols.display(s) + "  " + name + "（" + Symbols.market(s) + "）";
        indicators.update(s, title, d, infoBySymbol.get(s), infoLoading.contains(s));
    }

    /** 精簡數值條：今高／今低、52 週高低、成交量；讀不到顯示「—」。 */
    private void updateStats(String s, ChartData d) {
        stats.removeAll();
        for (javax.swing.JCheckBox cb : maBoxes) {
            stats.add(cb);
        }
        String cur = d == null ? "" : d.currency;
        double[] day = Indicators.dayRange(d);
        double[] r52 = Indicators.range52(d);
        String[][] items = {
            {"今高", MetricText.price(day[0], cur), MetricText.DAY_RANGE.brief},
            {"今低", MetricText.price(day[1], cur), MetricText.DAY_RANGE.brief},
            {"52週高", MetricText.price(r52[0], cur), MetricText.RANGE_52.brief},
            {"52週低", MetricText.price(r52[1], cur), MetricText.RANGE_52.brief},
            {"量", MetricText.volume(Indicators.dayVolume(d), s), MetricText.VOLUME.brief},
        };
        for (String[] it : items) {
            JLabel l = new JLabel(it[0] + " " + it[1]);
            l.setFont(UiFonts.chinesePlain(12));
            l.setForeground(CandyTheme.INK);
            // 標籤自己也多留 2px，字寬估算略小的平台不會把尾端（例如「1,415.00」的最後一個 0）裁掉
            l.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 2));
            l.setToolTipText(it[2]);
            stats.add(l);
        }
        stats.revalidate();
        stats.repaint();
    }

    private void loadChartTitle() {
        String s = selectedSymbol();
        if (s != null) {
            setChartTitle(s);
        }
    }

    private void setChartTitle(String s) {
        ChartData q = quotes.get(s);
        chartTitle.setText(Symbols.display(s) + "  " + displayName(s, q == null ? "" : q.name) + "  " + period.label);
        chartQuote.setText(chartQuoteText(q));
        chartQuote.setForeground(chartQuoteColor(q, com.example.ui.ClassicBevel.FACE));
    }

    /** K 線上方的報價文字：現價、漲跌、漲跌幅；讀不到的欄位顯示「—」。 */
    static String chartQuoteText(ChartData d) {
        if (d == null) {
            return "現價 —　漲跌 —　漲跌幅 —";
        }
        return "現價 " + priceText(d.price, d.currency) + "　漲跌 " + changeText(d.change(), d.currency)
                + "　漲跌幅 " + percentText(d.changePercent());
    }

    /** 跟自選清單同一套漲跌色，再對實際底色調到對比 ≥ 4.5。 */
    static Color chartQuoteColor(ChartData d, Color bg) {
        int dir = d == null ? 0 : direction(d.change());
        Color base = d == null ? CandyTheme.MUTED : (dir > 0 ? KLineChart.UP : (dir < 0 ? KLineChart.DOWN : KLineChart.FLAT));
        return StateColors.ensureContrast(base, bg, StateColors.MIN_CONTRAST);
    }

    private void updateChartHint() {
        chartHint.setText(chart.hasSelection() ? "點一下圖或按 Esc 清除區間" : "Shift＋拖曳：看區間漲跌");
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
        searchTimer.stop();
        hideCandidates();
        worker.shutdownNow();
        searchWorker.shutdownNow();
        infoWorker.shutdownNow();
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

    void setRequireFocusForTest(boolean v) {
        requireFocus = v;
    }

    void searchNowForTest() {
        searchTimer.stop();
        runSearch();
    }

    boolean popupVisibleForTest() {
        return popup.isVisible();
    }

    List<Object> candidatesForTest() {
        return java.util.Collections.list(candModel.elements());
    }

    void pickForTest(int i) {
        pick((StockEntry) candModel.get(i));
    }

    /** 截圖用：把下拉清單畫成圖，並回傳它在面板上的左上角座標（輸入框正下方）。 */
    java.awt.image.BufferedImage popupImageForTest(java.awt.Point where) {
        int w = Math.max(input.getWidth(), 340);
        int h = candModel.size() * 22 + 2;
        popup.setSize(w, h);
        popup.doLayout();
        candList.setSize(w - 2, h - 2);
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        // 直接畫整個彈出選單（含底色與邊框），截圖才會反映真正的下拉外觀
        applyCandidateTheme();
        popup.paint(g);
        g.dispose();
        java.awt.Point p = SwingUtilities.convertPoint(input.getParent(), input.getX(), input.getY() + input.getHeight(), this);
        where.setLocation(p);
        return img;
    }

    void warmNamesForTest() {
        warmNames();
    }

    void enterForTest() {
        onEnter();
    }

    void downForTest() {
        candList.setSelectedIndex(Math.min(candModel.size() - 1, candList.getSelectedIndex() + 1));
    }

    javax.swing.JTabbedPane detailTabsForTest() {
        return mainTabs;
    }

    javax.swing.JComboBox<String> chartPickerForTest() {
        return chartPicker;
    }

    javax.swing.JComboBox<String> indicatorPickerForTest() {
        return indicatorPicker;
    }

    /** 模擬自選表格雙擊（或 Enter）該列。 */
    void openChartForTest(int row) {
        table.setRowSelectionInterval(row, row);
        openChartTab();
    }

    IndicatorPanel indicatorsForTest() {
        return indicators;
    }

    javax.swing.JCheckBox maBoxForTest(int i) {
        return maBoxes[i];
    }

    boolean infoLoadingForTest() {
        return !infoLoading.isEmpty();
    }

    /** 數值條上的文字（不含均線勾選）。 */
    String statsTextForTest() {
        StringBuilder sb = new StringBuilder();
        for (Component c : stats.getComponents()) {
            if (c instanceof JLabel) {
                sb.append(((JLabel) c).getText()).append("  ");
            }
        }
        return sb.toString().trim();
    }

    JTable tableForTest() {
        return table;
    }

    JPopupMenu popupForTest() {
        return popup;
    }

    HintField inputForTest() {
        return input;
    }

    /** 實際畫出來的儲存格（走 prepareRenderer）；選取與否看表格目前的選取狀態。 */
    java.awt.Component preparedCellForTest(int row, int col) {
        return table.prepareRenderer(table.getCellRenderer(row, col), row, col);
    }

    java.awt.Component rendererForTest(int row, int col, boolean selected) {
        return table.getCellRenderer(row, col).getTableCellRendererComponent(table, model.getValueAt(row, col), selected, false, row, col);
    }

    void selectRowForTest(int i) {
        table.setRowSelectionInterval(i, i);
    }

    void setPeriodForTest(Candles.Period p) {
        setPeriod(p);
    }

    CandyButton[] zoomButtonsForTest() {
        return new CandyButton[] {zoomOutBtn, zoomInBtn, zoomAllBtn};
    }

    String chartQuoteTextForTest() {
        return chartQuote.getText();
    }

    Color chartQuoteColorForTest() {
        return chartQuote.getForeground();
    }

    String chartHintTextForTest() {
        return chartHint.getText();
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

    static final DecimalFormat PRICE_WHOLE = new DecimalFormat("#,##0");
    static final DecimalFormat CHANGE_WHOLE = new DecimalFormat("+#,##0;-#,##0");

    static String changeText(double change) {
        return changeText(change, "");
    }

    /** 日圓、韓元（#1677）：整數就不顯示 .00，韓股動輒 6 位數，才不會被截斷。 */
    static boolean wholeCurrency(String currency, double v) {
        return ("JPY".equals(currency) || "KRW".equals(currency)) && !Double.isNaN(v)
                && Math.abs(v - Math.rint(v)) < 1e-6;
    }

    static String priceText(double price, String currency) {
        if (Double.isNaN(price)) {
            return "—";
        }
        return wholeCurrency(currency, price) ? PRICE_WHOLE.format(price) : PRICE.format(price);
    }

    static String changeText(double change, String currency) {
        if (Double.isNaN(change)) {
            return "—";
        }
        boolean whole = wholeCurrency(currency, change);
        if (direction(change) == 0) {
            return whole ? "0" : "0.00";
        }
        return whole ? CHANGE_WHOLE.format(change) : CHANGE.format(change);
    }

    static String percentText(double pct) {
        if (Double.isNaN(pct)) {
            return "—";
        }
        return direction(pct) == 0 ? "0.00%" : PCT.format(pct);
    }

    /**
     * 資料時間（#1565）：只有「還在進行中的交易時段的資料」才寫「盤中 HH:mm」；
     * 其他一律寫「MM/dd HH:mm 收盤」，日期是資料自己的日期（交易所當地時間）。
     */
    static String timeText(ChartData d, long nowSec) {
        if (d == null || d.marketTime == 0) {
            return "";
        }
        java.time.ZonedDateTime t = Instant.ofEpochSecond(d.marketTime)
                .atOffset(ZoneOffset.ofTotalSeconds(d.gmtOffset)).toZonedDateTime();
        if (d.isIntraday(nowSec)) {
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
            rebuildPickers();
            loadChartTitle();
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
                        String zh = names == null ? null : names.nameOf(s);
                        return errors.containsKey(s) ? errors.get(s) : (zh != null ? zh : "讀取中…");
                    }
                    return displayName(s, d.name);
                case 2: return d == null ? "—" : priceText(d.price, d.currency);
                case 3: return d == null ? "—" : changeText(d.change(), d.currency);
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

    /**
     * 自選表格（#1565）：不論核心主題把預設 renderer 換成什麼、把選取底色設成什麼，
     * 每個儲存格畫出來之後都由這裡定案底色與文字色：未選取白底／交錯灰，選取淺藍底，
     * 漲跌色再對實際要畫的底色調到對比 ≥ 4.5。
     */
    private final class QuoteTable extends JTable {
        QuoteTable(javax.swing.table.TableModel m) {
            super(m);
        }

        /** 視窗夠寬時欄位撐滿；太窄時保留欄寬改用水平捲軸，代號與價格不會被截成「…」（#1690）。 */
        @Override
        public boolean getScrollableTracksViewportWidth() {
            java.awt.Container p = getParent();
            return !(p instanceof javax.swing.JViewport) || getPreferredSize().width <= p.getWidth();
        }

        @Override
        public Component prepareRenderer(javax.swing.table.TableCellRenderer renderer, int row, int column) {
            Component c = super.prepareRenderer(renderer, row, column);
            paintColours(c, row, column, isRowSelected(row));
            return c;
        }
    }

    /** 儲存格的底色與文字色；對比永遠對「實際要畫的底色」計算。 */
    private void paintColours(Component cell, int r, int c, boolean sel) {
        Color bg = sel ? SELECT_BG : (r % 2 == 0 ? CandyTheme.ROW : CandyTheme.ROW_ALT);
        Color fg = CandyTheme.INK;
        if (c >= 2 && c <= 4) {
            int dir = r < model.getRowCount() ? model.directionAt(r) : 0;
            fg = dir > 0 ? KLineChart.UP : (dir < 0 ? KLineChart.DOWN : KLineChart.FLAT);
        } else if (c == 5) {
            fg = CandyTheme.MUTED;
        }
        if (cell instanceof javax.swing.JComponent) {
            ((javax.swing.JComponent) cell).setOpaque(true);
        }
        cell.setBackground(bg);
        cell.setForeground(StateColors.ensureContrast(fg, bg, StateColors.MIN_CONTRAST));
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
            paintColours(this, r, c, sel);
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
