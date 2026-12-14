package com.example.plugin.quote;

import com.example.plugin.ui.StateColors;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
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

    private List<Candle> candles = new ArrayList<>();
    private int gmtOffset;
    private Candles.Period period = Candles.Period.DAY;
    private String message = "點一檔股票查看 K 線";
    private int hover = -1;
    private int first;
    /** 目前每根 K 棒佔的寬度（可為小數）。 */
    private double slot = 8;
    /** 使用者要求的可視根數；0＝預設（沿用 #1546 的自動寬度）。 */
    private int visibleReq;
    /** 右側被藏起來的根數；0＝貼著最新一根（#1699）。 */
    private int end;
    private int curVisible;
    private int rightAxis = 64;
    private int dragStartX = Integer.MIN_VALUE;
    private int dragStartEnd;
    /** 拖曳底部捲動條滑塊（標準捲動條方向）的起點。 */
    private int barDragStartX = Integer.MIN_VALUE;
    private int barDragStartEnd;
    private Runnable viewListener;
    /** 區間選取（#1855）：兩端的 K 棒索引（-1＝沒有）；selecting＝正在按住 Shift 拖曳。 */
    private int selA = -1;
    private int selB = -1;
    private boolean selecting;
    private final AbstractAction clearSelectionAction = new AbstractAction() {
        @Override
        public void actionPerformed(java.awt.event.ActionEvent e) {
            clearSelection();
        }
    };
    /** 鎖定的 Y 軸 {lo, hi, step}（#1817）：左右平移時不變；載入、換週期、縮放、切均線時清掉重算。 */
    private double[] yLock;
    private int notifiedState = -1;
    /** 均線（#1690）：MA5／MA20／MA60，顏色在白底上對比都 ≥ 4.5。 */
    static final Color[] MA_COLORS = {new Color(176, 84, 0), new Color(0, 90, 190), new Color(130, 0, 150)};
    private final boolean[] maOn = {true, true, true};
    private double[][] ma = new double[Indicators.MA_DAYS.length][0];

    public KLineChart() {
        setOpaque(true);
        setBackground(Color.WHITE);
        setPreferredSize(new Dimension(400, 220));
        // Esc 清除區間；沒有區間時動作停用，不吃掉別處的 Esc
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "clearRange");
        getActionMap().put("clearRange", clearSelectionAction);
        clearSelectionAction.setEnabled(false);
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
                if (hover >= 0 && dragStartX == Integer.MIN_VALUE) {
                    hover = -1;
                    repaint();
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON1 && e.isShiftDown() && !candles.isEmpty()
                        && !(isZoomed() && onScrollBar(e.getY()))) {
                    beginSelection(indexClamped(e.getX()));
                    return;
                }
                if (e.getButton() != MouseEvent.BUTTON1 || !isZoomed()) {
                    return;
                }
                if (onScrollBar(e.getY())) {
                    pressScrollBar(e.getX());
                    return;
                }
                dragStartX = e.getX();
                dragStartEnd = end;
                setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (selecting) {
                    int i = indexClamped(e.getX());
                    if (i != selB) {
                        selB = i;
                    }
                    hover = i;
                    repaint();
                    return;
                }
                if (barDragStartX != Integer.MIN_VALUE) {
                    dragScrollBar(e.getX());
                    return;
                }
                if (dragStartX != Integer.MIN_VALUE && slot > 0) {
                    int dx = (int) Math.round((e.getX() - dragStartX) / slot);
                    setEnd(KLineView.panEnd(dragStartEnd, dx, curVisible, candles.size()));
                }
                hover = indexAt(e.getX());
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                barDragStartX = Integer.MIN_VALUE;
                if (selecting) {
                    endSelection();
                    return;
                }
                if (dragStartX != Integer.MIN_VALUE) {
                    dragStartX = Integer.MIN_VALUE;
                    setCursor(Cursor.getDefaultCursor());
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                // 點一下圖清除區間（Shift 拖曳放開時不算）
                if (selA >= 0 && !selecting && !e.isShiftDown()) {
                    clearSelection();
                }
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                int rot = e.getWheelRotation();
                if (rot == 0 || candles.isEmpty()) {
                    return;
                }
                double w = Math.max(1, plotRight() - LEFT);
                double anchor = Math.max(0, Math.min(1, (e.getX() - LEFT) / w));
                for (int k = 0; k < Math.abs(rot); k++) {
                    zoom(rot < 0, anchor);
                }
                hover = indexAt(e.getX());
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        addMouseWheelListener(m);
    }

    // ---- 區間漲跌（#1855） ----

    /** x 座標對應的 K 棒索引，超出圖的左右就取可視區間的第一／最後一根。 */
    private int indexClamped(int x) {
        int lastVisible = candles.size() - end - 1;
        int i = first + (int) Math.floor((x - LEFT) / Math.max(1.0, slot));
        return Math.max(first, Math.min(lastVisible, i));
    }

    private void beginSelection(int i) {
        selA = i;
        selB = i;
        selecting = true;
        clearSelectionAction.setEnabled(true);
        requestFocusInWindow();
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        fireView();
    }

    private void endSelection() {
        selecting = false;
        setCursor(Cursor.getDefaultCursor());
        if (selA == selB) {
            clearSelection();
        } else {
            fireView();
        }
    }

    /** 清除區間（點一下圖、Esc、換股票或週期時）。 */
    void clearSelection() {
        boolean had = selA >= 0 || selecting;
        selA = -1;
        selB = -1;
        selecting = false;
        clearSelectionAction.setEnabled(false);
        if (had) {
            setCursor(Cursor.getDefaultCursor());
            fireView();
        }
    }

    boolean hasSelection() {
        return selA >= 0 && selB >= 0 && selA != selB;
    }

    /** 目前選取的區間漲跌（沒有選取回傳 null）。 */
    KLineView.RangeChange selection() {
        return hasSelection() ? KLineView.rangeChange(candles, selA, selB) : null;
    }

    /** 測試用：直接選取兩根 K 棒之間的區間。 */
    void selectRangeForTest(int a, int b) {
        selA = a;
        selB = b;
        selecting = false;
        clearSelectionAction.setEnabled(true);
        fireView();
    }

    /** 區間說明的四行文字：起訖日期、兩端收盤價、漲跌與漲跌幅、相隔根數。 */
    static String[] rangeLines(List<Candle> candles, KLineView.RangeChange r, int gmtOffset, Candles.Period period) {
        DateTimeFormatter df = DateTimeFormatter.ofPattern(period == Candles.Period.MONTH ? "yyyy/MM" : "yyyy/MM/dd");
        DecimalFormat pf = priceFormat(Math.max(Math.abs(r.fromClose), Math.abs(r.toClose)));
        double mag = Math.max(Math.abs(r.fromClose), Math.abs(r.toClose));
        return new String[] {
            "區間 " + Candles.localDate(candles.get(r.from).time, gmtOffset).format(df) + " → "
                    + Candles.localDate(candles.get(r.to).time, gmtOffset).format(df),
            "收盤 " + pf.format(r.fromClose) + " → " + pf.format(r.toClose),
            "漲跌 " + KLineView.signedChange(r.change, mag) + "　" + QuotePanel.percentText(r.percent),
            "相隔 " + KLineView.barsText(period, r.bars)};
    }

    /** 測試用：目前區間說明的四行文字（沒有區間回傳 null）。 */
    String[] rangeLinesForTest() {
        KLineView.RangeChange r = selection();
        return r == null ? null : rangeLines(candles, r, gmtOffset, period);
    }

    private MouseEvent mouse(int id, long when, int mods, int x, int y, int clicks, boolean popup, int button) {
        return new MouseEvent(this, id, when, mods, x, y, x, y, clicks, popup, button);
    }

    /** 測試用：模擬在 x 座標按住 Shift 拖曳到另一個 x 座標再放開（需先繪製過）。 */
    void shiftDragForTest(int x0, int x1) {
        long now = System.currentTimeMillis();
        int mods = MouseEvent.SHIFT_DOWN_MASK | MouseEvent.BUTTON1_DOWN_MASK;
        dispatchEvent(mouse(MouseEvent.MOUSE_PRESSED, now, mods, x0, 40, 1, false, MouseEvent.BUTTON1));
        dispatchEvent(mouse(MouseEvent.MOUSE_DRAGGED, now, mods, (x0 + x1) / 2, 40, 0, false, MouseEvent.NOBUTTON));
        dispatchEvent(mouse(MouseEvent.MOUSE_DRAGGED, now, mods, x1, 40, 0, false, MouseEvent.NOBUTTON));
        dispatchEvent(mouse(MouseEvent.MOUSE_RELEASED, now, mods & ~MouseEvent.BUTTON1_DOWN_MASK, x1, 40, 1, false, MouseEvent.BUTTON1));
    }

    /** 測試用：一般（不按 Shift）按下→拖曳→放開，模擬平移。 */
    void plainDragForTest(int x0, int x1) {
        long now = System.currentTimeMillis();
        int mods = MouseEvent.BUTTON1_DOWN_MASK;
        dispatchEvent(mouse(MouseEvent.MOUSE_PRESSED, now, mods, x0, 40, 1, false, MouseEvent.BUTTON1));
        dispatchEvent(mouse(MouseEvent.MOUSE_DRAGGED, now, mods, x1, 40, 0, false, MouseEvent.NOBUTTON));
        dispatchEvent(mouse(MouseEvent.MOUSE_RELEASED, now, 0, x1, 40, 1, false, MouseEvent.BUTTON1));
    }

    /** 測試用：模擬點一下圖。 */
    void clickForTest(int x) {
        long now = System.currentTimeMillis();
        dispatchEvent(mouse(MouseEvent.MOUSE_PRESSED, now, MouseEvent.BUTTON1_DOWN_MASK, x, 40, 1, false, MouseEvent.BUTTON1));
        dispatchEvent(mouse(MouseEvent.MOUSE_RELEASED, now, 0, x, 40, 1, false, MouseEvent.BUTTON1));
        dispatchEvent(mouse(MouseEvent.MOUSE_CLICKED, now, 0, x, 40, 1, false, MouseEvent.BUTTON1));
    }

    /** 測試用：按下 Esc（走實際的按鍵綁定）。 */
    boolean pressEscapeForTest() {
        KeyEvent ke = new KeyEvent(this, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED);
        return SwingUtilities.notifyAction(clearSelectionAction, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ke, this, 0);
    }

    /** 測試用：Esc 動作目前是否啟用（沒有區間時要停用，不吃掉別處的 Esc）。 */
    boolean escapeEnabledForTest() {
        return clearSelectionAction.isEnabled();
    }

    // ---- 縮放／平移（#1699） ----

    /** 底部捲動條的軌道寬度（與位置指示條同寬）。 */
    private int barTrackWidth() {
        return Math.max(1, plotRight() - LEFT);
    }

    /** y 座標是否落在底部捲動條的可點擊區。 */
    private boolean onScrollBar(int y) {
        return y >= getHeight() - KLineView.BAR_HIT;
    }

    /** 滑塊目前的 {x 偏移, 寬度}（相對軌道左緣）。 */
    private int[] currentThumb() {
        int n = candles.size();
        int v = visibleCount();
        return KLineView.thumb(barTrackWidth(), n - end - v, v, n);
    }

    /** 按下捲動條：點在滑塊上開始拖曳；點在滑塊左／右側的軌道則往較早／較新翻一頁。 */
    void pressScrollBar(int x) {
        int[] t = currentThumb();
        int rel = x - LEFT;
        if (rel >= t[0] && rel <= t[0] + t[1]) {
            barDragStartX = x;
            barDragStartEnd = end;
            return;
        }
        setEnd(KLineView.pageEnd(end, visibleCount(), candles.size(), rel < t[0]));
    }

    /** 拖曳滑塊：往右拖看較新、往左拖看較早（與一般捲動條相同）。 */
    void dragScrollBar(int x) {
        if (barDragStartX == Integer.MIN_VALUE) {
            return;
        }
        setEnd(KLineView.scrollEndByThumb(barDragStartEnd, x - barDragStartX, barTrackWidth(), visibleCount(), candles.size()));
    }

    void releaseScrollBar() {
        barDragStartX = Integer.MIN_VALUE;
    }

    /** 測試用：按下捲動條（模擬點擊位置 x）。 */
    void pressScrollBarForTest(int x) {
        pressScrollBar(x);
    }

    void dragScrollBarForTest(int x) {
        dragScrollBar(x);
    }

    int[] thumbForTest() {
        return currentThumb();
    }

    /** 縮放狀態改變（按鈕要更新可按狀態）時通知。 */
    void setViewListener(Runnable r) {
        this.viewListener = r;
    }

    private void fireView() {
        repaint();
        if (viewListener != null) {
            viewListener.run();
        }
    }

    /** 目前實際可視根數。 */
    int visibleCount() {
        int n = candles.size();
        if (n == 0) {
            return 0;
        }
        if (visibleReq <= 0) {
            return KLineView.defaultVisible(plotRight() - LEFT, n);
        }
        return KLineView.clampVisible(visibleReq, n);
    }

    int endOffset() {
        return end;
    }

    boolean isZoomed() {
        return !candles.isEmpty() && visibleCount() < candles.size();
    }

    boolean canZoomIn() {
        int n = candles.size();
        return n > 0 && visibleCount() > KLineView.clampVisible(0, n);
    }

    boolean canZoomOut() {
        return isZoomed();
    }

    /** 縮放一格；anchor 為游標在圖內的 0..1 位置。 */
    private void zoom(boolean in, double anchor) {
        int n = candles.size();
        if (n == 0) {
            return;
        }
        int oldV = visibleCount();
        int newV = KLineView.zoomVisible(oldV, n, in);
        if (newV == oldV) {
            return;
        }
        int newEnd = KLineView.zoomEnd(oldV, end, newV, n, anchor);
        visibleReq = newV;
        end = newEnd;
        curVisible = newV;
        yLock = null;
        fireView();
    }

    /** 按鈕縮放：貼最新端時以右緣為錨點，否則以視窗中央。 */
    void zoomIn() {
        zoom(true, end == 0 ? 1.0 : 0.5);
    }

    void zoomOut() {
        zoom(false, end == 0 ? 1.0 : 0.5);
    }

    /** 「全部」：一次看完整段歷史。 */
    void zoomAll() {
        if (candles.isEmpty()) {
            return;
        }
        visibleReq = candles.size();
        end = 0;
        curVisible = visibleReq;
        yLock = null;
        fireView();
    }

    private void setEnd(int e) {
        if (e != end) {
            end = e;
            fireView();
        }
    }

    private void resetView() {
        selA = -1;
        selB = -1;
        selecting = false;
        clearSelectionAction.setEnabled(false);
        yLock = null;
        visibleReq = 0;
        end = 0;
        curVisible = 0;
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
        resetView();
        fireView();
    }

    /** 勾選／取消疊加第 i 條均線（0＝MA5、1＝MA20、2＝MA60）。 */
    void setMaVisible(int i, boolean on) {
        if (i >= 0 && i < maOn.length && maOn[i] != on) {
            maOn[i] = on;
            yLock = null;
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
        resetView();
        fireView();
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

    /** 測試用：目前可視區間的第一根索引（需先繪製過）。 */
    int firstForTest() {
        return first;
    }

    int rightAxisForTest() {
        return rightAxis;
    }

    /** 測試用：設定可視根數與右側偏移（會鉗制）。 */
    void setViewForTest(int visible, int endOffset) {
        int n = candles.size();
        visibleReq = KLineView.clampVisible(visible, n);
        end = KLineView.clampEnd(endOffset, visibleReq, n);
        curVisible = visibleReq;
        yLock = null;
        fireView();
    }

    /** 測試用：模擬左右拖曳平移到指定的右側偏移（不重算 Y 軸）。 */
    void panToForTest(int endOffset) {
        setEnd(KLineView.clampEnd(endOffset, visibleCount(), candles.size()));
    }

    /** 測試用：目前 Y 軸 {lo, hi, step}（需先繪製過）。 */
    double[] yRangeForTest() {
        return yLock == null ? null : yLock.clone();
    }

    /** 測試用：x 座標對應到的那根 K 棒索引（需先繪製過）。 */
    int indexAtForTest(int x) {
        return indexAt(x);
    }

    private static final int LEFT = 8;
    private static final int LINE_H = 15;

    private int plotRight() {
        return getWidth() - rightAxis;
    }

    private int indexAt(int x) {
        if (candles.isEmpty() || x < LEFT || x > plotRight()) {
            return -1;
        }
        int i = first + (int) ((x - LEFT) / slot);
        int last = candles.size() - end - 1;
        return i >= first && i <= last ? i : -1;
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
        int h = getHeight();
        int n = candles.size();
        g.setFont(small);
        FontMetrics sm = g.getFontMetrics();
        int border = getInsets().right;
        // 右側價格刻度寬度：先以全部歷史的價格範圍估，再依可視區間實際標籤校正，確保不壓到邊框（#1699）
        double[] all = KLineView.priceRange(candles, ma, maOn, 0, n - 1);
        rightAxis = KLineView.rightAxisWidth(sm, all[0], all[1], border);
        int w = 0;
        int visible = 1;
        int last = n - 1;
        double[] range = all;
        for (int pass = 0; pass < 4; pass++) {
            w = Math.max(1, getWidth() - rightAxis - LEFT);
            if (visibleReq <= 0) {
                int bw0 = Math.max(3, Math.min(14, w / Math.max(1, Math.min(n, 120))));
                visible = Math.max(1, Math.min(n, w / bw0));
                slot = bw0;
            } else {
                visible = KLineView.clampVisible(visibleReq, n);
                slot = (double) w / visible;
            }
            end = KLineView.clampEnd(end, visible, n);
            curVisible = visible;
            first = n - end - visible;
            last = first + visible - 1;
            // #1817：Y 軸鎖定成整齊刻度，左右平移只要價位還在區間內就完全不動
            range = KLineView.lockRange(yLock, KLineView.priceRange(candles, ma, maOn, first, last));
            int need = KLineView.rightAxisWidth(sm, range, border);
            if (need <= rightAxis) {
                break;
            }
            rightAxis = need;
        }
        yLock = range;
        int state = (visible > Math.min(KLineView.MIN_VISIBLE, n) ? 1 : 0) | (visible < n ? 2 : 0);
        if (state != notifiedState) {
            notifiedState = state;
            if (viewListener != null) {
                SwingUtilities.invokeLater(viewListener);
            }
        }
        // 頂部說明：當根開高低收量＋均線值；寬度不夠就換行，不截字
        int show = hover >= first && hover <= last ? hover : last;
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
        int priceBottom = h - volH - 26;
        int volTop = priceBottom + 8;
        int volBottom = h - 20;
        // Y 軸：縮放時依可視區間（含顯示中的均線）取整齊刻度，放大近期不會被多年前的極值壓扁；平移時固定（#1817）
        double lo = range[0];
        double hi = range[1];
        long vmax = KLineView.volumeMax(candles, first, last);
        // 格線與右側價格刻度
        g.setFont(small);
        DecimalFormat pf = axisFormat(range);
        Color axisInk = StateColors.ensureContrast(CandyTheme.MUTED, getBackground(), StateColors.MIN_CONTRAST);
        // 深色底用核心的深灰格線，白色格線在黑底上太刺眼（#1817）
        Color grid = gridColor(getBackground());
        for (double val : KLineView.ticks(range)) {
            int y = y(val, hi, lo, priceTop, priceBottom);
            g.setColor(grid);
            g.drawLine(LEFT, y, plotRight(), y);
            g.setColor(axisInk);
            String lab = pf.format(val);
            int lx = Math.min(plotRight() + KLineView.LABEL_GAP, getWidth() - border - KLineView.RIGHT_MARGIN - sm.stringWidth(lab));
            g.drawString(lab, lx, y + sm.getAscent() / 2 - 1);
        }
        g.setColor(grid);
        g.drawLine(LEFT, volBottom, plotRight(), volBottom);
        g.setColor(CandyTheme.EDGE);
        g.drawRect(LEFT - 1, priceTop - 1, w + 1, priceBottom - priceTop + 2);
        // 日期刻度（約每 80px 一個）
        DateTimeFormatter df = period == Candles.Period.DAY ? DateTimeFormatter.ofPattern("MM/dd")
                : DateTimeFormatter.ofPattern("yyyy/MM");
        int lastLabelX = -1000;
        g.setColor(axisInk);
        for (int i = first; i <= last; i++) {
            int x = LEFT + (int) Math.round((i - first) * slot);
            if (x - lastLabelX >= 80) {
                String s = Candles.localDate(candles.get(i).time, gmtOffset).format(df);
                if (x + sm.stringWidth(s) <= plotRight()) {
                    g.drawString(s, x, h - 8);
                    lastLabelX = x;
                }
            }
        }
        // 蠟燭與量
        g.setStroke(new BasicStroke(1f));
        int bw = slot >= 6 ? (int) Math.round(slot * 0.72) : Math.max(1, (int) slot - 1);
        for (int i = first; i <= last; i++) {
            Candle c = candles.get(i);
            int cx = LEFT + (int) Math.round((i - first + 0.5) * slot);
            Color col = c.up() ? UP : (c.down() ? DOWN : FLAT);
            int yH = y(c.high, hi, lo, priceTop, priceBottom);
            int yL = y(c.low, hi, lo, priceTop, priceBottom);
            int yO = y(c.open, hi, lo, priceTop, priceBottom);
            int yC = y(c.close, hi, lo, priceTop, priceBottom);
            g.setColor(col);
            g.drawLine(cx, yH, cx, yL);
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
            for (int i = first; i <= last && i < ma[k].length; i++) {
                double v = ma[k][i];
                if (Double.isNaN(v)) {
                    px = Integer.MIN_VALUE;
                    continue;
                }
                int x = LEFT + (int) Math.round((i - first + 0.5) * slot);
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
        // 區間選取：半透明底色＋兩端線
        if (selA >= 0 && selB >= 0 && selA != selB) {
            boolean dark = StateColors.luminance(getBackground()) < 0.179;
            int sLo = Math.min(selA, selB);
            int sHi = Math.max(selA, selB);
            int vl = Math.max(sLo, first);
            int vr = Math.min(sHi, last);
            if (vl <= vr) {
                int x0 = LEFT + (int) Math.round((vl - first) * slot);
                int x1 = LEFT + (int) Math.round((vr - first + 1) * slot);
                g.setColor(dark ? new Color(90, 160, 255, 56) : new Color(0, 70, 170, 40));
                g.fillRect(x0, priceTop, Math.max(1, x1 - x0), volBottom - priceTop);
                g.setColor(dark ? new Color(140, 190, 255) : new Color(0, 70, 170));
                for (int idx : new int[] {sLo, sHi}) {
                    if (idx >= first && idx <= last) {
                        int lx = LEFT + (int) Math.round((idx - first + 0.5) * slot);
                        g.drawLine(lx, priceTop, lx, volBottom);
                    }
                }
            }
        }
        // 滑鼠所在那根
        if (hover >= first && hover <= last) {
            int cx = LEFT + (int) Math.round((hover - first + 0.5) * slot);
            g.setColor(new Color(0, 0, 128, 90));
            g.drawLine(cx, priceTop, cx, volBottom);
        }
        // 放大時的位置指示條
        if (visible < n) {
            int[] th = KLineView.thumb(w, first, visible, n);
            g.setColor(grid);
            g.fillRect(LEFT, h - 6, w, KLineView.BAR_HEIGHT);
            g.setColor(CandyTheme.MUTED);
            g.fillRect(LEFT + th[0], h - 6, th[1], KLineView.BAR_HEIGHT);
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
        if (selA >= 0 && selB >= 0 && selA != selB) {
            paintRangeBox(g, im, priceTop, w);
        }
        g.dispose();
    }

    /** 區間說明框：放在選取區間的另一側，底色與框線跟著主題，漲跌色對框底調到對比 ≥ 4.5。 */
    private void paintRangeBox(Graphics2D g, FontMetrics im, int priceTop, int plotW) {
        KLineView.RangeChange r = KLineView.rangeChange(candles, selA, selB);
        if (r == null) {
            return;
        }
        String[] lines = rangeLines(candles, r, gmtOffset, period);
        int textW = 0;
        for (String s : lines) {
            textW = Math.max(textW, im.stringWidth(s));
        }
        int boxW = textW + 14;
        int boxH = lines.length * LINE_H + 8;
        int center = (Math.min(selA, selB) + Math.max(selA, selB)) / 2;
        boolean selOnRight = center - first > curVisible / 2;
        int bx = selOnRight ? LEFT + 6 : plotRight() - boxW - 6;
        bx = Math.max(LEFT, Math.min(bx, plotRight() - boxW));
        int by = priceTop + 6;
        Color bg = getBackground();
        g.setColor(new Color(bg.getRed(), bg.getGreen(), bg.getBlue(), 240));
        g.fillRect(bx, by, boxW, boxH);
        g.setColor(CandyTheme.EDGE);
        g.drawRect(bx, by, boxW - 1, boxH - 1);
        Color ink = StateColors.ensureContrast(CandyTheme.INK, bg, StateColors.MIN_CONTRAST);
        Color base = r.change > 1e-9 ? UP : (r.change < -1e-9 ? DOWN : FLAT);
        Color tone = StateColors.ensureContrast(base, bg, StateColors.MIN_CONTRAST);
        g.setFont(im.getFont());
        int ty = by + 4 + im.getAscent();
        for (int i = 0; i < lines.length; i++) {
            g.setColor(i == 2 ? tone : ink);
            g.drawString(lines[i], bx + 7, ty);
            ty += LINE_H;
        }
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

    /** 格線顏色：深色底用核心深灰格線，淺色底沿用淡灰。 */
    static Color gridColor(Color bg) {
        return bg != null && StateColors.luminance(bg) < 0.179 ? new Color(0x2D, 0x37, 0x48) : GRID;
    }

    /** 整齊刻度的標籤格式：小數位數剛好表達刻度間距（例如間距 2.5 顯示一位、50 不顯示小數）。 */
    static DecimalFormat axisFormat(double[] range) {
        double step = range.length > 2 ? range[2] : 1;
        int d = 0;
        while (d < 4 && Math.abs(step * Math.pow(10, d) - Math.rint(step * Math.pow(10, d))) > 1e-6) {
            d++;
        }
        StringBuilder p = new StringBuilder("#,##0");
        if (d > 0) {
            p.append('.');
            for (int i = 0; i < d; i++) {
                p.append('0');
            }
        }
        return new DecimalFormat(p.toString());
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
