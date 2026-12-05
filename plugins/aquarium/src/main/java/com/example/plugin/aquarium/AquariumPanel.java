package com.example.plugin.aquarium;

import com.example.ui.CandyButton;
import com.example.ui.UiFonts;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * 「像素水族箱」分頁（#1295）：純 Swing 2D，不用內嵌瀏覽器。
 * 分頁看不到時（切到別的分頁、視窗隱藏）計時器與網路輪詢全部停掉；不彈窗、不搶焦點、不發聲。
 */
public final class AquariumPanel extends JPanel {

    static final int FRAME_MS = 60;
    static final long POLL_MS = 30_000L;
    static final long POST_GAP_MS = 1_200L;
    static final String HINT = "點水面灑飼料；滑鼠移到魚身上看名字";
    static final String OFFLINE_TEXT = "離線展示缸（啟用連線後與網頁版同缸）";

    private final Supplier<String> serverUrl;
    private final AquariumSim sim = new AquariumSim(System.nanoTime());
    private BufferedImage canvas = new BufferedImage(AquariumSim.W, AquariumSim.H, BufferedImage.TYPE_INT_RGB);
    private final Canvas view = new Canvas();
    /** 標題列文字色：深藍底上的淺色。 */
    static final Color STATUS_FG = new Color(0xE6F6FF);
    static final String WATER_HINT = "餵藻類能變清";
    /**
     * 主程式的夜間主題會把淺色字改成深色（在深藍標題列上看不到），
     * 所以這個標籤固定用自己的淺色。
     */
    private final JLabel status = fixedColorLabel(STATUS_FG);
    /** 混濁時的灰色小提示；窄的時候 JLabel 會自己變成「…」。 */
    private final JLabel waterHint = fixedColorLabel(new Color(0x8FB3CC));

    static final Color BAR_BG = new Color(0x0A2846);

    /** 主程式主題會把透明面板改成淺灰底；標題列裡的面板固定透明。 */
    private static JPanel clearPanel(java.awt.LayoutManager layout) {
        return new JPanel(layout) {
            @Override
            public boolean isOpaque() {
                return false;
            }
        };
    }

    private static JLabel fixedColorLabel(Color fg) {
        return new JLabel() {
            @Override
            public Color getForeground() {
                return fg;
            }
        };
    }
    private final Timer timer;
    private final ExecutorService net = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pixel-aquarium-net");
        t.setDaemon(true);
        return t;
    });

    private AquariumState state = AquariumState.demo();
    private boolean live;
    private long nextPoll;
    private long lastPost;
    private double time;
    private long lastFrame;
    private volatile boolean polling;
    private String shownText = "";

    /** @param serverUrl 回傳目前要連的伺服器網址；沒啟用連線時回傳 null 或空字串（在 Swing 事件緒呼叫）。 */
    public AquariumPanel(Supplier<String> serverUrl) {
        super(new BorderLayout(0, 0));
        this.serverUrl = serverUrl == null ? () -> null : serverUrl;
        setOpaque(true);
        setBackground(new Color(0x0A2846));
        setBorder(null);

        status.setFont(UiFonts.chinesePlain(12));
        CandyButton refresh = new CandyButton("重新整理", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        refresh.setFont(UiFonts.chinesePlain(12));
        refresh.setFocusable(false);
        refresh.setToolTipText("立刻向伺服器取得最新的魚缸");
        refresh.addActionListener(e -> {
            nextPoll = 0;
            pollIfDue();
        });
        CandyButton bubble = new CandyButton("吐泡泡", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        bubble.setFont(UiFonts.chinesePlain(12));
        bubble.setFocusable(false);
        bubble.addActionListener(e -> {
            double x = 12 + Math.random() * (AquariumSim.W - 24);
            addBubble(x, AquariumSim.FLOOR - 4);
        });
        JPanel buttons = clearPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        buttons.add(bubble);
        buttons.add(refresh);
        JPanel top = new JPanel(new BorderLayout(6, 0)) {
            @Override
            public Color getBackground() {
                return BAR_BG;
            }

            @Override
            public boolean isOpaque() {
                return true;
            }
        };
        top.setBorder(new EmptyBorder(2, 6, 2, 4));
        int barH = Math.max(28, bubble.getPreferredSize().height + 6);
        top.setPreferredSize(new Dimension(10, barH));
        top.setMinimumSize(new Dimension(10, barH));
        status.setToolTipText(HINT);
        waterHint.setFont(UiFonts.chinesePlain(11));
        waterHint.setMinimumSize(new Dimension(0, 0));
        status.setMinimumSize(new Dimension(0, 0));
        JPanel texts = clearPanel(new BorderLayout(6, 0));
        texts.add(status, BorderLayout.WEST);
        texts.add(waterHint, BorderLayout.CENTER);
        top.add(texts, BorderLayout.CENTER);
        top.add(buttons, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);

        sim.sync(state);
        timer = new Timer(FRAME_MS, e -> tick());
        timer.setCoalesce(true);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & (HierarchyEvent.SHOWING_CHANGED | HierarchyEvent.DISPLAYABILITY_CHANGED)) != 0) {
                syncRunning();
            }
        });
        refreshStatus();
    }

    // ---------------------------------------------------------------- 生命週期

    private void syncRunning() {
        if (isShowing()) {
            lastFrame = System.nanoTime();
            nextPoll = 0;
            timer.start();
        } else {
            timer.stop();
        }
    }

    /** 外掛停用／視窗關閉時呼叫。 */
    public void dispose() {
        timer.stop();
        net.shutdownNow();
    }

    boolean isAnimatingForTests() {
        return timer.isRunning();
    }

    // ---------------------------------------------------------------- 動畫

    private void tick() {
        long now = System.nanoTime();
        double dt = Math.min(0.2, (now - lastFrame) / 1e9);
        lastFrame = now;
        advance(dt);
        pollIfDue();
        view.repaint();
    }

    /** 往前推 dt 秒並重畫小畫布（測試可直接呼叫）。 */
    void advance(double dt) {
        time += dt;
        sim.step(dt);
        renderCanvas();
    }

    private void renderCanvas() {
        Graphics2D g = canvas.createGraphics();
        try {
            AquariumArt.paint(g, sim, state, time);
        } finally {
            g.dispose();
        }
    }

    // ---------------------------------------------------------------- 網路（背景執行緒，結果回事件緒）

    private void pollIfDue() {
        long nowMs = System.currentTimeMillis();
        if (nowMs < nextPoll || polling) {
            return;
        }
        nextPoll = nowMs + POLL_MS;
        AquariumApi api = AquariumApi.forUrl(serverUrl.get());
        if (api == null) {
            if (live) {
                live = false;
                state = AquariumState.demo();
                sim.sync(state);
            }
            refreshStatus();
            return;
        }
        polling = true;
        net.execute(() -> {
            AquariumState fetched = null;
            try {
                fetched = api.fetchState();
            } catch (Exception ignored) {
                // 安靜失敗：保留上次畫面
            }
            AquariumState result = fetched;
            SwingUtilities.invokeLater(() -> {
                polling = false;
                applyFetched(result);
            });
        });
    }

    void applyFetched(AquariumState fetched) {
        if (fetched != null) {
            live = true;
            state = fetched;
            sim.sync(fetched);
        } else if (!live) {
            state = AquariumState.demo();
        }
        refreshStatus(fetched == null);
    }

    private void refreshStatus() {
        refreshStatus(false);
    }

    private void refreshStatus(boolean failed) {
        String text;
        if (live && !failed) {
            text = "共養缸 · " + state.creatures.size() + "/" + state.cap + " 隻 · "
                    + waterText(state);
        } else if (live) {
            text = "連線暫時失敗，顯示上次的魚缸 · " + state.creatures.size() + " 隻";
        } else {
            text = failed ? "連線失敗，改顯示離線展示缸" : OFFLINE_TEXT;
        }
        shownText = text;
        boolean murky = live && !failed && !state.clear;
        status.setText(text);
        waterHint.setText(murky ? WATER_HINT : "");
        String tip = (live ? "與網頁版同一缸。" : "") + (murky ? "水質 0–100，80 以上算清澈；在網頁版餵藻類能讓水變清。" : "") + HINT;
        status.setToolTipText(tip);
        waterHint.setToolTipText(tip);
    }

    /** 「水質 64」或「水質清澈」；舊伺服器沒給數字時退回文字。 */
    static String waterText(AquariumState s) {
        if (s.clear) {
            return "水質清澈";
        }
        if (s.hasClarity()) {
            return "水質 " + (int) Math.floor(s.clarity);
        }
        return "水質偏混濁";
    }


    String statusTextForTests() {
        return shownText;
    }

    // ---------------------------------------------------------------- 互動

    /** 在小畫布座標灑飼料；有連線時同步送出（有節流，失敗安靜略過）。 */
    void dropFood(double x, double y) {
        sim.dropFood(x, y);
        if (!live) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastPost < POST_GAP_MS) {
            return;
        }
        lastPost = now;
        AquariumApi api = AquariumApi.forUrl(serverUrl.get());
        if (api != null) {
            net.execute(() -> api.feed(x / AquariumSim.W, y / AquariumSim.H));
        }
    }

    private void addBubble(double x, double y) {
        sim.bubble(x, y);
    }

    AquariumSim simForTests() {
        return sim;
    }

    JComponent viewForTests() {
        return view;
    }

    void applyStateForTests(AquariumState s) {
        applyFetched(s);
    }

    /**
     * 依目前畫布大小換成整數倍像素格，讓畫面鋪滿分頁、不留黑邊。
     * 格數對齊網頁 {@code pixelScaleFor}：最小邊約每 150 邏輯像素 2 格起跳。
     */
    void fitCanvas() {
        int vw = Math.max(1, view.getWidth());
        int vh = Math.max(1, view.getHeight());
        if (vw <= 1 || vh <= 1) {
            return;
        }
        int minSide = Math.min(vw, vh);
        int scale = Math.max(2, (int) Math.round(minSide / 150.0));
        int pw = Math.max(64, vw / scale);
        int ph = Math.max(64, vh / scale);
        if (canvas.getWidth() == pw && canvas.getHeight() == ph) {
            return;
        }
        canvas = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
        sim.resize(pw, ph);
        renderCanvas();
    }

    int toolbarHeightForTests() {
        return getComponentCount() == 0 ? 0 : getComponent(0).getHeight();
    }

    /** 鋪滿分頁的像素畫布，用最近鄰放大。 */
    private final class Canvas extends JComponent {
        Canvas() {
            setPreferredSize(new Dimension(AquariumSim.W * 2, AquariumSim.H * 2));
            setMinimumSize(new Dimension(64, 64));
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    fitCanvas();
                }
            });
            setToolTipText("");
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    double[] p = toWorld(e.getX(), e.getY());
                    if (p == null) {
                        return;
                    }
                    if (SwingUtilities.isRightMouseButton(e)) {
                        addBubble(p[0], p[1]);
                    } else if (p[1] < sim.floor()) {
                        dropFood(p[0], p[1]);
                    }
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    double[] p = toWorld(e.getX(), e.getY());
                    AquariumSim.Swimmer s = p == null ? null : sim.swimmerAt(p[0], p[1], 12);
                    String tip = s == null ? null : s.creature.label();
                    if (tip == null ? getToolTipText() != null : !tip.equals(getToolTipText())) {
                        setToolTipText(tip);
                    }
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        private double[] toWorld(int mx, int my) {
            int vw = Math.max(1, getWidth());
            int vh = Math.max(1, getHeight());
            fitCanvas();
            double x = mx * (canvas.getWidth() / (double) vw);
            double y = my * (canvas.getHeight() / (double) vh);
            if (x < 0 || y < 0 || x >= canvas.getWidth() || y >= canvas.getHeight()) {
                return null;
            }
            return new double[] {x, y};
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            fitCanvas();
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
                g.drawImage(canvas, 0, 0, getWidth(), getHeight(), null);
            } finally {
                g.dispose();
            }
        }
    }
}
