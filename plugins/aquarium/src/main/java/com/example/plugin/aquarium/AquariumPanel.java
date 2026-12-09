package com.example.plugin.aquarium;

import com.example.ui.CandyButton;
import com.example.ui.UiFonts;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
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
import java.awt.HeadlessException;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusAdapter;
import java.awt.event.InputEvent;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.prefs.Preferences;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 「像素水族箱」分頁（#1295）：純 Swing 2D，不用內嵌瀏覽器。
 * 分頁看不到時（切到別的分頁、視窗隱藏）計時器與網路輪詢（含 SSE）全部停掉；不彈窗、不搶焦點、不發聲。
 * <p>#1405：點一下水族箱後，方向鍵／WASD 可以駕駛潛水艇（沿用網頁 #1360 的 claim／pose／release，全站一艘）。
 * #1407：缸下方一排餵食按鈕（薄片、豐年蝦、海藻錠）加同步狀態小字。
 * #1435：餵食鈕有選中狀態並記住上次選的；拿掉多餘的「重新整理」（仍會定時自動同步）；
 * 混濁時畫面依水質濃度變濁。
 * #1445：缸下方一行低調作者署名與可複製信箱，不彈窗、不搶焦點、無音效。
 * #1440：不再自動補魚，上排有「放魚」進入點擊放置模式（同網頁的 {@code POST /api/aquarium/fish}，同樣的物種上限與缸上限）；
 * 幼魚小而淡、長老魚深色帶斑點游得慢，懸停顯示「小丑魚・成魚・還能活約 2 天」；老死的翻白肚浮上水面、變骨頭沉到沙上。
 * 全部是安靜的畫面變化，不彈窗、不搶焦點、不發聲。
 */
public final class AquariumPanel extends JPanel {

    static final int FRAME_MS = 60;
    static final long POLL_MS = 30_000L;
    static final long POST_GAP_MS = 1_200L;
    static final String HINT = "點水面灑飼料；點魚逗牠；按住或拖曳吐泡泡引魚；滑鼠移到魚身上看名字；點一下水族箱後，用方向鍵或 WASD 操控潛水員";
    /** 停手這麼久就把潛水艇交還、回到自己游。 */
    static final long DRIVE_IDLE_MS = 20_000L;
    static final int DRIVE_FRAME_MS = 33;
    static final long FEED_COOLDOWN_MS = 800L;
    static final String NOTE_SYNCED = "已同步共養缸";
    static final String NOTE_OFFLINE = "離線展示缸";
    static final String NOTE_FAILED = "連線暫時失敗，僅本機";
    /** #1514 駕駛提示：順便告訴大家空白鍵可以發射；窄的時候改用短版。 */
    static final String NOTE_DRIVE = "方向鍵／WASD 游動 · 空白鍵 發射";
    static final String NOTE_DRIVE_SHORT = "方向鍵/WASD 游動 · 空白 發射";
    /** #1517 手上有道具時的提示尾巴。 */
    static final String NOTE_ITEM = " · F 使用道具";
    static final String NOTE_ITEM_SHORT = " · F 道具";
    /** #1514 「魚雷」鈕 tooltip：註明快捷鍵。 */
    static final String TORPEDO_TIP = "潛水員發射泡泡槍（快捷鍵：空白鍵）：不傷魚，打到魚只會嚇散，打到別的潛水員會震開";
    static final String NOTE_OTHER = "有人正在操控潛水員";
    /** #1466 潛水艇滿了（伺服器 409 reason=full）時的一行安靜提示。 */
    static final String NOTE_FULL = "潛水員滿了（最多 4 位），等一下再下水";
    static final String NOTE_TIP = "點一下水族箱後，用方向鍵或 WASD 操控潛水員、Q／E 前後潛、空白鍵發射泡泡槍；停手一陣子或點到別處就自動交還。";

    /** 餵食按鈕：id 與網頁共養缸同一組（flake／shrimp／algae），說明字對齊網頁。 */
    static final String[][] FOODS = {
        {AquariumSim.FLAKE, "薄片", "大家都吃"},
        {AquariumSim.SHRIMP, "豐年蝦", "魚類最愛"},
        {AquariumSim.ALGAE, "海藻錠", "沉底・水更清"},
    };
    /** 放魚列的物種（順序與網頁 SPECIES 一致）：id、名稱。 */
    static final String[][] RELEASE_SPECIES = {
        {"tetra", "燈魚"}, {"clown", "小丑魚"}, {"angelfish", "神仙魚"}, {"tang", "黃倒吊"},
        {"seahorse", "海馬"}, {"puffer", "河豚"}, {"jelly", "水母"}, {"turtle", "海龜"},
        {"shrimp", "小蝦"}, {"crab", "小蟹"},
        // #1572 清潔生物（另計數量，不佔一般魚名額）
        {"pleco", "清道夫"}, {"nerite", "斑馬螺"}, {"amano", "大和米蝦"}, {"cory", "鼠魚"},
    };
    static final long QUIET_MSG_MS = 4_000L;
    /** #1574 魚缸外圍的底色（與分頁底色同一個深藍）。 */
    static final Color LETTERBOX_BG = new Color(0x0A2846);
    /** #1459 飼料圖示 8×8 放大 2 倍、生物圖示 22×16 放大 2 倍。 */
    static final int FOOD_ICON_SCALE = 2;
    static final int SPECIES_ICON_SCALE = 2;
    static final String OFFLINE_TEXT = "離線展示缸（啟用連線後與大家同缸）";
    static final String PREF_NODE = "com/example/punchclock/aquarium";
    static final String PREF_FOOD = "foodType";
    /** #1470 貝殼燈本機夜燈（對齊網頁 punchclock.aquarium.nightLight），只影響自己的畫面。 */
    static final String PREF_NIGHT = "nightLight";
    /** #1471 省電畫面（光影靜止、減料），記在本機。 */
    static final String PREF_LOW_POWER = "lowPower";
    /** #1475 音效開關（預設關；只有明確打開才出聲）。 */
    static final String PREF_SOUND = "sound";
    /** #1513 和平模式（打不到也不會被打），記在本機，開艇後同步給伺服器。 */
    static final String PREF_PEACE = "peace";
    static final String NOTE_SUNK = "潛水員被擊中，氧氣瓶噴光了，約 5 秒後在缸邊重生";
    static final long PEACE_SEND_GAP_MS = 1_500L;
    static final int LOW_POWER_FRAME_MS = 120;
    /** 選中餵食鈕的低調金邊，對齊網頁 aria-pressed 樣式。 */
    static final Color FOOD_SELECT_BORDER = new Color(0xFFE08A);
    static final Color FOOD_SELECT_BG = new Color(0x3C300C);

    private final Supplier<String> serverUrl;
    private final AquariumSim sim = new AquariumSim(System.nanoTime());
    private BufferedImage canvas = new BufferedImage(AquariumSim.W, AquariumSim.H, BufferedImage.TYPE_INT_RGB);
    private final Canvas view = new Canvas();
    /** #1471 日夜光影；本機時間（測試可固定小時）。 */
    private final AquariumLight light = new AquariumLight(AquariumSim.W, AquariumSim.H);
    /** #1534 本機鏡頭：開潛水艇時跟著自己那台的深度，只影響繪製與點擊換算。 */
    private final AquariumCamera camera = new AquariumCamera();
    /** #1472 三層視差。 */
    private final AquariumDepth depth = new AquariumDepth(AquariumSim.W, AquariumSim.H);
    private java.util.function.DoubleSupplier hourOfDay = () -> AquariumLight.localHour(java.time.LocalTime.now());
    /** 省電：光影靜止、減料、降低更新頻率（之後的視差也會關掉）。 */
    private boolean lowPower;
    /** #1515 省電開關：下方作者列右邊一行可點的小字（不搶焦點）。 */
    private final JLabel lowPowerToggle = fixedColorLabel(new Color(0x8FB3CC));
    /** #1513 和平模式開關：下方小字，伺服器支援對戰時才出現。 */
    private final JLabel peaceToggle = fixedColorLabel(new Color(0x8FB3CC));
    private boolean peace;
    private long lastPeaceSentAt = Long.MIN_VALUE / 2;
    private final AquariumBattleView battleView = new AquariumBattleView();
    /** #1515 「魚雷」鈕：只有駕駛自己的潛水艇時才出現。 */
    private CandyButton torpedoButton;
    /** #1517 「道具」鈕。 */
    private CandyButton itemButton;
    private boolean itemKeyDown;
    /** #1515 視窗是否縮小到工作列（測試可替換）。 */
    private java.util.function.BooleanSupplier iconified = this::windowIconified;
    private java.awt.Window watchedWindow;
    private final java.awt.event.WindowAdapter windowWatcher = new java.awt.event.WindowAdapter() {
        @Override
        public void windowIconified(java.awt.event.WindowEvent e) {
            syncRunning();
        }

        @Override
        public void windowDeiconified(java.awt.event.WindowEvent e) {
            syncRunning();
        }

        @Override
        public void windowStateChanged(java.awt.event.WindowEvent e) {
            syncRunning();
        }
    };
    /** #1475 合成音效：預設靜音，畫面看不到就安靜並釋放。 */
    private AquariumSound sound = new AquariumSound();
    private CandyButton soundButton;
    /** 標題列文字色：深藍底上的淺色。 */
    static final Color STATUS_FG = new Color(0xE6F6FF);
    static final String WATER_HINT = "餵藻類能變清";
    static final String AUTHOR_HANDLE = "p4774756";
    static final String AUTHOR_COPIED = "已複製信箱";
    /**
     * 主程式的夜間主題會把淺色字改成深色（在深藍標題列上看不到），
     * 所以這個標籤固定用自己的淺色。
     */
    private final JLabel status = fixedColorLabel(STATUS_FG);
    /** 混濁時的灰色小提示；窄的時候 JLabel 會自己變成「…」。 */
    private final JLabel waterHint = fixedColorLabel(new Color(0x8FB3CC));

    static final Color BAR_BG = new Color(0x0A2846);
    static final Color FOCUS_RING = new Color(0x8FB3CC);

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
    private final JLabel note = fixedColorLabel(STATUS_FG);
    /** #1445 缸下方一行作者小字；點一下複製信箱，不彈窗。 */
    private final JLabel authorLine = fixedColorLabel(new Color(0x8FB3CC));
    private final Timer authorCopiedTimer = new Timer(1800, e -> refreshAuthorLine());
    private Consumer<String> emailCopier = AquariumPanel::copyEmailQuietly;
    private boolean authorCopied;
    private final Random rnd = new Random();
    /** #1467 長按／拖曳連續吐泡。 */
    private final AquariumPointer pointer = new AquariumPointer(this::holdBubble);
    private final AquariumSubSync subSync;
    private final ExecutorService subNet = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pixel-aquarium-sub");
        t.setDaemon(true);
        return t;
    });
    private final AtomicInteger subPending = new AtomicInteger();
    private LongSupplier clockMs = System::currentTimeMillis;
    private boolean subSession;
    private int shownFullNotices;
    private long lastInputAt;
    private long lastFeedAt;
    private String selectedFood = AquariumSim.FLAKE;
    private final Preferences foodPrefs;
    private final List<CandyButton> foodButtons = new ArrayList<>();
    private final List<JPanel> foodWraps = new ArrayList<>();
    private final List<CandyButton> releaseSpeciesButtons = new ArrayList<>();
    private final List<JPanel> releaseSpeciesWraps = new ArrayList<>();
    private JPanel foodBar;
    private JPanel releaseBar;
    private boolean releaseMode;
    /** #1605 放魚列物種介紹小卡（缸上的子元件，不吃滑鼠）。 */
    private final AquariumSpeciesCard speciesCard = new AquariumSpeciesCard(this);
    private String selectedRelease = RELEASE_SPECIES[0][0];
    private double releaseGhostX = Double.NaN;
    private double releaseGhostY = Double.NaN;
    /** 套用選中外觀時會改 ButtonModel，不可再觸發餵食或改回選擇。 */
    private boolean stylingFood;
    private boolean stylingRelease;
    private boolean lastFailed;
    private String apiUrl;
    private AquariumApi apiCached;
    private AquariumSubStream stream;
    private final Timer timer;
    private final ExecutorService net = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pixel-aquarium-net");
        t.setDaemon(true);
        return t;
    });

    private CandyButton releaseButton;
    private Timer quietTimer;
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
        this(serverUrl, Preferences.userRoot().node(PREF_NODE));
    }

    AquariumPanel(Supplier<String> serverUrl, Preferences foodPrefs) {
        super(new BorderLayout(0, 0));
        this.serverUrl = serverUrl == null ? () -> null : serverUrl;
        this.foodPrefs = foodPrefs;
        this.selectedFood = loadFoodPreference(foodPrefs);
        sim.setNightLight(loadNightLight(foodPrefs));
        this.lowPower = loadBoolean(foodPrefs, PREF_LOW_POWER);
        this.peace = loadBoolean(foodPrefs, PREF_PEACE);
        light.setLowPower(lowPower);
        depth.setReduced(lowPower);
        setOpaque(true);
        setBackground(new Color(0x0A2846));
        setBorder(null);

        status.setFont(UiFonts.chinesePlain(12));
        // #1435：缸會定時自動同步，不再放「重新整理」。
        // #1515：上排只留「放魚」「音效」；吐泡泡用滑鼠（按住／拖曳、右鍵），「魚雷」只在駕駛時出現，省電移到下方小字列。
        CandyButton release = new CandyButton("放魚", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        release.setFont(UiFonts.chinesePlain(12));
        release.setFocusable(false);
        release.setToolTipText("點一下進入放魚模式：在缸裡點位置放出幼魚（與大家同一缸；再按一次或 Esc、右鍵結束）");
        release.addActionListener(e -> {
            if (stylingRelease) {
                return;
            }
            toggleReleaseMode();
        });
        releaseButton = release;
        // #1468 泡泡魚雷：不搶焦點的按鈕（沒鍵盤也能發射）；駕駛時也可按空白鍵
        CandyButton torpedo = new CandyButton("泡泡槍", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        torpedo.setFont(UiFonts.chinesePlain(12));
        torpedo.setFocusable(false);
        torpedo.setToolTipText(TORPEDO_TIP);
        torpedo.addActionListener(e -> fireTorpedo());
        torpedo.setVisible(false);
        torpedoButton = torpedo;
        // #1517 道具鈕：駕駛中、手上有道具時才出現（同魚雷鈕規則）；快捷鍵 F
        CandyButton itemBtn = new CandyButton("道具", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        itemBtn.setFont(UiFonts.chinesePlain(12));
        itemBtn.setFocusable(false);
        itemBtn.setToolTipText("使用撿到的道具（快捷鍵：F；手電筒要按住蓄力約 1 秒再放開）");
        itemBtn.addActionListener(e -> useItemByButton());
        itemBtn.setVisible(false);
        itemButton = itemBtn;
        CandyButton soundToggle = new CandyButton("音效", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        soundToggle.setFont(UiFonts.chinesePlain(12));
        soundToggle.setFocusable(false);
        soundToggle.setToolTipText("音效（預設關閉）：打開後才有輕柔水聲與互動音；畫面看不到時自動安靜");
        soundToggle.addActionListener(e -> {
            setSoundOn(!sound.isEnabled());
            SwingUtilities.invokeLater(this::styleSoundButton);
        });
        soundButton = soundToggle;
        sound.setEnabled(loadBoolean(foodPrefs, PREF_SOUND));
        styleSoundButton();
        JPanel buttons = clearPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        buttons.add(itemBtn);
        buttons.add(torpedo);
        buttons.add(release);
        buttons.add(soundToggle);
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
        int barH = Math.max(28, Math.max(torpedo.getPreferredSize().height, release.getPreferredSize().height) + 6);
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
        view.setLayout(null);
        view.add(speciesCard);
        add(view, BorderLayout.CENTER);

        add(buildSouthBar(), BorderLayout.SOUTH);
        subSync = new AquariumSubSync(() -> clockMs.getAsLong(), this::sendSub, (next, prev) -> updateNote());
        updateNote();

        sim.sync(state);
        timer = new Timer(idleFrameMs(), e -> tick());
        timer.setCoalesce(true);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & (HierarchyEvent.SHOWING_CHANGED | HierarchyEvent.DISPLAYABILITY_CHANGED
                    | HierarchyEvent.PARENT_CHANGED)) != 0) {
                watchWindow();
                syncRunning();
            }
        });
        refreshStatus();
    }

    // ---------------------------------------------------------------- 生命週期

    /** #1515 看得到才跑動畫：分頁顯示中、視窗沒縮小。 */
    boolean visibleNow() {
        return isShowing() && !iconified.getAsBoolean();
    }

    private boolean windowIconified() {
        java.awt.Window win = SwingUtilities.getWindowAncestor(this);
        return win instanceof java.awt.Frame
                && (((java.awt.Frame) win).getExtendedState() & java.awt.Frame.ICONIFIED) != 0;
    }

    /** 跟著目前的視窗收縮小／還原事件（換視窗時改掛到新的那個）。 */
    private void watchWindow() {
        java.awt.Window win = SwingUtilities.getWindowAncestor(this);
        if (win == watchedWindow) {
            return;
        }
        if (watchedWindow != null) {
            watchedWindow.removeWindowListener(windowWatcher);
            watchedWindow.removeWindowStateListener(windowWatcher);
        }
        watchedWindow = win;
        if (win != null) {
            win.addWindowListener(windowWatcher);
            win.addWindowStateListener(windowWatcher);
        }
    }

    void setIconifiedForTests(java.util.function.BooleanSupplier s) {
        iconified = s;
    }

    void syncRunningForTests() {
        syncRunning();
    }

    private void syncRunning() {
        updateSoundShown();
        if (visibleNow()) {
            if (timer.isRunning()) {
                return;
            }
            lastFrame = System.nanoTime();
            nextPoll = 0;
            timer.start();
        } else {
            timer.stop();
            // 分頁看不到：把潛水艇交還、關掉 SSE，網路完全安靜
            endSession(true);
            stopStream();
            subSync.reset();
        }
    }

    /** 外掛停用／視窗關閉時呼叫。 */
    public void dispose() {
        timer.stop();
        if (watchedWindow != null) {
            watchedWindow.removeWindowListener(windowWatcher);
            watchedWindow.removeWindowStateListener(windowWatcher);
            watchedWindow = null;
        }
        authorCopiedTimer.stop();
        speciesCard.hideCard();
        if (quietTimer != null) {
            quietTimer.stop();
        }
        endSession(true);
        stopStream();
        net.shutdownNow();
        subNet.shutdown();
        sound.close();
    }

    boolean isAnimatingForTests() {
        return timer.isRunning();
    }

    // ---------------------------------------------------------------- 動畫

    private void tick() {
        if (!visibleNow()) {
            // #1515 漏接縮小事件時也停下來（下次顯示再補上同步）
            syncRunning();
            return;
        }
        long now = System.nanoTime();
        double dt = Math.min(0.2, (now - lastFrame) / 1e9);
        lastFrame = now;
        pointer.tick(clockMs.getAsLong());
        // #1469 頭燈夜間加強：跟 #1471 日夜燈光同一個時段判斷（貝殼夜燈另外也算）
        light.refreshDaylight(clockMs.getAsLong(), hourOfDay.getAsDouble());
        sim.setClockNight(light.isNightPhase());
        updateSoundShown();
        advance(dt);
        torpedoHitSound();
        pollIfDue();
        if (stream != null) {
            stream.checkIdle(System.currentTimeMillis());
        }
        view.repaint();
    }

    AquariumCamera cameraForTests() {
        return camera;
    }

    /** 往前推 dt 秒並重畫小畫布（測試可直接呼叫）。 */
    void advance(double dt) {
        time += dt;
        updateSub();
        battleView.stepOwnSinking(sim, dt);
        battleView.setReduced(lowPower);
        battleView.step(sim, dt);
        sim.step(dt);
        light.step(dt);
        depth.step(dt);
        AquariumSubmarine own = sim.sub();
        camera.step(dt, subSession, own.z, own.drawX(), own.drawY(time), canvas.getWidth(), canvas.getHeight());
        renderCanvas();
    }

    private void renderCanvas() {
        light.resize(canvas.getWidth(), canvas.getHeight());
        depth.resize(canvas.getWidth(), canvas.getHeight());
        light.refreshDaylight(clockMs.getAsLong(), hourOfDay.getAsDouble());
        Graphics2D g = canvas.createGraphics();
        try {
            java.awt.geom.AffineTransform base = g.getTransform();
            AquariumArt.paint(g, sim, state, time, light, depth, camera);
            // #1517 道具泡泡、水雷、追蹤泡泡、雷射與聲納特效（跟魚同一層的鏡頭縮放）
            AquariumArt.layer(g, base, camera.idle() ? null : camera, AquariumCamera.MID,
                    canvas.getWidth(), canvas.getHeight());
            AquariumBattleArt.drawObjects(g, sim, battleView, time, lowPower);
        } finally {
            g.dispose();
        }
        // #1471 色溫與夜晚深藍罩：直接改畫布像素（查表，CPU 很輕）
        light.applyDaylight(canvas, canvas.getWidth(), canvas.getHeight(), sim.decorFx().night);
    }

    // ---------------------------------------------------------------- 網路（背景執行緒，結果回事件緒）

    private void pollIfDue() {
        long nowMs = System.currentTimeMillis();
        if (nowMs < nextPoll || polling) {
            return;
        }
        nextPoll = nowMs + POLL_MS;
        AquariumApi api = currentApi();
        if (api == null) {
            stopStream();
            if (live) {
                live = false;
                state = AquariumState.demo();
                sim.sync(state);
            }
            refreshStatus();
            return;
        }
        ensureStream(api);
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
        speciesCard.refresh();
    }

    private void refreshStatus() {
        refreshStatus(false);
    }

    private void refreshStatus(boolean failed) {
        lastFailed = failed;
        String text;
        if (live && !failed) {
            text = "共養缸 · " + state.aliveCount() + "/" + state.cap + " 隻 · "
                    + cleanerText(state) + " · " + waterText(state);
        } else if (live) {
            text = "連線暫時失敗，顯示上次的魚缸 · " + state.aliveCount() + " 隻";
        } else {
            text = failed ? "連線失敗，改顯示離線展示缸" : OFFLINE_TEXT;
        }
        shownText = text;
        boolean murky = live && !failed && !state.clear;
        status.setText(text);
        waterHint.setText(!quietText.isEmpty() ? quietText : (murky ? WATER_HINT : ""));
        String tip = (live ? "與大家同一缸。" : "") + (murky ? "水質 0–100，80 以上算清澈；餵藻類能讓水變清。" : "") + HINT;
        status.setToolTipText(tip);
        waterHint.setToolTipText(tip);
        updateNote();
    }

    // ---------------------------------------------------------------- 放魚（#1440 / 點擊放置）

    /** 整缸是否已到總數上限（只看總數，不看魚種）。 */
    boolean tankFull() {
        return state.residentCount() >= state.cap;
    }

    /** #1572 這個物種現在放不放得下：清潔生物看清潔上限，其他看整缸總數。 */
    boolean fullFor(String species) {
        return AquariumState.isCleaner(species) ? state.cleanersFull() : tankFull();
    }

    /** #1572 狀態列的「清潔 3/6」。 */
    static String cleanerText(AquariumState s) {
        return "清潔 " + s.cleanerCount() + "/" + s.cleanerCap;
    }

    static String releaseSpeciesLabel(String id) {
        for (String[] sp : RELEASE_SPECIES) {
            if (sp[0].equals(id)) {
                return sp[1];
            }
        }
        return id;
    }

    boolean releaseModeForTests() {
        return releaseMode;
    }

    String selectedReleaseForTests() {
        return selectedRelease;
    }

    List<CandyButton> releaseSpeciesButtonsForTests() {
        return releaseSpeciesButtons;
    }

    static double[] normFromWorldForTests(double x, double y, int w, int h) {
        return AquariumReleaseCoords.normFromWorld(x, y, w, h);
    }

    static double[] worldFromNormForTests(double nx, double ny, int w, int h, int floor, int surface, String species) {
        return AquariumReleaseCoords.worldFromNorm(nx, ny, w, h, floor, surface, species);
    }

    void toggleReleaseModeForTests() {
        toggleReleaseMode();
    }

    void exitReleaseModeForTests() {
        setReleaseMode(false);
    }

    private void toggleReleaseMode() {
        setReleaseMode(!releaseMode);
    }

    private void setReleaseMode(boolean on) {
        if (releaseMode == on) {
            return;
        }
        releaseMode = on;
        if (!on) {
            speciesCard.hideCard();
        }
        releaseGhostX = Double.NaN;
        releaseGhostY = Double.NaN;
        if (foodBar != null && releaseBar != null) {
            foodBar.setVisible(!on);
            releaseBar.setVisible(on);
            foodBar.getParent().revalidate();
        }
        styleReleaseButton();
        styleReleaseSpeciesButtons();
        view.setCursor(Cursor.getPredefinedCursor(on ? Cursor.CROSSHAIR_CURSOR : Cursor.HAND_CURSOR));
        view.repaint();
    }

    private void styleReleaseButton() {
        if (releaseButton == null) {
            return;
        }
        boolean wasStyling = stylingRelease;
        stylingRelease = true;
        try {
            boolean on = releaseMode;
            releaseButton.setSelected(on);
            releaseButton.getModel().setPressed(on);
            releaseButton.getModel().setArmed(on);
            releaseButton.setText(on ? "放魚中" : "放魚");
            releaseButton.getAccessibleContext().setAccessibleName(on ? "結束放魚模式" : "進入放魚模式");
        } finally {
            stylingRelease = wasStyling;
        }
    }

    private JPanel buildReleaseBar() {
        JPanel bar = new JPanel(new BorderLayout(6, 0)) {
            @Override
            public Color getBackground() {
                return BAR_BG;
            }

            @Override
            public boolean isOpaque() {
                return true;
            }
        };
        bar.setBorder(new EmptyBorder(2, 6, 2, 6));
        JLabel caption = fixedColorLabel(new Color(0x8FB3CC));
        caption.setFont(UiFonts.chinesePlain(11));
        caption.setText("放魚");
        // #1574 放不下時兩端出現左右箭頭，一次捲一格，不會露出半格
        AquariumReleaseStrip buttons = new AquariumReleaseStrip(caption);
        releaseStrip = buttons;
        buttons.addLayoutListener(speciesCard::stripLaidOut);
        int height = 0;
        releaseSpeciesButtons.clear();
        releaseSpeciesWraps.clear();
        for (String[] sp : RELEASE_SPECIES) {
            CandyButton b = new CandyButton("", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
            b.setFont(UiFonts.chinesePlain(12));
            b.setIcon(AquariumIcons.species(sp[0], SPECIES_ICON_SCALE));
            b.setFocusable(false);
            b.getAccessibleContext().setAccessibleName(sp[1]);
            b.putClientProperty("aqua.release", sp[0]);
            b.addActionListener(e -> {
                if (stylingRelease) {
                    return;
                }
                selectReleaseSpecies(sp[0]);
            });
            JPanel wrap = clearPanel(new java.awt.BorderLayout());
            wrap.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
            // #1605 停留顯示物種介紹小卡（取代純文字 tooltip）
            speciesCard.install(b, sp[0]);
            wrap.add(b);
            releaseSpeciesButtons.add(b);
            releaseSpeciesWraps.add(wrap);
            buttons.addCell(wrap);
            height = Math.max(height, b.getPreferredSize().height);
        }
        styleReleaseSpeciesButtons();
        int barH = Math.max(28, height + 6);
        bar.setPreferredSize(new Dimension(10, barH));
        bar.setMinimumSize(new Dimension(10, barH));
        bar.add(buttons, BorderLayout.CENTER);
        return bar;
    }

    private void selectReleaseSpecies(String id) {
        selectedRelease = id;
        styleReleaseSpeciesButtons();
        if (releaseStrip != null) {
            for (int i = 0; i < RELEASE_SPECIES.length; i++) {
                if (RELEASE_SPECIES[i][0].equals(id)) {
                    releaseStrip.reveal(i);
                }
            }
        }
    }

    private AquariumReleaseStrip releaseStrip;

    AquariumReleaseStrip releaseStripForTests() {
        return releaseStrip;
    }

    private void styleReleaseSpeciesButtons() {
        boolean wasStyling = stylingRelease;
        stylingRelease = true;
        try {
            styleReleaseSpeciesButtonsNow();
        } finally {
            stylingRelease = wasStyling;
        }
    }

    private void styleReleaseSpeciesButtonsNow() {
        for (int i = 0; i < releaseSpeciesButtons.size(); i++) {
            boolean on = RELEASE_SPECIES[i][0].equals(selectedRelease);
            CandyButton b = releaseSpeciesButtons.get(i);
            b.setSelected(on);
            b.getModel().setPressed(on);
            b.getModel().setArmed(on);
            JPanel wrap = releaseSpeciesWraps.get(i);
            if (on) {
                wrap.setOpaque(true);
                wrap.setBackground(FOOD_SELECT_BG);
                wrap.setBorder(BorderFactory.createLineBorder(FOOD_SELECT_BORDER, 1));
            } else {
                wrap.setOpaque(false);
                wrap.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
            }
        }
    }

    void placeReleaseAt(double x, double y) {
        if (!releaseMode) {
            return;
        }
        if (!live) {
            showQuiet("連上魚缸後就能放魚");
            return;
        }
        if (AquariumState.isCleaner(selectedRelease) && state.cleanersFull()) {
            showQuiet("清潔生物滿了（" + state.cleanerCount() + "/" + state.cleanerCap + " 隻），等有空位再放");
            return;
        }
        if (!AquariumState.isCleaner(selectedRelease) && tankFull()) {
            showQuiet("魚缸滿了（" + state.residentCount() + "/" + state.cap + " 隻），等有空位再放");
            return;
        }
        AquariumApi api = currentApi();
        if (api == null) {
            showQuiet("連上魚缸後就能放魚");
            return;
        }
        if (AquariumReleaseCoords.floorOnly(selectedRelease)) {
            // #1572 螺和米蝦只能放在缸底沙地
            y = sim.floor();
        }
        double[] norm = AquariumReleaseCoords.normFromWorld(x, y, sim.width(), sim.height());
        String species = selectedRelease;
        try {
            net.execute(() -> {
                AquariumApi.ReleaseResult r = api.release(species, norm[0], norm[1]);
                SwingUtilities.invokeLater(() -> handleReleaseResult(r));
            });
        } catch (RejectedExecutionException ignored) {
            // 送不出去就略過
        }
    }

    /** 放一隻幼魚（測試用，不帶座標）：連線時才送（背景執行緒），結果用一行安靜的小字顯示。 */
    void release(String species) {
        if (!live) {
            showQuiet("連上魚缸後就能放魚");
            return;
        }
        AquariumApi api = currentApi();
        if (api == null) {
            showQuiet("連上魚缸後就能放魚");
            return;
        }
        try {
            net.execute(() -> {
                AquariumApi.ReleaseResult r = api.release(species);
                SwingUtilities.invokeLater(() -> handleReleaseResult(r));
            });
        } catch (RejectedExecutionException ignored) {
            // 略過
        }
    }

    /** 放魚回應：成功就直接套用回傳的整缸狀態；失敗顯示伺服器說的原因（滿了、太快…）。 */
    void handleReleaseResult(AquariumApi.ReleaseResult r) {
        if (r == null) {
            showQuiet("目前連不上魚缸");
            return;
        }
        if (r.ok()) {
            if (r.state != null) {
                applyFetched(r.state);
            } else {
                nextPoll = 0;
            }
            if (!r.message.isEmpty()) {
                showQuiet(r.message);
            }
            return;
        }
        showQuiet(r.message.isEmpty() ? "放魚失敗，等等再試" : r.message);
        if (r.status == 409) {
            nextPoll = 0;
        }
    }

    /** 上排的一行小字提示（幾秒後恢復成水質提示）；不彈窗、不發聲。 */
    private void showQuiet(String text) {
        waterHint.setText(text);
        waterHint.setToolTipText(text);
        quietText = text;
        if (quietTimer != null) {
            quietTimer.stop();
        }
        quietTimer = new Timer((int) QUIET_MSG_MS, e -> {
            quietText = "";
            refreshStatus(lastFailed);
        });
        quietTimer.setRepeats(false);
        quietTimer.start();
    }

    CandyButton releaseButtonForTests() {
        return releaseButton;
    }

    String quietTextForTests() {
        return quietText;
    }

    private String quietText = "";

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

    // ---------------------------------------------------------------- 泡泡魚雷（#1468）

    private long lastTorpedoAt = Long.MIN_VALUE / 2;

    /**
     * 自己的潛水艇發射一顆泡泡魚雷（空白鍵或「魚雷」鈕）。沒在開時先開出自己的艇（滿了就安靜提示）。
     * 有本機冷卻；有連線時同步給同缸的人。回傳是否發射。
     */
    boolean fireTorpedo() {
        long now = clockMs.getAsLong();
        if (subSession && sim.sub().sunk) {
            // #1513 沉沒中不能發射，等重生
            return false;
        }
        if (now - lastTorpedoAt < AquariumTorpedo.COOLDOWN_MS) {
            return false;
        }
        if (!subSession && !beginSession(now)) {
            return false;
        }
        lastInputAt = now;
        AquariumTorpedo t = sim.fireFrom(sim.sub());
        if (t == null) {
            return false;
        }
        lastTorpedoAt = now;
        sound.playTorpedo();
        if (live && subSync.multi()) {
            double nx = t.x / Math.max(1, sim.width());
            double ny = t.y / Math.max(1, sim.height());
            int dir = t.dir;
            if (subSync.mine() != null) {
                sendTorpedo(nx, ny, dir);
            } else {
                // 剛開出艇、伺服器還沒確認：等一下再送，免得比 claim 先到被擋
                Timer later = new Timer(400, e -> sendTorpedo(nx, ny, dir));
                later.setRepeats(false);
                later.start();
            }
        }
        return true;
    }

    private void sendTorpedo(double nx, double ny, int dir) {
        AquariumApi api = currentApi();
        if (api == null || !live) {
            return;
        }
        try {
            net.execute(() -> api.torpedo(nx, ny, dir));
        } catch (RejectedExecutionException ignored) {
            // 送不出去就只在本機飛
        }
    }

    /** 開始本機駕駛（領取／開出自己的艇）；被擋下回 false。 */
    private boolean beginSession(long now) {
        if (!subSync.requestDrive(poseNorm())) {
            return false;
        }
        subSession = true;
        lastInputAt = now;
        timer.setDelay(DRIVE_FRAME_MS);
        sim.setSubMode(AquariumSubmarine.Mode.DRIVE, null);
        return true;
    }

    /** 短點水族箱（放開時）：水裡就灑飼料；放魚模式改在畫布層處理點擊。 */
    void tapAt(double x, double y) {
        if (releaseMode) {
            return;
        }
        // #1474 點到魚就逗牠（河豚鼓氣、海龜加速、其他魚轉身短衝），同步給同缸的人
        AquariumSim.Swimmer fish = sim.pokeTarget(x, y);
        if (fish != null) {
            sim.poke(fish, x);
            sound.playPoke();
            sendInteraction("poke", x, y);
            return;
        }
        if (y < sim.floor()) {
            dropFood(x, y);
        }
    }

    AquariumPointer pointerForTests() {
        return pointer;
    }

    /** 在小畫布座標灑飼料；有連線時同步送出（有節流，失敗安靜略過）。 */
    void dropFood(double x, double y) {
        sim.dropFood(x, y, selectedFood);
        sound.playFeed();
        if (!live) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastPost < POST_GAP_MS) {
            return;
        }
        lastPost = now;
        AquariumApi api = currentApi();
        if (api != null) {
            double nx = x / sim.width();
            double ny = y / sim.height();
            String type = selectedFood;
            net.execute(() -> api.feed(nx, ny, type));
        }
    }

    /** 本機吐泡（上排按鈕、右鍵）：畫面吐泡，有連線時同步給同缸的人（#1467）。 */
    private void addBubble(double x, double y) {
        sim.bubble(x, y);
        sound.playBubble();
        sendAction("bubble", x, y);
    }

    /** 長按／拖曳的連續吐泡：會把附近的魚引過來；同步送出（有節流）。 */
    void holdBubble(double x, double y) {
        sim.blowBubbles(x, y, 1 + rnd.nextInt(2));
        sound.playBubble();
        sendAction("bubble", x, y);
    }

    /** #1467 同網頁 SEND_MIN_GAP_MS：同一種互動最短間隔（毫秒），伺服器每 client 每秒上限 8 次。 */
    static final long BUBBLE_SEND_GAP_MS = 160L;
    static final long ACTION_SEND_GAP_MS = 120L;
    private final java.util.Map<String, Long> lastActionSent = new java.util.HashMap<>();

    /**
     * 把 bubble／poke／scrub 送到 {@code /api/aquarium/events}（座標換成 0..1）；
     * 離線、太頻繁都安靜略過。回傳是否有排入送出。
     */
    boolean sendAction(String type, double x, double y) {
        if (!live) {
            return false;
        }
        long now = clockMs.getAsLong();
        long gap = "bubble".equals(type) ? BUBBLE_SEND_GAP_MS : ACTION_SEND_GAP_MS;
        Long last = lastActionSent.get(type);
        if (last != null && now - last < gap) {
            return false;
        }
        AquariumApi api = currentApi();
        if (api == null) {
            return false;
        }
        lastActionSent.put(type, now);
        double nx = x / Math.max(1, sim.width());
        double ny = y / Math.max(1, sim.height());
        try {
            net.execute(() -> {
                if ("poke".equals(type)) {
                    api.poke(nx, ny);
                } else if ("scrub".equals(type)) {
                    api.scrub(nx, ny);
                } else {
                    api.bubble(nx, ny);
                }
            });
        } catch (RejectedExecutionException ignored) {
            return false;
        }
        return true;
    }

    /**
     * #1467 套用同缸別人的互動（SSE {@code action}）：座標 0..1 換成本機缸格。
     * 每台的魚與青苔位置不同，逗魚／刷苔找最近的目標，找不到就只播效果（對齊網頁 applyRemoteAction）。
     * 回傳實際套用的動作，不認得回 null。
     */
    String applyRemoteAction(JsonObject o) {
        if (o == null) {
            return null;
        }
        String type = jsonString(o, "type");
        String from = jsonString(o, "clientId");
        AquariumApi api = apiCached;
        if (from != null && api != null && from.equals(api.clientId())) {
            return null;
        }
        double nx = jsonNumber(o, "x");
        double ny = jsonNumber(o, "y");
        if (type == null || Double.isNaN(nx) || Double.isNaN(ny)) {
            return null;
        }
        double x = Math.max(0, Math.min(1, nx)) * sim.width();
        double y = Math.max(0, Math.min(1, ny)) * sim.height();
        switch (type) {
            case "feed": {
                String food = AquariumSim.normalizeFoodType(jsonString(o, "foodType"));
                int n = AquariumSim.ALGAE.equals(food) ? 2 : 3;
                for (int i = 0; i < n; i++) {
                    sim.dropFood(x + (rnd.nextDouble() - 0.5) * 10, Math.min(y, sim.floor() - 2) + rnd.nextDouble() * 3, food);
                }
                sound.playFeed();
                return "feed";
            }
            case "bubble":
                sim.blowBubbles(x, Math.min(y, sim.floor() - 2), 1);
                sound.playBubble();
                return "bubble";
            case "poke":
                sim.remotePoke(x, y);
                sound.playPoke();
                return "poke";
            case "scrub":
                sim.remoteScrub(x, y);
                sound.playScrub();
                return "scrub";
            case "torpedo": {
                double d = jsonNumber(o, "dir");
                AquariumTorpedo rt = sim.launchTorpedo(x, y, !Double.isNaN(d) && d < 0 ? -1 : 1, null);
                // #1516 新伺服器會附發射那台的深度；舊伺服器沒有就維持 NaN（不擋）
                double rz = jsonNumber(o, "z");
                if (rt != null && Double.isFinite(rz)) {
                    rt.z = Math.max(0, Math.min(1, rz));
                }
                sound.playTorpedo();
                return "torpedo";
            }
            default:
                return null;
        }
    }

    private static String jsonString(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static double jsonNumber(JsonObject o, String k) {
        JsonElement e = o.get(k);
        try {
            double v = e != null && e.isJsonPrimitive() ? e.getAsDouble() : Double.NaN;
            return Double.isInfinite(v) ? Double.NaN : v;
        } catch (RuntimeException ex) {
            return Double.NaN;
        }
    }

    // ---------------------------------------------------------------- #1473 寄居蟹、青苔

    /** 測試用：攔下要送出的互動（"type x y"，x、y 為 0~1）。 */
    private java.util.function.Consumer<String> interactionProbe;

    /**
     * 點到缸底住民或青苔就處理掉並回 true：點寄居蟹會嚇回罐子；點青苔會刷掉（冒泡、冒愛心、附近魚開心），
     * 有連線時送 scrub 給同缸的人（#1467 會在對方畫面套用）。
     */
    boolean tapCritter(double x, double y) {
        if (sim.critters().hitHermit(sim, x, y)) {
            sim.critters().scareHermit();
            return true;
        }
        AquariumSim.Algae patch = sim.algaeAt(x, y);
        if (patch != null) {
            sim.scrubAlgae(patch);
            sound.playScrub();
            sendInteraction("scrub", patch.x, patch.y);
            return true;
        }
        return false;
    }

    /** 滑到寄居蟹或青苔上的提示；都不是回 null。 */
    String critterTip(double x, double y) {
        if (sim.critters().hitHermit(sim, x, y)) {
            return "寄居蟹：點一下會縮回罐子；飼料落在罐子附近會出來夾";
        }
        if (sim.algaeAt(x, y) != null) {
            return "青苔：點一下刷掉";
        }
        return null;
    }

    /** 本機 poke／scrub：測試時交給探針，平常走 #1467 的 sendAction（離線、太頻繁都安靜略過）。 */
    boolean sendInteraction(String type, double x, double y) {
        if (interactionProbe != null) {
            double nx = Math.max(0, Math.min(1, x / Math.max(1, sim.width())));
            double ny = Math.max(0, Math.min(1, y / Math.max(1, sim.height())));
            interactionProbe.accept(String.format(java.util.Locale.ROOT, "%s %.3f %.3f", type, nx, ny));
            return true;
        }
        return sendAction(type, x, y);
    }

    void setInteractionProbeForTests(java.util.function.Consumer<String> probe) {
        interactionProbe = probe;
    }

    // ---------------------------------------------------------------- 下方餵食列（#1407）＋作者一行（#1445）

    private JPanel buildSouthBar() {
        JPanel south = new JPanel(new BorderLayout(0, 0)) {
            @Override
            public Color getBackground() {
                return BAR_BG;
            }

            @Override
            public boolean isOpaque() {
                return true;
            }
        };
        foodBar = buildFoodBar();
        releaseBar = buildReleaseBar();
        releaseBar.setVisible(false);
        JPanel southCenter = new JPanel(new java.awt.CardLayout()) {
            @Override
            public Color getBackground() {
                return BAR_BG;
            }

            @Override
            public boolean isOpaque() {
                return true;
            }
        };
        southCenter.add(foodBar, "food");
        southCenter.add(releaseBar, "release");
        south.add(southCenter, BorderLayout.CENTER);
        south.add(buildAuthorLine(), BorderLayout.SOUTH);
        return south;
    }

    private JPanel buildAuthorLine() {
        JPanel row = new JPanel(new BorderLayout(0, 0)) {
            @Override
            public Color getBackground() {
                return BAR_BG;
            }

            @Override
            public boolean isOpaque() {
                return true;
            }
        };
        row.setBorder(new EmptyBorder(0, 6, 2, 6));
        authorLine.setFont(UiFonts.chinesePlain(11));
        authorLine.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        authorLine.setFocusable(false);
        authorLine.setToolTipText("點一下複製信箱");
        authorLine.setText(authorLineText(false));
        authorLine.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                copyAuthorEmail();
            }
        });
        authorCopiedTimer.setRepeats(false);
        row.add(authorLine, BorderLayout.WEST);
        // #1515 省電從上排移到這裡：一行可點的小字，記在本機，不搶焦點
        lowPowerToggle.setFont(UiFonts.chinesePlain(11));
        lowPowerToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        lowPowerToggle.setFocusable(false);
        lowPowerToggle.setToolTipText("省電畫面：光影靜止、粒子減半、更新慢一點，筆電比較安靜（點一下切換）");
        lowPowerToggle.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                setLowPower(!lowPower);
            }
        });
        styleLowPowerButton();
        // #1513 和平模式：同一行、不搶焦點；伺服器不支援對戰時隱藏
        peaceToggle.setFont(UiFonts.chinesePlain(11));
        peaceToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        peaceToggle.setFocusable(false);
        peaceToggle.setToolTipText("和平模式：自己的潛水員打不到別人，也不會被打（點一下切換）");
        peaceToggle.setVisible(false);
        peaceToggle.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                setPeace(!peace);
            }
        });
        stylePeaceToggle();
        JPanel east = clearPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        east.add(peaceToggle);
        east.add(lowPowerToggle);
        row.add(east, BorderLayout.EAST);
        row.setPreferredSize(new Dimension(10, Math.max(16, authorLine.getPreferredSize().height + 2)));
        return row;
    }

    static String authorEmail() {
        return "p4774756" + '@' + "gmail.com";
    }

    static String authorLineText(boolean copied) {
        if (copied) {
            return AUTHOR_COPIED;
        }
        return "作者 " + AUTHOR_HANDLE + "  " + authorEmail();
    }

    static void copyEmailQuietly(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        } catch (IllegalStateException | HeadlessException | SecurityException ignored) {
            // 複製失敗只改提示，不彈窗、不發聲
        }
    }

    void copyAuthorEmail() {
        String mail = authorEmail();
        if (emailCopier != null) {
            emailCopier.accept(mail);
        }
        authorCopied = true;
        authorLine.setText(authorLineText(true));
        authorCopiedTimer.restart();
    }

    /** 複製提示時間到了，恢復成署名＋信箱。由 Timer 呼叫。 */
    private void refreshAuthorLine() {
        authorCopied = false;
        authorLine.setText(authorLineText(false));
    }

    String authorLineTextForTests() {
        return authorLine.getText();
    }

    boolean authorLineFocusableForTests() {
        return authorLine.isFocusable();
    }

    void setEmailCopierForTests(Consumer<String> copier) {
        this.emailCopier = copier;
    }

    private JPanel buildFoodBar() {
        JPanel bar = new JPanel(new BorderLayout(6, 0)) {
            @Override
            public Color getBackground() {
                return BAR_BG;
            }

            @Override
            public boolean isOpaque() {
                return true;
            }
        };
        bar.setBorder(new EmptyBorder(2, 6, 2, 6));
        JPanel buttons = clearPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JLabel caption = fixedColorLabel(new Color(0x8FB3CC));
        caption.setFont(UiFonts.chinesePlain(11));
        caption.setText("餵食");
        buttons.add(caption);
        int height = 0;
        for (String[] food : FOODS) {
            // #1459：圖示為主，名字放在 tooltip 與無障礙名稱
            CandyButton b = new CandyButton("", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
            b.setFont(UiFonts.chinesePlain(12));
            b.setIcon(AquariumIcons.food(food[0], FOOD_ICON_SCALE));
            b.setFocusable(false);
            b.setToolTipText(foodTip(food));
            b.getAccessibleContext().setAccessibleName(food[1]);
            b.putClientProperty("aqua.food", food[0]);
            b.addActionListener(e -> {
                if (stylingFood) {
                    return;
                }
                selectFood(food[0]);
                feed(food[0]);
                SwingUtilities.invokeLater(this::styleFoodButtons);
            });
            JPanel wrap = clearPanel(new java.awt.BorderLayout());
            wrap.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
            wrap.add(b);
            foodButtons.add(b);
            foodWraps.add(wrap);
            buttons.add(wrap);
            height = Math.max(height, b.getPreferredSize().height);
        }
        styleFoodButtons();
        note.setFont(UiFonts.chinesePlain(11));
        note.setHorizontalAlignment(JLabel.RIGHT);
        // #1514 寬度變了就重新挑完整／短版駕駛提示
        note.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                updateNote();
            }
        });
        note.setMinimumSize(new Dimension(0, 0));
        note.setToolTipText(NOTE_TIP);
        int barH = Math.max(28, height + 6);
        bar.setPreferredSize(new Dimension(10, barH));
        bar.setMinimumSize(new Dimension(10, barH));
        bar.add(buttons, BorderLayout.WEST);
        bar.add(note, BorderLayout.CENTER);
        return bar;
    }

    /** 按下餵食鈕：本機落下幾顆；有連線時同步一次餵食（與網頁同一個 API 與水質規則）。 */
    void feed(String type) {
        long now = clockMs.getAsLong();
        if (now - lastFeedAt < FEED_COOLDOWN_MS) {
            return;
        }
        lastFeedAt = now;
        int w = sim.width();
        double cx = 14 + rnd.nextDouble() * Math.max(1, w - 28);
        int n = AquariumSim.ALGAE.equals(type) ? 2 + rnd.nextInt(2) : 3 + rnd.nextInt(3);
        for (int i = 0; i < n; i++) {
            sim.dropFood(cx + (rnd.nextDouble() - 0.5) * 16, 8 + rnd.nextDouble() * 4, type);
        }
        if (!live) {
            return;
        }
        AquariumApi api = currentApi();
        if (api == null) {
            return;
        }
        double nx = cx / w;
        double ny = 10.0 / sim.height();
        boolean streaming = stream != null && stream.isConnected();
        net.execute(() -> {
            boolean ok = api.feed(nx, ny, type);
            if (ok && !streaming) {
                // 沒有 SSE 時，餵完過一下子主動重新取一次水質
                SwingUtilities.invokeLater(() -> nextPoll = Math.min(nextPoll, System.currentTimeMillis() + 2_600L));
            }
        });
    }

    static String foodTip(String[] food) {
        return food[1] + "：" + food[2];
    }

    /** #1470 點擺飾：寶箱、珊瑚只是本機畫面；貝殼燈切換夜燈並記住。 */
    String clickDecor(String id) {
        String effect = sim.clickDecor(id);
        if (("night".equals(effect) || "day".equals(effect)) && foodPrefs != null) {
            try {
                foodPrefs.putBoolean(PREF_NIGHT, "night".equals(effect));
            } catch (RuntimeException ignored) {
                // 存不了就只影響這次開啟
            }
        }
        return effect;
    }

    static String decorTip(String id) {
        if (AquariumSim.CHEST.equals(id)) {
            return "寶箱：點一下打開";
        }
        if (AquariumSim.CORAL.equals(id)) {
            return "珊瑚：點一下會發光";
        }
        if (AquariumSim.LAMP.equals(id)) {
            return "貝殼燈：點一下切換夜燈（只影響自己的畫面）";
        }
        return null;
    }

    private int idleFrameMs() {
        return lowPower ? LOW_POWER_FRAME_MS : FRAME_MS;
    }

    /** #1471 切換省電畫面並記住；按鈕顯示按下的樣子。 */
    // ---------------------------------------------------------------- #1475 音效

    void setSoundOn(boolean on) {
        sound.setEnabled(on);
        if (foodPrefs != null) {
            try {
                foodPrefs.putBoolean(PREF_SOUND, on);
            } catch (RuntimeException ignored) {
                // 存不了就只影響這次
            }
        }
        updateSoundShown();
        styleSoundButton();
    }

    boolean isSoundOn() {
        return sound.isEnabled();
    }

    private void styleSoundButton() {
        if (soundButton == null) {
            return;
        }
        boolean on = sound.isEnabled();
        soundButton.setSelected(on);
        soundButton.getModel().setArmed(on);
        soundButton.getModel().setPressed(on);
        soundButton.setText(on ? "音效開" : "音效");
        soundButton.getAccessibleContext().setAccessibleName(on ? "關閉音效" : "開啟音效");
    }

    /** 看得到（顯示中且視窗沒縮小）才可能出聲。 */
    private void updateSoundShown() {
        boolean visible = visibleNow();
        if (soundShown != visible) {
            soundShown = visible;
            sound.setShown(visible);
        }
    }

    private boolean soundShown;
    private int torpedoHitsHeard;

    /** 魚雷打到魚、潛水艇或缸壁爆泡時一聲輕響（沒打開音效就無聲）。 */
    private void torpedoHitSound() {
        int hits = sim.torpedoFishHits + sim.torpedoSubHits + sim.torpedoWallPops;
        if (hits > torpedoHitsHeard) {
            sound.playTorpedoHit();
        }
        torpedoHitsHeard = hits;
    }

    AquariumSound soundForTests() {
        return sound;
    }

    void setSoundForTests(AquariumSound s) {
        boolean on = sound.isEnabled();
        sound.close();
        sound = s;
        s.setEnabled(on);
        soundShown = false;
        updateSoundShown();
    }

    void setLowPower(boolean on) {
        lowPower = on;
        light.setLowPower(on);
        depth.setReduced(on);
        if (timer != null && !subSession) {
            timer.setDelay(idleFrameMs());
        }
        if (foodPrefs != null) {
            try {
                foodPrefs.putBoolean(PREF_LOW_POWER, on);
            } catch (RuntimeException ignored) {
                // 存不了就只影響這次開啟
            }
        }
        styleLowPowerButton();
    }

    /** #1517 送出用道具（press／release）；判定在伺服器。沒有道具、沉沒或沒同步時安靜略過。 */
    boolean sendItem(String phase) {
        if (!subSession || subSync == null || !subSync.battle()) {
            return false;
        }
        if ("press".equals(phase) && (sim.sub().item == null || sim.sub().sunk)) {
            return false;
        }
        lastInputAt = clockMs.getAsLong();
        JsonObject o = new JsonObject();
        o.addProperty("phase", phase);
        if (itemProbe != null) {
            itemProbe.accept(phase);
            return true;
        }
        sendSub("item", o);
        return true;
    }

    private Consumer<String> itemProbe;

    void setItemProbeForTests(Consumer<String> probe) {
        itemProbe = probe;
    }

    boolean itemButtonVisibleForTests() {
        return itemButton != null && itemButton.isVisible();
    }

    AquariumBattleView battleViewForTests() {
        return battleView;
    }

    /** 「道具」鈕：雷射自動蓄力 1 秒後放開，其他道具按一下就用。 */
    private void useItemByButton() {
        String item = sim.sub().item;
        if (!sendItem("press")) {
            return;
        }
        if ("laser".equals(item)) {
            Timer t = new Timer((int) (1_000L), e -> sendItem("release"));
            t.setRepeats(false);
            t.start();
        } else {
            sendItem("release");
        }
    }

    static String peaceText(boolean on) {
        return on ? "和平模式：開" : "和平模式：關";
    }

    /** #1513 切換和平模式並記住；有開艇時馬上同步給伺服器。 */
    void setPeace(boolean on) {
        peace = on;
        if (foodPrefs != null) {
            try {
                foodPrefs.putBoolean(PREF_PEACE, on);
            } catch (RuntimeException ignored) {
                // 存不了就只影響這次
            }
        }
        stylePeaceToggle();
        lastPeaceSentAt = Long.MIN_VALUE / 2;
        syncPeace(clockMs.getAsLong());
    }

    boolean isPeace() {
        return peace;
    }

    private void stylePeaceToggle() {
        peaceToggle.setText(peaceText(peace));
        peaceToggle.getAccessibleContext().setAccessibleName(peace ? "關閉和平模式" : "開啟和平模式");
    }

    /** 自己的艇在伺服器上的和平模式跟本機設定不同時送一次（有節流）。 */
    private void syncPeace(long now) {
        if (!subSession || subSync == null || !subSync.battle()) {
            return;
        }
        AquariumSubSync.Boat mine = subSync.mine();
        if (mine == null || mine.peace == peace || now - lastPeaceSentAt < PEACE_SEND_GAP_MS) {
            return;
        }
        lastPeaceSentAt = now;
        JsonObject o = new JsonObject();
        o.addProperty("on", peace);
        if (peaceProbe != null) {
            peaceProbe.accept(o);
            return;
        }
        sendSub("peace", o);
    }

    private Consumer<JsonObject> peaceProbe;

    void setPeaceProbeForTests(Consumer<JsonObject> probe) {
        peaceProbe = probe;
    }

    String peaceTextForTests() {
        return peaceToggle.getText();
    }

    boolean peaceToggleVisibleForTests() {
        return peaceToggle.isVisible();
    }

    List<AquariumBattleView.Row> scoreboardForTests() {
        return AquariumBattleView.scoreboard(subSync, subSession && subSync.multi());
    }

    static String lowPowerText(boolean on) {
        return on ? "省電畫面：開" : "省電畫面：關";
    }

    private void styleLowPowerButton() {
        lowPowerToggle.setText(lowPowerText(lowPower));
        lowPowerToggle.getAccessibleContext().setAccessibleName(lowPower ? "關閉省電畫面" : "開啟省電畫面");
    }

    String lowPowerTextForTests() {
        return lowPowerToggle.getText();
    }

    /** 測試用：等同點一下下方「省電畫面」小字。 */
    void clickLowPowerForTests() {
        setLowPower(!lowPower);
    }

    boolean torpedoButtonVisibleForTests() {
        return torpedoButton != null && torpedoButton.isVisible();
    }

    boolean isLowPower() {
        return lowPower;
    }

    AquariumDepth depthForTests() {
        return depth;
    }

    /** 指標在水族箱上的位置換成 -1..1（視差用）；離開畫面傳 null。 */
    void pointerAt(Double nx, Double ny) {
        depth.setPointer(nx, ny);
    }

    AquariumLight lightForTests() {
        return light;
    }

    void setHourForTests(double hour) {
        this.hourOfDay = () -> hour;
        light.setDaylight(AquariumLight.daylightAt(hour));
        sim.setClockNight(light.isNightPhase());
    }

    int frameDelayForTests() {
        return timer.getDelay();
    }

    static boolean loadBoolean(Preferences prefs, String key) {
        if (prefs == null) {
            return false;
        }
        try {
            return prefs.getBoolean(key, false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    static boolean loadNightLight(Preferences prefs) {
        if (prefs == null) {
            return false;
        }
        try {
            return prefs.getBoolean(PREF_NIGHT, false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    static String loadFoodPreference(Preferences prefs) {
        if (prefs == null) {
            return AquariumSim.FLAKE;
        }
        try {
            return AquariumSim.normalizeFoodType(prefs.get(PREF_FOOD, AquariumSim.FLAKE));
        } catch (RuntimeException e) {
            return AquariumSim.FLAKE;
        }
    }

    void selectFood(String type) {
        selectedFood = AquariumSim.normalizeFoodType(type);
        if (foodPrefs != null) {
            try {
                foodPrefs.put(PREF_FOOD, selectedFood);
            } catch (RuntimeException ignored) {
                // 存不了就只留這次開啟的選擇
            }
        }
        styleFoodButtons();
    }

    /** 選中的鈕畫成按下去的樣子，外加一圈低調金邊。 */
    void styleFoodButtons() {
        stylingFood = true;
        try {
            for (int i = 0; i < foodButtons.size(); i++) {
                boolean on = FOODS[i][0].equals(selectedFood);
                CandyButton b = foodButtons.get(i);
                b.setSelected(on);
                b.getModel().setPressed(on);
                b.getModel().setArmed(on);
                JPanel wrap = foodWraps.get(i);
                if (on) {
                    wrap.setOpaque(true);
                    wrap.setBackground(FOOD_SELECT_BG);
                    wrap.setBorder(BorderFactory.createLineBorder(FOOD_SELECT_BORDER, 1));
                } else {
                    wrap.setOpaque(false);
                    wrap.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
                }
            }
        } finally {
            stylingFood = false;
        }
    }

    // ---------------------------------------------------------------- 潛水艇駕駛（#1405）

    /** 同一個網址共用同一個 AquariumApi，clientId 才會穩定（SSE 與駕駛動作要用同一個）。 */
    private AquariumApi currentApi() {
        String u = serverUrl.get();
        if (u == null || u.isBlank()) {
            apiUrl = null;
            apiCached = null;
            return null;
        }
        if (!u.equals(apiUrl)) {
            apiUrl = u;
            apiCached = AquariumApi.forUrl(u);
        }
        return apiCached;
    }

    private void ensureStream(AquariumApi api) {
        if (stream != null && stream.api() == api) {
            return;
        }
        stopStream();
        subSync.reset();
        StreamListener l = new StreamListener();
        AquariumSubStream s = new AquariumSubStream(api, l);
        l.owner = s;
        stream = s;
        s.start();
    }

    private void stopStream() {
        AquariumSubStream s = stream;
        stream = null;
        if (s != null) {
            s.stop();
            subSync.reset();
        }
    }

    /** SSE 回呼（背景執行緒）轉回事件緒；已被換掉的舊串流事件直接忽略。 */
    private final class StreamListener implements AquariumSubStream.Listener {
        AquariumSubStream owner;

        @Override
        public void onEvent(String event, String data) {
            SwingUtilities.invokeLater(() -> {
                if (owner == stream) {
                    handleStreamEvent(event, data);
                }
            });
        }

        @Override
        public void onConnection(boolean connected) {
            SwingUtilities.invokeLater(() -> {
                if (owner == stream && !connected) {
                    subSync.reset();
                    updateNote();
                }
            });
        }
    }

    void handleStreamEvent(String event, String data) {
        JsonElement json;
        try {
            json = JsonParser.parseString(data);
        } catch (RuntimeException e) {
            return;
        }
        switch (event) {
            case "sub":
                subSync.applySnapshot(json);
                battleView.syncObjects(sim, subSync);
                break;
            case "viewers":
                if (json.isJsonObject() && json.getAsJsonObject().has("count")) {
                    try {
                        subSync.setViewers(json.getAsJsonObject().get("count").getAsInt());
                    } catch (RuntimeException ignored) {
                        // 人數壞掉就維持原值
                    }
                }
                break;
            case "tank":
                try {
                    applyFetched(AquariumState.parse(data));
                } catch (RuntimeException ignored) {
                    // 格式不對就等下一次輪詢
                }
                break;
            case "action":
                if (json.isJsonObject()) {
                    applyRemoteAction(json.getAsJsonObject());
                }
                break;
            case "battle":
                if (json.isJsonObject()) {
                    String kind = battleView.applyItemEvent(sim, subSync, json.getAsJsonObject(),
                            subSession && subSync.multi());
                    if ("hit".equals(kind)) {
                        sound.playTorpedoHit();
                    }
                }
                break;
            case "notice":
                if (json.isJsonObject()) {
                    String text = jsonString(json.getAsJsonObject(), "text");
                    if (text != null && !text.isBlank()) {
                        // 一行安靜提示，不彈窗、不搶焦點、不發聲
                        showQuiet(text.length() > 60 ? text.substring(0, 60) + "…" : text);
                    }
                }
                break;
            default:
                break;
        }
        updateNote();
    }

    private void sendSub(String action, JsonObject payload) {
        AquariumApi api = currentApi();
        if (api == null) {
            return;
        }
        boolean pose = "pose".equals(action);
        if (pose && subPending.get() > 0) {
            return;
        }
        subPending.incrementAndGet();
        try {
            subNet.execute(() -> {
                AquariumApi.SubResult res = null;
                try {
                    res = api.subAction(action, payload);
                } finally {
                    subPending.decrementAndGet();
                }
                AquariumApi.SubResult r = res;
                if (r != null) {
                    SwingUtilities.invokeLater(() -> {
                        if (stream != null && stream.api() == api) {
                            subSync.handleResponse(r.status, r.body);
                            battleView.syncObjects(sim, subSync);
                            updateNote();
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            subPending.decrementAndGet();
        }
    }

    private AquariumSubSync.Norm poseNorm() {
        AquariumSubmarine s = sim.sub();
        return AquariumSubSync.toNorm(s.x, s.y, s.vx, s.vy, s.dir, s.z, sim.width(), AquariumBackdrop.SURFACE, sim.floor());
    }

    /** 每個畫面更新前呼叫：決定潛水艇現在是自己游、本機駕駛，還是跟著別人的位置。 */
    private void updateSub() {
        long now = clockMs.getAsLong();
        AquariumSubmarine.Input input = sim.subInput();
        boolean keys = input.active();
        String role = subSync.status();
        if (keys && !subSession) {
            beginSession(now);
        } else if (subSession) {
            if (keys) {
                lastInputAt = now;
            }
            boolean multiNow = subSync.multi();
            if (AquariumSubSync.OTHER.equals(role) && !multiNow) {
                endSession(false);
            } else if ((AquariumSubSync.FREE.equals(role) || AquariumSubSync.OTHER.equals(role))
                    && subSync.hasSnapshot()) {
                // #1466 一人一台時 other 只代表「自己的艇不在伺服器上」：重新開出，滿了就讓位
                // 同步剛連上（或伺服器先交還了）而我還在開：重新領取，被別人搶走就讓位
                if (!subSync.requestDrive(poseNorm())) {
                    endSession(false);
                }
            } else if (now - lastInputAt >= DRIVE_IDLE_MS) {
                endSession(true);
            }
        }
        boolean multi = subSync.multi();
        if (subSession) {
            AquariumSubmarine s = sim.sub();
            subSync.frame(now, poseNorm(), s.speed() > 0.8 || Math.abs(s.vz) > 0.02, keys);
            sim.setSubMode(AquariumSubmarine.Mode.DRIVE, null);
        } else if (AquariumSubSync.OTHER.equals(subSync.status()) && !multi) {
            sim.setSubMode(AquariumSubmarine.Mode.FOLLOW, subSync.sampleOther());
        } else {
            sim.setSubMode(AquariumSubmarine.Mode.CRUISE, null);
        }
        // #1466 一人一台：自己開的那台用伺服器給的色號；別人的每一台跟著同步位置
        AquariumSubSync.Boat mine = subSession && multi ? subSync.mine() : null;
        List<AquariumSubSync.Remote> others = multi ? subSync.others() : java.util.Collections.emptyList();
        sim.sub().slot = mine != null ? mine.slot : (!subSession && !others.isEmpty() ? AquariumSubTint.PARKED : -1);
        sim.sub().label = mine == null ? null : mine.label;
        sim.syncRemoteSubs(others);
        // #1513 對戰狀態（血量、和平、沉沒）以伺服器快照為準
        AquariumBattleView.apply(sim, subSync, subSession && multi);
        if (subSession && sim.sub().sunk) {
            // 沉沒等重生時不算閒置，不會被交還
            lastInputAt = now;
        }
        syncPeace(now);
        if (subSync.fullNotices() != shownFullNotices) {
            shownFullNotices = subSync.fullNotices();
            showQuiet(NOTE_FULL);
        }
        updateNote();
    }

    /** 結束本機駕駛：交還潛水艇，回到自己游（會先平順開回原本的軌跡）。 */
    private void endSession(boolean release) {
        if (!subSession) {
            return;
        }
        subSession = false;
        timer.setDelay(idleFrameMs());
        if (release) {
            subSync.release();
        }
        sim.setSubMode(AquariumSubmarine.Mode.CRUISE, null);
    }

    void pollNowForTests() {
        nextPoll = 0;
        pollIfDue();
    }

    boolean isDrivingForTests() {
        return subSession;
    }

    AquariumSubSync subSyncForTests() {
        return subSync;
    }

    void setClockForTests(LongSupplier clock) {
        this.clockMs = clock;
    }

    void handleKeyForTests(int keyCode, boolean down) {
        view.applyKey(keyCode, down, 0);
    }

    void focusLostForTests() {
        view.onFocusLost();
    }

    String noteTextForTests() {
        return note.getText();
    }

    private void updateNote() {
        String role = subSync == null ? AquariumSubSync.LOCAL : subSync.status();
        String text;
        boolean multi = subSync != null && subSync.multi();
        if (AquariumSubSync.OTHER.equals(role) && !multi) {
            text = NOTE_OTHER;
        } else if (subSession && sim.sub().sunk) {
            text = NOTE_SUNK;
        } else if (subSession || view.isFocusOwner()) {
            AquariumSubSync.Boat mine = subSession && multi ? subSync.mine() : null;
            String boat = mine == null ? "" : "（" + AquariumSubTint.name(mine.slot) + "色 " + mine.label + "）";
            text = driveNote(boat, subSession && sim.sub().item != null, note.getWidth(),
                    note.getFontMetrics(note.getFont()));
        } else if (live && !lastFailed) {
            text = NOTE_SYNCED;
        } else if (live) {
            text = NOTE_FAILED;
        } else {
            text = NOTE_OFFLINE;
        }
        if (!text.equals(note.getText())) {
            note.setText(text);
        }
        boolean battleOn = subSync != null && subSync.battle();
        if (peaceToggle.isVisible() != battleOn) {
            peaceToggle.setVisible(battleOn);
            peaceToggle.getParent().revalidate();
        }
        boolean showItem = subSession && sim.sub().item != null && !sim.sub().sunk;
        if (itemButton != null && itemButton.isVisible() != showItem) {
            itemButton.setVisible(showItem);
            itemButton.getParent().revalidate();
        }
        // #1515 「魚雷」鈕只在駕駛自己的潛水艇時出現
        if (torpedoButton != null && torpedoButton.isVisible() != subSession) {
            torpedoButton.setVisible(subSession);
            torpedoButton.getParent().revalidate();
        }
    }

    /**
     * #1514 駕駛提示：放得下就用完整版「方向鍵／WASD 駕駛 · 空白鍵 發射（黃色 1 號艇）」，
     * 放不下改短版；還沒排版（寬度 0）時用完整版。
     */
    static String driveNote(String boat, int width, java.awt.FontMetrics fm) {
        return driveNote(boat, false, width, fm);
    }

    /** #1517 手上有道具時多一段「F 使用道具」（窄的時候「F 道具」）。 */
    static String driveNote(String boat, boolean item, int width, java.awt.FontMetrics fm) {
        String full = NOTE_DRIVE + (item ? NOTE_ITEM : "") + boat;
        if (width <= 0 || fm == null || fm.stringWidth(full) <= width) {
            return full;
        }
        return NOTE_DRIVE_SHORT + (item ? NOTE_ITEM_SHORT : "") + boat;
    }

    AquariumSim simForTests() {
        return sim;
    }

    String selectedFoodForTests() {
        return selectedFood;
    }

    List<CandyButton> foodButtonsForTests() {
        return foodButtons;
    }

    /** 上排與餵食列看得到的按鈕文字（圖示鈕取無障礙名稱）；#1515 起隱藏的（如沒在駕駛時的「魚雷」）不算。 */
    List<String> buttonTextsForTests() {
        List<String> out = new ArrayList<>();
        collectButtonTexts(this, out);
        return out;
    }

    private static void collectButtonTexts(java.awt.Container c, List<String> out) {
        for (java.awt.Component k : c.getComponents()) {
            if (!k.isVisible()) {
                continue;
            }
            if (k instanceof AbstractButton) {
                String t = ((AbstractButton) k).getText();
                if (t == null || t.isBlank()) {
                    // #1459 圖示鈕沒有文字，改看無障礙名稱
                    t = k.getAccessibleContext().getAccessibleName();
                }
                if (t != null && !t.isBlank()) {
                    out.add(t);
                }
            } else if (k instanceof java.awt.Container) {
                collectButtonTexts((java.awt.Container) k, out);
            }
        }
    }

    JComponent viewForTests() {
        return view;
    }

    void applyStateForTests(AquariumState s) {
        applyFetched(s);
    }

    /** #1605 某個放魚物種的介紹小卡內容。 */
    AquariumSpeciesGuide.Card speciesCardForTests(String species) {
        return AquariumSpeciesGuide.card(species, state, live);
    }

    AquariumSpeciesCard speciesCardViewForTests() {
        return speciesCard;
    }

    /** 放魚預覽位置（畫布格座標，測試截圖用）。 */
    void setReleaseGhostForTests(double x, double y, String species) {
        selectReleaseSpecies(species);
        releaseGhostX = x;
        releaseGhostY = y;
    }

    /** #1574 目前魚缸在畫面上的位置與倍率。 */
    private AquariumFit fit = AquariumFit.of(AquariumSim.W * 2, AquariumSim.H * 2);

    AquariumFit fitForTests() {
        fitCanvas();
        return fit;
    }

    /**
     * #1574 依可用區域完整縮放：整數倍像素格優先，長寬比有上下限，整個魚缸（含沙地）一定完整顯示，
     * 多出來的地方補深藍底色。格數對齊網頁 {@code pixelScaleFor}：最小邊約每 150 邏輯像素 2 格起跳。
     */
    void fitCanvas() {
        int vw = Math.max(1, view.getWidth());
        int vh = Math.max(1, view.getHeight());
        if (vw <= 1 || vh <= 1) {
            return;
        }
        fit = AquariumFit.of(vw, vh);
        int pw = fit.gridW;
        int ph = fit.gridH;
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
            // #1405：只有使用者點了水族箱才收方向鍵。平常不可聚焦，免得分頁一出現焦點就被搬過來；
            // 點擊時才暫時開放聚焦，失去焦點後又關掉。輸入法關掉，注音輸入法開著也收得到實體按鍵。
            setFocusable(false);
            enableInputMethods(false);
            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ESCAPE && releaseMode) {
                        setReleaseMode(false);
                        e.consume();
                        return;
                    }
                    if (applyKey(e.getKeyCode(), true, e.getModifiersEx())) {
                        e.consume();
                    }
                }

                @Override
                public void keyReleased(KeyEvent e) {
                    if (applyKey(e.getKeyCode(), false, 0)) {
                        e.consume();
                    }
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    updateNote();
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    onFocusLost();
                }
            });
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    setFocusable(true);
                    requestFocusInWindow();
                    double[] p = toWorld(e.getX(), e.getY());
                    if (p == null) {
                        return;
                    }
                    if (releaseMode) {
                        if (SwingUtilities.isRightMouseButton(e)) {
                            setReleaseMode(false);
                        } else if (SwingUtilities.isLeftMouseButton(e)) {
                            releaseGhostX = p[0];
                            releaseGhostY = p[1];
                        }
                        return;
                    }
                    String decor = SwingUtilities.isRightMouseButton(e) ? null : sim.decorAt(p[0], p[1]);
                    if (SwingUtilities.isRightMouseButton(e)) {
                        addBubble(p[0], p[1]);
                    } else if (tapCritter(p[0], p[1])) {
                        // 點寄居蟹／青苔只觸發牠們，放開時不灑飼料
                        pointer.cancel();
                    } else if (decor != null) {
                        // 點擺飾只觸發擺飾效果，放開時不灑飼料
                        pointer.cancel();
                        clickDecor(decor);
                    } else if (sim.sub().hit(p[0], p[1], 3)) {
                        // 點潛水艇只取得焦點（準備駕駛），不在它身上灑飼料、也不吐泡
                        pointer.cancel();
                    } else if (SwingUtilities.isLeftMouseButton(e)) {
                        // #1467 短點在放開時才算（灑飼料）；按住或拖曳改成連續吐泡
                        pointer.begin(p[0], p[1], e.getX(), e.getY(), clockMs.getAsLong());
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (pointer.mode() == AquariumPointer.Mode.IDLE) {
                        return;
                    }
                    double[] p = toWorldClamped(e.getX(), e.getY());
                    pointer.move(p[0], p[1], e.getX(), e.getY(), clockMs.getAsLong());
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) {
                        return;
                    }
                    if (releaseMode) {
                        double[] p = toWorld(e.getX(), e.getY());
                        if (p != null) {
                            placeReleaseAt(p[0], p[1]);
                        }
                        return;
                    }
                    AquariumPointer.End end = pointer.end(clockMs.getAsLong());
                    if (end == AquariumPointer.End.TAP) {
                        tapAt(pointer.x(), pointer.y());
                    }
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    pointerAt(null, null);
                    if (releaseMode) {
                        releaseGhostX = Double.NaN;
                        releaseGhostY = Double.NaN;
                        repaint();
                    }
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    int vw = Math.max(1, getWidth());
                    int vh = Math.max(1, getHeight());
                    pointerAt(e.getX() / (double) vw * 2 - 1, e.getY() / (double) vh * 2 - 1);
                    double[] p = toWorld(e.getX(), e.getY());
                    if (releaseMode && p != null) {
                        releaseGhostX = p[0];
                        releaseGhostY = p[1];
                        repaint();
                    }
                    AquariumSim.Swimmer s = p == null ? null : sim.swimmerAt(p[0], p[1], 12);
                    String tip = s == null ? null : s.creature.label(state.serverNowMs());
                    AquariumSubmarine hov = s == null && p != null ? sim.subAt(p[0], p[1], 4) : null;
                    if (hov != null && hov.remoteId != null) {
                        tip = AquariumSubTint.name(hov.slot) + "色潛水員（" + hov.label + "）：同缸的人正在操控";
                    } else if (hov != null) {
                        tip = "潛水員：點一下水族箱後，用方向鍵或 WASD 操控，空白鍵發射泡泡槍";
                    }
                    if (s == null && tip == null && p != null) {
                        tip = critterTip(p[0], p[1]);
                    }
                    if (s == null && tip == null && p != null) {
                        tip = decorTip(sim.decorAt(p[0], p[1]));
                    }
                    if (tip == null ? getToolTipText() != null : !tip.equals(getToolTipText())) {
                        setToolTipText(tip);
                    }
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        /** 方向鍵／WASD → 潛水艇輸入；回傳是否為駕駛鍵（要攔下，不讓外層捲動或切換）。 */
        boolean applyKey(int keyCode, boolean down, int modifiers) {
            if (down && (modifiers & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK
                    | InputEvent.ALT_DOWN_MASK)) != 0) {
                return false;
            }
            AquariumSubmarine.Input in = sim.subInput();
            switch (keyCode) {
                case KeyEvent.VK_UP:
                case KeyEvent.VK_W:
                    in.up = down;
                    return true;
                case KeyEvent.VK_DOWN:
                case KeyEvent.VK_S:
                    in.down = down;
                    return true;
                case KeyEvent.VK_LEFT:
                case KeyEvent.VK_A:
                    in.left = down;
                    return true;
                case KeyEvent.VK_RIGHT:
                case KeyEvent.VK_D:
                    in.right = down;
                    return true;
                case KeyEvent.VK_E:
                    // #1516 E 往深處潛、Q 往前浮
                    in.deeper = down;
                    return true;
                case KeyEvent.VK_Q:
                    in.shallower = down;
                    return true;
                case KeyEvent.VK_F:
                    // #1517 駕駛時 F 使用道具（雷射：按住蓄力、放開發射）；沒在開就不攔
                    if (!subSession) {
                        return false;
                    }
                    if (down && !itemKeyDown) {
                        itemKeyDown = true;
                        sendItem("press");
                    } else if (!down && itemKeyDown) {
                        itemKeyDown = false;
                        sendItem("release");
                    }
                    return true;
                case KeyEvent.VK_SPACE:
                    // #1468 駕駛時空白鍵發射泡泡魚雷；沒在開就不攔（不影響其他用途）
                    if (!subSession) {
                        return false;
                    }
                    if (down) {
                        fireTorpedo();
                    }
                    return true;
                default:
                    return false;
            }
        }

        /** 焦點離開水族箱：放掉所有按鍵、交還潛水艇，按鍵不會影響其他欄位。 */
        void onFocusLost() {
            setFocusable(false);
            itemKeyDown = false;
            pointer.cancel();
            sim.subInput().clear();
            endSession(true);
            updateNote();
            repaint();
        }

        /** #1513 缸角小計分板：今天每台的擊沉數（清晰小字，畫在放大後的畫面上）。 */
        private void paintScoreboard(Graphics2D g) {
            List<AquariumBattleView.Row> rows = AquariumBattleView.scoreboard(subSync, subSession && subSync.multi());
            if (rows.isEmpty()) {
                return;
            }
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            java.awt.Font f = UiFonts.chinesePlain(11);
            g.setFont(f);
            java.awt.FontMetrics fm = g.getFontMetrics();
            String title = "今日擊沉";
            int w = fm.stringWidth(title);
            for (AquariumBattleView.Row r : rows) {
                w = Math.max(w, fm.stringWidth(r.text()) + 12);
            }
            int lh = fm.getHeight();
            int pad = 5;
            int bw = w + pad * 2;
            int bh = lh * (rows.size() + 1) + pad * 2 - 2;
            int x0 = fit.x + 6;
            int y0 = fit.y + 6;
            g.setColor(new Color(10, 40, 70, 170));
            g.fillRoundRect(x0, y0, bw, bh, 8, 8);
            g.setColor(new Color(0x8FB3CC));
            int y = y0 + pad + fm.getAscent();
            g.drawString(title, x0 + pad, y);
            for (AquariumBattleView.Row r : rows) {
                y += lh;
                g.setColor(AquariumSubTint.color(r.slot));
                g.fillRect(x0 + pad, y - fm.getAscent() / 2 - 3, 7, 7);
                g.setColor(r.mine ? new Color(0xFFE08A) : STATUS_FG);
                g.drawString(r.text(), x0 + pad + 12, y);
            }
        }

        /** 拖出邊界時夾在缸內（連續吐泡用）。 */
        private double[] toWorldClamped(int mx, int my) {
            fitCanvas();
            double[] g = fit.toGridClamped(mx, my);
            if (!camera.idle()) {
                return camera.toWorld(g[0], g[1], canvas.getWidth(), canvas.getHeight());
            }
            return g;
        }

        private double[] toWorld(int mx, int my) {
            fitCanvas();
            // #1574 魚缸置中、外圍補底色：點在魚缸外面不算
            double[] g = fit.toGrid(mx, my);
            if (g == null) {
                return null;
            }
            double x = g[0];
            double y = g[1];
            if (!camera.idle()) {
                // #1534 鏡頭縮放中：畫面座標反轉回世界座標
                return camera.toWorld(x, y, canvas.getWidth(), canvas.getHeight());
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
                // #1574 魚缸完整顯示，外圍補深藍底色
                g.setColor(LETTERBOX_BG);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.drawImage(canvas, fit.x, fit.y, fit.w, fit.h, null);
                paintScoreboard(g);
                if (isFocusOwner()) {
                    // 取得焦點的低調提示：缸邊一圈淡淡的亮線
                    g.setColor(FOCUS_RING);
                    g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
                }
                paintReleaseGhost(g);
            } finally {
                g.dispose();
            }
        }

        private void paintReleaseGhost(Graphics2D g) {
            if (!releaseMode || !Double.isFinite(releaseGhostX) || !Double.isFinite(releaseGhostY)) {
                return;
            }
            int gx = fit.screenX(releaseGhostX);
            double ghostY = AquariumReleaseCoords.floorOnly(selectedRelease) ? sim.floor() - 2 : releaseGhostY;
            int gy = fit.screenY(ghostY);
            AquariumArt.paintPlacementGhost(g, selectedRelease, gx, gy, time, fit.scale);
        }
    }
}
