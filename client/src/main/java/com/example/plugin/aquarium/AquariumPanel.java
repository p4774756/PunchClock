package com.example.plugin.aquarium;

import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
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

    static final int FRAME_MS = 80;
    static final long POLL_MS = 30_000L;
    static final long POST_GAP_MS = 1_200L;
    static final String HINT = "點水面灑飼料；滑鼠移到魚身上看名字";
    static final String OFFLINE_TEXT = "離線展示缸（啟用連線後與網頁版同缸）";

    private final Supplier<String> serverUrl;
    private final AquariumSim sim = new AquariumSim(System.nanoTime());
    private final BufferedImage canvas = new BufferedImage(AquariumSim.W, AquariumSim.H, BufferedImage.TYPE_INT_RGB);
    private final Canvas view = new Canvas();
    private final JLabel status = new JLabel();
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
        super(new BorderLayout(0, 6));
        this.serverUrl = serverUrl == null ? () -> null : serverUrl;
        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        setBorder(new EmptyBorder(8, 8, 8, 8));

        status.setFont(UiFonts.chinesePlain(12));
        status.setForeground(CandyTheme.INK);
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
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        buttons.setOpaque(false);
        buttons.add(bubble);
        buttons.add(refresh);
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setOpaque(false);
        top.add(status, BorderLayout.CENTER);
        top.add(buttons, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);
        JLabel hint = new JLabel(HINT);
        hint.setFont(UiFonts.chinesePlain(11));
        hint.setForeground(CandyTheme.MUTED);
        add(hint, BorderLayout.SOUTH);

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
            text = "共養缸（與網頁版同步）· " + state.creatures.size() + "/" + state.cap + " 隻"
                    + (state.clear ? "" : " · 水有點混濁");
        } else if (live) {
            text = "連線暫時失敗，顯示上次的魚缸 · " + state.creatures.size() + " 隻";
        } else {
            text = failed ? "連線失敗，改顯示離線展示缸" : OFFLINE_TEXT;
        }
        shownText = text;
        status.setText(text);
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

    /** 小畫布，放大成最大整數倍（保持像素銳利）並置中。 */
    private final class Canvas extends JComponent {
        Canvas() {
            setPreferredSize(new Dimension(AquariumSim.W * 3, AquariumSim.H * 3));
            setMinimumSize(new Dimension(AquariumSim.W, AquariumSim.H));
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
                    } else if (p[1] < AquariumSim.FLOOR) {
                        dropFood(p[0], p[1]);
                    }
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    double[] p = toWorld(e.getX(), e.getY());
                    AquariumSim.Swimmer s = p == null ? null : sim.swimmerAt(p[0], p[1], 9);
                    String tip = s == null ? null : s.creature.label();
                    if (tip == null ? getToolTipText() != null : !tip.equals(getToolTipText())) {
                        setToolTipText(tip);
                    }
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        private int scale() {
            return Math.max(1, Math.min(getWidth() / AquariumSim.W, getHeight() / AquariumSim.H));
        }

        private double[] toWorld(int mx, int my) {
            int s = scale();
            int ox = (getWidth() - AquariumSim.W * s) / 2;
            int oy = (getHeight() - AquariumSim.H * s) / 2;
            double x = (mx - ox) / (double) s;
            double y = (my - oy) / (double) s;
            if (x < 0 || y < 0 || x >= AquariumSim.W || y >= AquariumSim.H) {
                return null;
            }
            return new double[] {x, y};
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setColor(new Color(0x10243A));
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                int s = scale();
                int w = AquariumSim.W * s;
                int h = AquariumSim.H * s;
                g.drawImage(canvas, (getWidth() - w) / 2, (getHeight() - h) / 2, w, h, null);
            } finally {
                g.dispose();
            }
        }
    }
}
