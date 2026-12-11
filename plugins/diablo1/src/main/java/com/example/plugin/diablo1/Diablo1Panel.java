package com.example.plugin.diablo1;

import com.example.plugin.PluginSettings;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 「暗黑破壞神 1」分頁（#1736，從 #1701「經典遊戲」抽離）：依序是引擎、遊戲資料、啟動、雲端存檔四區，
 * 最下面一行狀態列；下載引擎或免費試玩版資料時，狀態列右邊出現「取消下載」。
 *
 * <p>辦公室低調：所有結果只寫在狀態列，不跳窗、不搶焦點、不發音效；只有使用者自己按「選擇…」才會開檔案選擇視窗。
 * 遊戲開在獨立原生視窗，外掛停止時不強制關閉遊戲（避免沒存到的進度不見）。
 */
final class Diablo1Panel extends JPanel {

    /** 背景工作（外掛裡用核心的 runInBackground，測試換成同步執行）。 */
    interface Background {
        <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError);
    }

    static final String KEY_SELECTED = "selected";
    static final String KEY_PROFILE = "cloud.profile";
    static final String KEY_CLOUD_LOCAL = "cloud.local.";
    static final String KEY_CLOUD_REMOTE = "cloud.remote.";
    /** 各存檔槽目前雲端存檔的檔名快取（#1709）：值為 {@code sha256\t檔名\t檔名…}，雲端內容換了（sha 不同）就作廢。 */
    static final String KEY_CLOUD_NAMES = "cloud.names.";
    static final String[] SLOT_LABELS = {"存檔一", "存檔二", "存檔三", "存檔四"};
    /** 「存檔一」用預設槽，其他用 slot-2～slot-4（與 DOS 模擬器相同的對應）。 */
    static final String[] SLOT_KEYS = {SaveRemote.DEFAULT_PROFILE, "slot-2", "slot-3", "slot-4"};
    static final String PROFILE_TIP = "選一個存檔槽：同事各選不同的槽就不會互相覆蓋；在另一台電腦選同一個槽就能接著玩";
    static final String SLOT_LOADING_TEXT = "正在讀取雲端存檔資訊…";
    static final String SLOT_FAILED_TEXT = "暫時讀不到雲端存檔資訊";
    static final String TIP_CLOUD_OFF = "開啟「設定 → 連線」的雲端連線後，就能把存檔同步到其他電腦";
    static final String NEED_VARIANT_TEXT = "請先選好遊戲資料（或在「版本」指定要玩哪一代），才知道要同步哪一代的存檔";
    static final String IDLE_TEXT = "選好遊戲資料後按「啟動」，遊戲會開在獨立視窗";
    static final String CANCEL_TEXT = "取消下載";
    static final String CANCELLING_TEXT = "取消中…";
    static final String CANCELLED_TEXT = "已取消下載";
    /** 日誌前綴。 */
    static final String LOG = "暗黑破壞神 1：";

    private final Path dataDir;
    private final PluginSettings settings;
    private final Consumer<String> log;
    private final Background background;
    private final SaveRemote remote;
    private final EngineInstaller installer;
    private final Net net;
    private final CommandRunner runner;
    private final GameProcess.Launcher launcher;
    private final List<NativeGameDescriptor> games;

    final JList<NativeGameDescriptor> gameList;
    final JLabel titleLabel = new JLabel(" ");
    final JLabel summaryLabel = new JLabel(" ");
    final JLabel headerState = new JLabel(" ");
    final JLabel engineLabel = new JLabel(" ");
    final CandyButton engineButton = new CandyButton("下載引擎", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton importButton = new CandyButton("匯入引擎檔…", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel dataLabel = new JLabel(" ");
    final CandyButton dataButton = new CandyButton("選擇資料…", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel variantLabel = new JLabel("版本");
    final JComboBox<String> variantBox = new JComboBox<>();
    /** 版本選單正在依遊戲重填，不要當成使用者改選。 */
    private boolean fillingVariants;
    final CandyButton freeButton = new CandyButton("下載免費試玩版資料", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JCheckBox windowedBox = new JCheckBox("視窗化");
    final JCheckBox muteBox = new JCheckBox("靜音");
    final JLabel runLabel = new JLabel(" ");
    final CandyButton startButton = new CandyButton("啟動", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
    final CandyButton stopButton = new CandyButton("停止", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel profileLabel = new JLabel("存檔槽");
    final JComboBox<String> profileBox = new JComboBox<>(SLOT_LABELS);
    final CandyButton uploadButton = new CandyButton("上傳存檔", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton pullButton = new CandyButton("下載存檔", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel cloudHint = new JLabel(" ");
    /** 選中存檔槽的雲端存檔摘要（#1709）：最後更新時間、大小、主要檔名。 */
    final WrapLabel slotSummary = new WrapLabel();
    final JLabel statusLabel = new JLabel(" ");
    /** 下載中才出現的「取消下載」（#1736，Win95 風格按鈕，與其他按鈕一致）。 */
    final CandyButton cancelButton = new CandyButton(CANCEL_TEXT, CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    /** 目前這次下載的取消旗標；沒有在下載時為 null。 */
    private DownloadCancel download;

    private NativeGameDescriptor game;
    private GameProcess running;
    private NativeGameDescriptor runningGame;
    /** 正在下載／安裝／同步。 */
    private boolean busy;
    private boolean disposed;
    private String savedProfile;
    /** 目前顯示的存檔槽資訊屬於哪個雲端存檔代號（換遊戲或版本就要重讀）；null 表示不顯示。 */
    private String infoSlot;
    /** 四個存檔槽的雲端資訊；null 表示還不知道（未連線、讀取中或讀取失敗）。 */
    private final SlotInfo[] infos = new SlotInfo[SLOT_KEYS.length];
    private int infoGen;
    private boolean infoLoading;
    private boolean infoFailed;
    /** 顯示用的時區與時鐘（測試可換）。 */
    ZoneId zone = ZoneId.systemDefault();
    /** 作業系統版本（{@code os.version}，測試可換），判斷引擎能不能在這台跑。 */
    String osVersion = System.getProperty("os.version", "");
    LongSupplier clock = System::currentTimeMillis;

    Diablo1Panel(Path dataDir, PluginSettings settings, Consumer<String> log, Background background,
                      SaveRemote remote, EngineInstaller installer, Net net, CommandRunner runner,
                      GameProcess.Launcher launcher, List<NativeGameDescriptor> games) {
        super(new BorderLayout(0, 6));
        this.dataDir = dataDir;
        this.settings = settings;
        this.log = log == null ? s -> { } : log;
        this.background = background;
        this.remote = remote == null ? SaveRemote.NONE : remote;
        this.installer = installer;
        this.net = net;
        this.runner = runner;
        this.launcher = launcher;
        this.games = games;
        this.gameList = new JList<>(games.toArray(new NativeGameDescriptor[0]));

        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // ---- 標題列 ----
        JLabel title = new JLabel(Diablo1Plugin.TITLE);
        title.setFont(UiFonts.chineseBold(15));
        title.setForeground(CandyTheme.INK);
        headerState.setFont(UiFonts.chinesePlain(12));
        headerState.setForeground(CandyTheme.MUTED);
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(title, BorderLayout.WEST);
        header.add(headerState, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // ---- 遊戲清單 ----
        gameList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        gameList.setFont(UiFonts.chinesePlain(13));
        gameList.setBackground(CandyTheme.FIELD);
        gameList.setForeground(CandyTheme.INK);
        gameList.setSelectionBackground(CandyTheme.ROW_SELECT);
        gameList.setSelectionForeground(CandyTheme.PINK_INK);
        gameList.setFocusable(false);
        gameList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus) {
                NativeGameDescriptor d = (NativeGameDescriptor) value;
                JLabel l = (JLabel) super.getListCellRendererComponent(list, d.title(), index, selected, false);
                l.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
                l.setToolTipText(d.engineName() + "：" + d.summary());
                return l;
            }
        });

        // ---- 詳細區 ----
        titleLabel.setFont(UiFonts.chineseBold(14));
        titleLabel.setForeground(CandyTheme.INK);
        summaryLabel.setFont(UiFonts.chinesePlain(12));
        summaryLabel.setForeground(CandyTheme.MUTED);
        for (JLabel l : new JLabel[] {engineLabel, dataLabel, runLabel, cloudHint, profileLabel, variantLabel}) {
            l.setFont(UiFonts.chinesePlain(12));
            l.setForeground(CandyTheme.INK);
        }
        cloudHint.setForeground(CandyTheme.MUTED);
        for (JCheckBox b : new JCheckBox[] {windowedBox, muteBox}) {
            b.setOpaque(false);
            b.setFont(UiFonts.chinesePlain(12));
            b.setFocusable(false);
        }
        windowedBox.setToolTipText("遊戲開成一般視窗，不佔滿整個螢幕");
        muteBox.setToolTipText("把遊戲的音效與音樂調到最小");
        profileBox.setFont(UiFonts.chinesePlain(12));
        profileBox.setFocusable(false);
        profileBox.setPrototypeDisplayValue("存檔一（12/31 23:59 · 888 KB）");
        profileBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus) {
                int i = index >= 0 ? index : profileBox.getSelectedIndex();
                // 沒有項目編號且不是存檔槽名稱的值是量寬度用的樣板字串，原樣顯示
                boolean sample = index < 0 && !java.util.Arrays.asList(SLOT_LABELS).contains(value);
                String text = !sample && i >= 0 && i < SLOT_LABELS.length ? slotLabel(i) : String.valueOf(value);
                JLabel l = (JLabel) super.getListCellRendererComponent(list, text, index, selected, false);
                l.setFont(profileBox.getFont()); // 量寬度與實際畫出來用同一個字型，才不會被截掉尾巴
                l.setToolTipText(!sample && i >= 0 && i < SLOT_LABELS.length ? slotTip(i) : null);
                return l;
            }
        });
        profileBox.setToolTipText(PROFILE_TIP);
        profileLabel.setLabelFor(profileBox);
        variantBox.setFont(UiFonts.chinesePlain(12));
        variantBox.setFocusable(false);
        variantBox.setToolTipText("自動判斷會玩原版（或試玩版）；DIABDAT.MPQ 旁邊有 hellfire.mpq 時可選地獄火");
        variantLabel.setLabelFor(variantBox);
        statusLabel.setFont(UiFonts.chinesePlain(12));
        statusLabel.setForeground(CandyTheme.INK);
        engineButton.setToolTipText("從引擎官方 GitHub Release 下載這台電腦適用的版本");
        importButton.setToolTipText("已經自己下載好引擎壓縮檔時，直接從本機安裝");

        JPanel detailHead = new JPanel(new BorderLayout(0, 2));
        detailHead.setOpaque(false);
        detailHead.add(titleLabel, BorderLayout.NORTH);
        detailHead.add(summaryLabel, BorderLayout.CENTER);

        JPanel engineSec = section("引擎", engineLabel, buttonRow(engineButton, importButton));
        JPanel dataSec = section("遊戲資料", dataLabel, buttonRow(dataButton, variantLabel, variantBox, freeButton));
        JPanel runSec = section("啟動", runLabel, buttonRow(windowedBox, muteBox, startButton, stopButton));
        slotSummary.setFont(UiFonts.chinesePlain(12));
        slotSummary.setForeground(CandyTheme.MUTED);
        JPanel cloudBody = new JPanel(new BorderLayout(0, 2));
        cloudBody.setOpaque(false);
        cloudBody.add(buttonRow(profileLabel, profileBox, uploadButton, pullButton), BorderLayout.NORTH);
        cloudBody.add(slotSummary, BorderLayout.CENTER);
        JPanel cloudSec = section("雲端存檔", cloudHint, cloudBody);

        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new javax.swing.BoxLayout(column, javax.swing.BoxLayout.Y_AXIS));
        for (JComponent c : new JComponent[] {detailHead, engineSec, dataSec, runSec, cloudSec}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            column.add(c);
            column.add(javax.swing.Box.createVerticalStrut(6));
        }
        JPanel columnHolder = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getPreferredSize() {
                // 寬度跟著捲動區，按鈕列才會折行而不是出現橫向捲軸
                Dimension d = super.getPreferredSize();
                Container p = getParent();
                if (p != null && p.getWidth() > 0) {
                    d.width = p.getWidth();
                }
                return d;
            }
        };
        columnHolder.setOpaque(false);
        columnHolder.add(column, BorderLayout.NORTH);
        JScrollPane detailScroll = new JScrollPane(columnHolder,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        detailScroll.setBorder(BorderFactory.createEmptyBorder());
        detailScroll.setOpaque(false);
        detailScroll.getViewport().setOpaque(false);
        detailScroll.getVerticalScrollBar().setUnitIncrement(16);

        // 只有一款遊戲，不顯示左邊的遊戲清單（gameList 仍保留，選取流程與經典遊戲相同）
        add(detailScroll, BorderLayout.CENTER);
        cancelButton.setToolTipText("中斷下載並刪掉還沒下載完的暫存檔");
        cancelButton.setVisible(false);
        JPanel statusBar = new JPanel(new BorderLayout(6, 0));
        statusBar.setOpaque(false);
        statusBar.add(statusLabel, BorderLayout.CENTER);
        statusBar.add(cancelButton, BorderLayout.EAST);
        add(statusBar, BorderLayout.SOUTH);

        // ---- 事件 ----
        gameList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                selectGame(gameList.getSelectedValue());
            }
        });
        engineButton.addActionListener(e -> downloadEngine(false));
        cancelButton.addActionListener(e -> cancelDownload());
        importButton.addActionListener(e -> importEngine());
        dataButton.addActionListener(e -> chooseData());
        freeButton.addActionListener(e -> downloadFreeData());
        startButton.addActionListener(e -> start());
        stopButton.addActionListener(e -> stop());
        uploadButton.addActionListener(e -> upload(false));
        pullButton.addActionListener(e -> pull());
        windowedBox.addActionListener(e -> putBool(game.id() + ".windowed", windowedBox.isSelected()));
        muteBox.addActionListener(e -> putBool(game.id() + ".muted", muteBox.isSelected()));
        variantBox.addActionListener(e -> variantChanged());
        String saved = settings == null ? "" : settings.getString(KEY_PROFILE, "");
        profileBox.setSelectedIndex(slotIndex(saved));
        savedProfile = profileName();
        profileBox.addActionListener(e -> profileChanged());

        String sel = settings == null ? "" : settings.getString(KEY_SELECTED, "");
        int idx = 0;
        for (int i = 0; i < games.size(); i++) {
            if (games.get(i).id().equals(sel)) {
                idx = i;
            }
        }
        if (!games.isEmpty()) {
            gameList.setSelectedIndex(idx);
        }
        adoptDownloadedData();
        status(IDLE_TEXT);
    }

    // ---- 版面小工具 ----

    static JLabel sectionTitle(String text) {
        JLabel t = new JLabel(text);
        t.setFont(UiFonts.chineseBold(12));
        t.setForeground(CandyTheme.INK);
        return t;
    }

    static JPanel buttonRow(JComponent... items) {
        JPanel row = new JPanel(new WrapFlow(FlowLayout.LEFT, 6, 4));
        row.setOpaque(false);
        for (JComponent c : items) {
            row.add(c);
        }
        return row;
    }

    static JPanel section(String title, JLabel info, JPanel buttons) {
        JPanel p = new JPanel(new BorderLayout(0, 2));
        p.setOpaque(false);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(CandyTheme.EDGE),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));
        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setOpaque(false);
        JLabel t = sectionTitle(title);
        t.setPreferredSize(new Dimension(Math.max(64, t.getPreferredSize().width), t.getPreferredSize().height));
        top.add(t, BorderLayout.WEST);
        top.add(info, BorderLayout.CENTER);
        p.add(top, BorderLayout.NORTH);
        p.add(buttons, BorderLayout.CENTER);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return p;
    }

    /**
     * 會依可用寬度自動折行的文字（#1709）：存檔摘要在窄視窗放不下時折成兩行，不截斷、不橫向溢出。
     * 內部用 HTML 標籤指定寬度；文字一律跳脫，檔名裡的特殊字元不會被當成標籤。
     */
    static final class WrapLabel extends JLabel {
        private String plain = " ";
        private int appliedWidth = -1;

        WrapLabel() {
            super(" ");
        }

        void setPlain(String text) {
            plain = text == null || text.isEmpty() ? " " : text;
            apply(appliedWidth > 0 ? appliedWidth : 320);
            setToolTipText(plain.trim().isEmpty() ? null : plain);
        }

        String plain() {
            return plain;
        }

        private void apply(int width) {
            appliedWidth = Math.max(60, width);
            setText("<html><body width=" + appliedWidth + ">" + escape(plain) + "</body></html>");
        }

        private static String escape(String t) {
            return t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
        }

        @Override
        public Dimension getPreferredSize() {
            // 高度依「可用寬度」折行後決定：先用目前的寬度，還沒排版過就用最近一個有寬度的上層
            int w = getWidth();
            Container c = getParent();
            while (w <= 0 && c != null) {
                w = c.getWidth();
                c = c.getParent();
            }
            if (w > 0 && w != appliedWidth) {
                apply(w);
            }
            return super.getPreferredSize();
        }

        @Override
        public void setBounds(int x, int y, int w, int h) {
            super.setBounds(x, y, w, h);
            if (w > 0 && w != appliedWidth) {
                apply(w);
                revalidate();
            }
        }
    }

    /** 會依寬度折行、並回報折行後高度的 FlowLayout。 */
    static final class WrapFlow extends FlowLayout {
        WrapFlow(int align, int hgap, int vgap) {
            super(align, hgap, vgap);
        }

        @Override
        public Dimension preferredLayoutSize(Container target) {
            return size(target, true);
        }

        @Override
        public Dimension minimumLayoutSize(Container target) {
            Dimension d = size(target, false);
            d.width -= getHgap() + 1;
            return d;
        }

        private Dimension size(Container target, boolean preferred) {
            synchronized (target.getTreeLock()) {
                int width = target.getWidth();
                Container c = target;
                while (width == 0 && c.getParent() != null) {
                    c = c.getParent();
                    width = c.getWidth();
                }
                if (width == 0) {
                    width = Integer.MAX_VALUE;
                }
                Insets in = target.getInsets();
                int max = width - in.left - in.right - getHgap() * 2;
                int rowW = 0;
                int rowH = 0;
                int w = 0;
                int h = in.top + in.bottom + getVgap() * 2;
                for (Component m : target.getComponents()) {
                    if (!m.isVisible()) {
                        continue;
                    }
                    Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
                    if (rowW > 0 && rowW + d.width > max) {
                        w = Math.max(w, rowW);
                        h += rowH + getVgap();
                        rowW = 0;
                        rowH = 0;
                    }
                    rowW += d.width + getHgap();
                    rowH = Math.max(rowH, d.height);
                }
                w = Math.max(w, rowW);
                h += rowH;
                return new Dimension(Math.min(w + in.left + in.right + getHgap() * 2, width), h);
            }
        }
    }

    // ---- 狀態 ----

    NativeGameDescriptor game() {
        return game;
    }

    void status(String text) {
        String t = text == null || text.isEmpty() ? " " : text;
        statusLabel.setText(t);
        statusLabel.setToolTipText(t.trim().isEmpty() ? null : t);
    }

    String statusText() {
        return statusLabel.getText();
    }

    boolean isRunning() {
        return running != null;
    }

    private void putBool(String key, boolean v) {
        if (settings != null) {
            try {
                settings.putBoolean(key, v);
            } catch (IOException e) {
                log.accept(LOG + "記不住設定：" + e.getMessage());
            }
        }
    }

    private void putString(String key, String v) {
        if (settings != null) {
            try {
                settings.putString(key, v);
            } catch (IOException e) {
                log.accept(LOG + "記不住設定：" + e.getMessage());
            }
        }
    }

    private String setting(String key) {
        return settings == null ? "" : settings.getString(key, "");
    }

    void selectGame(NativeGameDescriptor d) {
        if (d == null) {
            return;
        }
        game = d;
        putString(KEY_SELECTED, d.id());
        titleLabel.setText("《" + d.title() + "》 " + d.engineName());
        summaryLabel.setText(d.summary());
        dataButton.setText(d.dataButtonText());
        FreeData free = d.freeData();
        freeButton.setVisible(free != null);
        if (free != null) {
            freeButton.setText(free.buttonText);
            freeButton.setToolTipText("下載官方提供的" + free.label);
        }
        fillVariants(d);
        windowedBox.setSelected(settings == null || settings.getBoolean(d.id() + ".windowed", true));
        muteBox.setSelected(settings == null || settings.getBoolean(d.id() + ".muted", true));
        windowedBox.setVisible(d.hasWindowOptions());
        muteBox.setVisible(d.hasWindowOptions());
        refresh();
    }

    private void fillVariants(NativeGameDescriptor d) {
        fillingVariants = true;
        try {
            variantBox.removeAllItems();
            List<String[]> choices = d.variantChoices();
            String saved = setting(d.id() + ".variant");
            int sel = 0;
            for (int i = 0; i < choices.size(); i++) {
                variantBox.addItem(choices.get(i)[1]);
                if (choices.get(i)[0].equals(saved)) {
                    sel = i;
                }
            }
            if (!choices.isEmpty()) {
                variantBox.setSelectedIndex(sel);
            }
            variantLabel.setVisible(!choices.isEmpty());
            variantBox.setVisible(!choices.isEmpty());
        } finally {
            fillingVariants = false;
        }
    }

    /** 使用者在版本選單指定的版本代號；沒有選單時回傳 {@link NativeGameDescriptor#VARIANT_AUTO}。 */
    String preferredVariant() {
        if (game == null) {
            return NativeGameDescriptor.VARIANT_AUTO;
        }
        List<String[]> choices = game.variantChoices();
        int i = variantBox.getSelectedIndex();
        return i < 0 || i >= choices.size() ? NativeGameDescriptor.VARIANT_AUTO : choices.get(i)[0];
    }

    private void variantChanged() {
        if (fillingVariants || game == null) {
            return;
        }
        putString(game.id() + ".variant", preferredVariant());
        Path data = dataPath();
        if (data != null) {
            DataCheck c = check(game, data);
            status(c.ok ? "已改用" + c.message : c.message);
        }
        refresh();
    }

    /** 依目前的版本選擇檢查資料。 */
    DataCheck check(NativeGameDescriptor g, Path data) {
        return g.checkData(data, g == game ? preferredVariant() : setting(g.id() + ".variant"));
    }

    /** 目前玩的版本：資料檢查通過時用檢查結果，否則用使用者指定的版本（自動判斷時為空字串）。 */
    String currentVariant(NativeGameDescriptor g) {
        DataCheck c = check(g, g == game ? dataPath() : null);
        if (c.ok) {
            return c.variant;
        }
        String pref = g == game ? preferredVariant() : setting(g.id() + ".variant");
        return NativeGameDescriptor.VARIANT_AUTO.equals(pref) ? "" : pref;
    }

    Path dataPath() {
        String p = setting(game.id() + ".data");
        return p.isEmpty() ? null : Paths.get(p);
    }

    /** 依目前狀態更新所有文字與按鈕。 */
    void refresh() {
        if (game == null) {
            return;
        }
        Platform pf = installer.platform();
        boolean supported = !game.assetPatterns(pf).isEmpty();
        Path exe = installer.executable(game);
        String note = supported ? game.platformNote(pf, osVersion) : null;
        String ver = installer.installedVersion(game);
        boolean thisRunning = running != null && runningGame == game;
        if (!supported) {
            engineLabel.setText(game.engineName() + "：目前不支援 " + pf.label + "（支援 macOS Intel 與 Windows x64）");
        } else if (exe == null && note != null) {
            engineLabel.setText(game.engineName() + "：" + note);
        } else if (exe == null) {
            engineLabel.setText(game.engineName() + "：未下載（第一次啟動時會自動下載）");
        } else {
            engineLabel.setText(game.engineName() + (ver.isEmpty() || "latest".equals(ver) ? "" : " " + ver)
                    + "：已就緒");
        }
        engineLabel.setToolTipText(exe == null ? (note == null ? null : game.engineName() + "：" + note) : exe.toString());
        engineButton.setText(exe == null ? "下載引擎" : "重新下載");

        Path data = dataPath();
        DataCheck check = check(game, data);
        if (data == null) {
            dataLabel.setText(game.dataEmptyText());
            dataLabel.setToolTipText(null);
        } else {
            dataLabel.setText((check.ok ? check.message + "：" : "") + data.getFileName() + "　" + parentText(data));
            dataLabel.setToolTipText(check.ok ? data.toString() : check.message);
        }
        dataLabel.setForeground(data != null && !check.ok ? CandyTheme.ROW_SELECT : CandyTheme.INK);

        if (thisRunning) {
            runLabel.setText("執行中（獨立視窗）");
        } else if (running != null) {
            runLabel.setText("《" + runningGame.title() + "》執行中，請先停止再啟動其他遊戲");
        } else if (exe == null && note != null) {
            runLabel.setText("這台電腦無法執行官方版引擎");
        } else {
            runLabel.setText(check.ok ? "可以啟動" : "請先選好遊戲資料");
        }
        headerState.setText(running != null ? "《" + runningGame.title() + "》執行中"
                : !supported || exe == null && note != null ? "此平台不支援" : exe == null ? "引擎未下載" : "已就緒");

        boolean cloud = remote.available();
        cloudHint.setText(cloud ? "同步 " + game.engineName() + " 的存檔（不含遊戲資料）" : TIP_CLOUD_OFF);

        engineButton.setEnabled(supported && note == null && !busy && running == null);
        importButton.setEnabled(supported && !busy && running == null);
        dataButton.setEnabled(!busy && !thisRunning);
        freeButton.setEnabled(!busy && !thisRunning);
        variantBox.setEnabled(!busy && !thisRunning);
        windowedBox.setEnabled(!thisRunning);
        muteBox.setEnabled(!thisRunning);
        startButton.setEnabled(supported && (note == null || exe != null) && !busy && running == null && check.ok);
        stopButton.setEnabled(thisRunning);
        profileBox.setEnabled(!busy);
        uploadButton.setEnabled(cloud && !busy);
        pullButton.setEnabled(cloud && !busy && !thisRunning);
        syncSlotInfo();
        revalidate();
        repaint();
    }

    private static String parentText(Path p) {
        Path parent = p.toAbsolutePath().getParent();
        return parent == null ? "" : "（" + parent + "）";
    }

    private void setBusy(boolean b) {
        busy = b;
        refresh();
    }

    private Net.Progress progress(String what) {
        return (done, total) -> SwingUtilities.invokeLater(() -> {
            if (!disposed && busy) { // 工作結束後才到的進度不蓋掉結果
                status(what + " " + sizeText(done, total));
            }
        });
    }

    static String sizeText(long done, long total) {
        double mb = done / 1048576.0;
        if (total > 0) {
            return String.format(Locale.ROOT, "%d%%（%.1f／%.1f MB）", done * 100 / total, mb, total / 1048576.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", mb);
    }

    static String message(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null && (c.getMessage() == null || c.getMessage().isEmpty())) {
            c = c.getCause();
        }
        String m = c.getMessage();
        return m == null || m.isEmpty() ? c.getClass().getSimpleName() : m;
    }

    // ---- 引擎 ----

    /** 下載（或重新下載）引擎；{@code thenStart} 為 true 時裝好就接著啟動。 */
    void downloadEngine(boolean thenStart) {
        NativeGameDescriptor g = game;
        if (busy || running != null) {
            return;
        }
        DownloadCancel c = beginDownload();
        setBusy(true);
        status("正在取得 " + g.engineName() + " 最新版本…");
        Net.Progress p = progress("正在下載 " + g.engineName() + "…");
        background.run(() -> installer.install(g, p, c), exe -> {
            endDownload(c);
            setBusy(false);
            List<String> notes = installer.notes();
            String ver = installer.installedVersion(g);
            log.accept(LOG + "已安裝 " + g.engineName() + " " + ver + " → " + exe);
            status(g.engineName() + (ver.isEmpty() || "latest".equals(ver) ? "" : " " + ver) + " 已就緒"
                    + (notes.isEmpty() ? "" : "；" + notes.get(0)));
            if (thenStart && !c.isCancelled()) {
                start();
            }
        }, err -> {
            endDownload(c);
            setBusy(false);
            if (DownloadCancel.isCancel(err) || c.isCancelled()) {
                log.accept(LOG + "已取消下載 " + g.engineName());
                status(CANCELLED_TEXT); // 從「啟動」觸發的自動下載也不會接著啟動
                return;
            }
            log.accept(LOG + "下載 " + g.engineName() + " 失敗：" + message(err));
            status("下載引擎失敗：" + message(err) + "（可改用「匯入引擎檔…」）");
        });
    }

    /** 從本機的引擎壓縮檔安裝（使用者自己按才開選檔視窗）。 */
    void importEngine() {
        if (busy || running != null) {
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("選擇 " + game.engineName() + " 引擎壓縮檔");
        fc.setFileFilter(new FileNameExtensionFilter("引擎檔（Windows 用 zip、macOS 用 dmg）", "zip", "dmg"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || fc.getSelectedFile() == null) {
            return;
        }
        importEngine(fc.getSelectedFile().toPath());
    }

    void importEngine(Path archive) {
        NativeGameDescriptor g = game;
        setBusy(true);
        status("正在安裝 " + archive.getFileName() + "…");
        background.run(() -> installer.installArchive(g, archive, "匯入", archive.getFileName().toString()), exe -> {
            setBusy(false);
            log.accept(LOG + "已從 " + archive + " 安裝 " + g.engineName());
            List<String> notes = installer.notes();
            status(g.engineName() + " 已就緒" + (notes.isEmpty() ? "" : "；" + notes.get(0)));
        }, err -> {
            setBusy(false);
            status("安裝引擎失敗：" + message(err));
        });
    }

    // ---- 遊戲資料 ----

    void chooseData() {
        JFileChooser fc = new JFileChooser();
        Path cur = dataPath();
        if (cur != null && cur.toAbsolutePath().getParent() != null) {
            fc.setCurrentDirectory(cur.toAbsolutePath().getParent().toFile());
        }
        if (game.dataKind() == NativeGameDescriptor.DataKind.DIRECTORY) {
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        }
        fc.setDialogTitle(game.dataButtonText().replace("…", ""));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File f = fc.getSelectedFile();
        if (f != null) {
            setData(f.toPath());
        }
    }

    /** 記住資料路徑（就算檢查沒過也記，狀態列說明哪裡不對）。 */
    void setData(Path chosen) {
        Path data = game.normalizeData(chosen);
        String implied = game.impliedVariant(chosen);
        if (implied != null) {
            selectVariant(implied);
        }
        putString(game.id() + ".data", data.toAbsolutePath().toString());
        DataCheck c = check(game, data);
        status(c.ok ? "已選擇" + c.message + "：" + data.getFileName() : c.message);
        refresh();
    }

    void downloadFreeData() {
        NativeGameDescriptor g = game;
        FreeData free = g.freeData();
        if (free == null || busy) {
            return;
        }
        DownloadCancel c = beginDownload();
        setBusy(true);
        status("正在下載" + free.label + "…");
        Path home = installer.gameHome(g);
        background.run(() -> FreeDataDownloader.download(home, free, net, progress("正在下載 " + free.fileName + "…"), c),
                path -> {
                    endDownload(c);
                    setBusy(false);
                    log.accept(LOG + "已下載 " + path);
                    if (game == g) {
                        Path cur = dataPath();
                        if (cur == null || !check(g, cur).ok
                                || cur.getFileName().toString().equalsIgnoreCase(free.fileName)) {
                            putString(g.id() + ".data", path.toAbsolutePath().toString());
                            status("已下載並選用" + free.label);
                        } else {
                            status("已下載" + free.label + "（目前仍使用你選的完整版資料）");
                        }
                    }
                    refresh();
                }, err -> {
                    endDownload(c);
                    setBusy(false);
                    if (DownloadCancel.isCancel(err) || c.isCancelled()) {
                        log.accept(LOG + "已取消下載 " + free.fileName);
                        status(CANCELLED_TEXT);
                        return;
                    }
                    status("下載" + free.label + "失敗：" + message(err));
                });
    }

    // ---- 啟動／停止 ----

    void start() {
        NativeGameDescriptor g = game;
        if (busy || running != null || g == null) {
            return;
        }
        Path data = dataPath();
        DataCheck check = check(g, data);
        if (!check.ok) {
            status(check.message);
            return;
        }
        Path exe = installer.executable(g);
        String note = g.platformNote(installer.platform(), osVersion);
        if (exe == null && note != null) {
            status(g.engineName() + " 官方版" + note + "，請改用 Windows 或較新的 Mac");
            return;
        }
        if (exe == null) {
            if (g.assetPatterns(installer.platform()).isEmpty()) {
                status(g.engineName() + " 目前不支援 " + installer.platform().label);
                return;
            }
            status("第一次啟動，先下載 " + g.engineName() + "…");
            downloadEngine(true);
            return;
        }
        LaunchContext ctx = new LaunchContext(installer.platform(), exe, installer.gameHome(g), data, check,
                windowedBox.isSelected(), muteBox.isSelected());
        setBusy(true);
        status("正在啟動《" + g.title() + "》…");
        Path logFile = dataDir.resolve("logs").resolve(g.id() + ".log");
        background.run(() -> {
            List<String> problems = g.preflight(ctx, runner);
            if (!problems.isEmpty()) {
                throw new IOException(String.join("；", problems));
            }
            g.prepare(ctx);
            List<String> cmd = g.command(ctx);
            log.accept(LOG + "啟動 " + String.join(" ", cmd));
            Map<String, String> env = g.environment(ctx, System.getenv());
            return GameProcess.start(launcher, cmd, Paths.get(cmd.get(0)).getParent(), logFile, env,
                    (proc, code) -> SwingUtilities.invokeLater(() -> onExit(g, proc, code, check.variant)));
        }, proc -> {
            busy = false;
            if (!proc.hasExited()) {
                running = proc;
                runningGame = g;
                status("《" + g.title() + "》已開在獨立視窗" + (ctx.muted ? "（靜音）" : ""));
            }
            refresh();
        }, err -> {
            setBusy(false);
            log.accept(LOG + "啟動失敗：" + message(err));
            status("無法啟動：" + message(err));
        });
    }

    void stop() {
        GameProcess p = running;
        if (p == null) {
            return;
        }
        status("正在結束遊戲…");
        stopButton.setEnabled(false);
        background.run(() -> {
            p.stop();
            return null;
        }, v -> { }, err -> status("結束遊戲失敗：" + message(err)));
    }

    /** 遊戲結束（事件緒）：更新狀態，存檔有變就自動上傳。 */
    void onExit(NativeGameDescriptor g, GameProcess p, int code) {
        onExit(g, p, code, currentVariant(g));
    }

    void onExit(NativeGameDescriptor g, GameProcess p, int code, String variant) {
        boolean stopped = p.stopRequested();
        if (running == p) {
            running = null;
            runningGame = null;
        }
        if (disposed) {
            return;
        }
        log.accept(LOG + "《" + g.title() + "》結束（代碼 " + code + "）");
        status(stopped ? "遊戲已停止" : code == 0 ? "遊戲已結束"
                : "遊戲異常結束（代碼 " + code + "），詳細記錄在 " + dataDir.resolve("logs").resolve(g.id() + ".log"));
        refresh();
        if (game == g) {
            upload(true, variant);
        }
    }

    // ---- 雲端存檔 ----

    static int slotIndex(String saved) {
        if (saved != null) {
            String t = saved.trim();
            for (int i = 0; i < SLOT_KEYS.length; i++) {
                if (SLOT_KEYS[i].equals(t) || SLOT_LABELS[i].equals(t)) {
                    return i;
                }
            }
        }
        return 0;
    }

    String profileName() {
        int i = profileBox.getSelectedIndex();
        return SLOT_KEYS[i < 0 || i >= SLOT_KEYS.length ? 0 : i];
    }

    String profileLabelText() {
        int i = profileBox.getSelectedIndex();
        return SLOT_LABELS[i < 0 || i >= SLOT_LABELS.length ? 0 : i];
    }

    private void profileChanged() {
        String name = profileName();
        if (name.equals(savedProfile)) {
            return;
        }
        savedProfile = name;
        putString(KEY_PROFILE, name);
        status("存檔槽：" + profileLabelText());
        if (infoFailed) {
            loadSlotInfo(); // 上次沒讀到（離線）時，換槽順便再試一次
        }
        refresh();
        updateSlotText();
    }

    // ---- 存檔槽資訊（#1709） ----

    /** 選單裡第 i 個存檔槽的文字：還不知道時就是「存檔一」，知道了顯示時間與檔數（或大小），空槽顯示「（空）」。 */
    String slotLabel(int i) {
        return SlotInfo.label(SLOT_LABELS[i], infos[i], zone, clock.getAsLong());
    }

    /** 第 i 個存檔槽的摘要（也當選單項目的提示）；還不知道時為 null。 */
    String slotTip(int i) {
        return infos[i] == null ? null : SLOT_LABELS[i] + "：" + SlotInfo.summary(infos[i], zone, clock.getAsLong());
    }

    /** 目前選中存檔槽下方那一行摘要。 */
    String slotSummaryText() {
        return slotSummary.plain();
    }

    /** 這一代遊戲的雲端存檔代號；版本還不確定或沒開雲端時為 null。 */
    private String currentCloudSlot() {
        if (game == null || !remote.available()) {
            return null;
        }
        return game.cloudSlot(currentVariant(game));
    }

    /** 換遊戲、換版本或雲端連線改變時，重新讀四個存檔槽的資訊。 */
    private void syncSlotInfo() {
        String slot = currentCloudSlot();
        if (java.util.Objects.equals(slot, infoSlot)) {
            updateSlotText();
            return;
        }
        infoSlot = slot;
        infoGen++; // 作廢還在跑的舊讀取
        java.util.Arrays.fill(infos, null);
        infoLoading = false;
        infoFailed = false;
        if (slot != null) {
            loadSlotInfo();
        }
        updateSlotText();
    }

    private void updateSlotText() {
        int i = profileBox.getSelectedIndex();
        boolean show = infoSlot != null && i >= 0 && i < infos.length;
        slotSummary.setVisible(show);
        if (show) {
            slotSummary.setPlain(infos[i] != null ? SlotInfo.summary(infos[i], zone, clock.getAsLong())
                    : infoFailed ? SLOT_FAILED_TEXT : SLOT_LOADING_TEXT);
        }
        profileBox.setToolTipText(infoSlot == null ? PROFILE_TIP : PROFILE_TIP + "（選單會顯示各槽的最後更新時間與檔數）");
        profileBox.revalidate();
        profileBox.repaint();
        slotSummary.revalidate();
    }

    private static String nameKey(int i, String slot) {
        return KEY_CLOUD_NAMES + SaveRemote.profileKey(SLOT_KEYS[i]) + "/" + slot;
    }

    /** 快取的檔名；雲端內容已經換過（sha 不同）或沒有快取時為 null（舊存檔就只顯示時間與大小）。 */
    private static List<String> cachedNames(String cached, String sha) {
        if (cached == null || cached.isEmpty() || sha == null || sha.isEmpty()) {
            return null;
        }
        String[] parts = cached.split("\t");
        if (parts.length < 2 || !parts[0].equals(sha)) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (int k = 1; k < parts.length; k++) {
            if (!parts[k].isEmpty()) {
                out.add(parts[k]);
            }
        }
        return out.isEmpty() ? null : out;
    }

    private void rememberNames(int i, String slot, String sha, List<String> names) {
        if (settings == null || sha == null || sha.isEmpty() || names == null || names.isEmpty()) {
            return;
        }
        putString(nameKey(i, slot), sha + "\t" + String.join("\t", names));
    }

    /** 背景讀四個存檔槽的摘要（不卡畫面、不擋操作）；讀完更新選單與摘要，缺檔名的槽再背景補讀。 */
    private void loadSlotInfo() {
        String slot = infoSlot;
        NativeGameDescriptor g = game;
        if (slot == null || g == null || !remote.available()) {
            return;
        }
        int gen = ++infoGen;
        infoLoading = true;
        infoFailed = false;
        SaveRemote base = remote;
        String[] cached = new String[SLOT_KEYS.length];
        for (int i = 0; i < cached.length; i++) {
            cached[i] = setting(nameKey(i, slot));
        }
        background.run(() -> {
            SlotInfo[] out = new SlotInfo[SLOT_KEYS.length];
            String[] shas = new String[SLOT_KEYS.length];
            IOException first = null;
            boolean any = false;
            for (int i = 0; i < out.length; i++) {
                try {
                    SaveRemote.Meta m = base.forProfile(SLOT_KEYS[i]).info(slot);
                    out[i] = m == null ? SlotInfo.EMPTY : SlotInfo.of(m, cachedNames(cached[i], m.sha256));
                    shas[i] = m == null ? null : m.sha256;
                    any = true;
                } catch (IOException | RuntimeException e) {
                    if (first == null) {
                        first = e instanceof IOException ? (IOException) e : new IOException(message(e), e);
                    }
                }
            }
            if (!any && first != null) {
                throw first;
            }
            return out;
        }, loaded -> {
            if (disposed || gen != infoGen) {
                return;
            }
            infoLoading = false;
            System.arraycopy(loaded, 0, infos, 0, infos.length);
            updateSlotText();
            loadSlotNames(gen, slot, g);
        }, err -> {
            if (disposed || gen != infoGen) {
                return;
            }
            infoLoading = false;
            infoFailed = true;
            log.accept(LOG + "讀不到雲端存檔資訊：" + message(err));
            updateSlotText();
        });
    }

    /** 有存檔但還不知道檔名的槽（別台電腦上傳的舊存檔）：下載 ZIP 讀檔名並快取，之後同一份存檔不再下載。 */
    private void loadSlotNames(int gen, String slot, NativeGameDescriptor g) {
        boolean[] need = new boolean[infos.length];
        boolean anyNeed = false;
        for (int i = 0; i < infos.length; i++) {
            need[i] = infos[i] != null && infos[i].present && infos[i].names == null;
            anyNeed |= need[i];
        }
        if (!anyNeed) {
            return;
        }
        SaveRemote base = remote;
        background.run(() -> {
            @SuppressWarnings("unchecked")
            List<String>[] out = new List[infos.length];
            String[] shas = new String[infos.length];
            for (int i = 0; i < out.length; i++) {
                if (!need[i]) {
                    continue;
                }
                try {
                    byte[] zip = base.forProfile(SLOT_KEYS[i]).download(slot);
                    List<String> names = SlotInfo.zipNames(zip, g::isSaveFile);
                    if (!names.isEmpty()) {
                        out[i] = names;
                        rememberNames(i, slot, SaveBundle.sha256(zip), names);
                    }
                } catch (IOException | RuntimeException e) {
                    log.accept(LOG + "讀不到" + SLOT_LABELS[i] + "的檔名：" + message(e));
                }
            }
            return out;
        }, names -> {
            if (disposed || gen != infoGen) {
                return;
            }
            for (int i = 0; i < names.length; i++) {
                if (names[i] != null && infos[i] != null) {
                    infos[i] = infos[i].withNames(names[i]);
                }
            }
            updateSlotText();
        }, err -> { });
    }

    /** 本機同步紀錄的鍵：存檔槽＋遊戲的雲端代號。 */
    String syncKey(NativeGameDescriptor g, String slot) {
        return SaveRemote.profileKey(profileName()) + "/" + slot;
    }

    private void rememberSync(String key, String localSha, String remoteSha) {
        if (settings == null) {
            return;
        }
        try {
            Map<String, String> m = new LinkedHashMap<>();
            m.put(KEY_CLOUD_LOCAL + key, localSha == null ? "" : localSha);
            m.put(KEY_CLOUD_REMOTE + key, remoteSha == null ? "" : remoteSha);
            settings.putAll(m);
        } catch (IOException e) {
            log.accept(LOG + "記不住雲端同步狀態：" + e.getMessage());
        }
    }

    /**
     * 上傳存檔。{@code auto}（遊戲結束時）：沒變就不傳；雲端在上次同步後被別台電腦改過就不覆蓋；沒開雲端時完全不出聲。
     */
    void upload(boolean auto) {
        upload(auto, game == null ? "" : currentVariant(game));
    }

    /** {@code variant}：要上傳哪個版本的存檔（遊戲結束時用剛剛玩的版本）。 */
    void upload(boolean auto, String variant) {
        NativeGameDescriptor g = game;
        if (busy || !remote.available()) {
            if (!auto) {
                status(busy ? "正在處理其他工作…" : TIP_CLOUD_OFF);
            }
            return;
        }
        String slot = g.cloudSlot(variant);
        if (slot == null) {
            if (!auto) {
                status(NEED_VARIANT_TEXT);
            }
            return;
        }
        String key = syncKey(g, slot);
        SaveRemote r = remote.forProfile(profileName());
        String label = profileLabelText();
        Path saves = g.saveDir(installer.gameHome(g), variant);
        String lastLocal = setting(KEY_CLOUD_LOCAL + key);
        String lastRemote = setting(KEY_CLOUD_REMOTE + key);
        int slotIdx = profileBox.getSelectedIndex();
        AtomicReference<SlotInfo> uploaded = new AtomicReference<>();
        if (!auto) {
            status("正在整理存檔…");
        }
        setBusy(true);
        background.run(() -> {
            byte[] zip = SaveBundle.bundle(saves, g::isSaveFile);
            if (zip == null) {
                return auto ? null : "還沒有存檔可以上傳";
            }
            String localSha = SaveBundle.sha256(zip);
            if (auto) {
                if (localSha.equals(lastLocal)) {
                    return null;
                }
                SaveRemote.Meta cloud = r.info(slot);
                if (cloud != null && !cloud.sha256.equals(lastRemote) && !cloud.sha256.equals(localSha)) {
                    return "雲端「" + label + "」有其他電腦的新存檔，未自動上傳（可手動按「上傳存檔」或「下載存檔」）";
                }
            }
            SaveRemote.Meta m = r.upload(slot, zip);
            rememberSync(key, localSha, m.sha256);
            List<String> names = SlotInfo.zipNames(zip, g::isSaveFile);
            rememberNames(slotIdx, slot, m.sha256, names);
            uploaded.set(SlotInfo.of(m, names));
            log.accept(LOG + "已上傳 " + g.engineName() + " 存檔到 " + label + "（" + zip.length + " bytes）");
            return "存檔已上傳到「" + label + "」";
        }, msg -> {
            SlotInfo now = uploaded.get();
            if (now != null && slot.equals(infoSlot) && slotIdx >= 0 && slotIdx < infos.length) {
                infos[slotIdx] = now; // 先立刻更新選單與摘要，再背景跟雲端對一次
            }
            setBusy(false);
            if (msg != null) {
                status(msg);
            }
            if (now != null) {
                loadSlotInfo();
                updateSlotText();
            }
        }, err -> {
            setBusy(false);
            status(err instanceof SaveBundle.TooLarge ? err.getMessage() : "雲端同步失敗：" + message(err));
        });
    }

    /** 下載雲端存檔還原到存檔資料夾（會被覆蓋的檔案先備份）。遊戲執行中不能下載。 */
    void pull() {
        NativeGameDescriptor g = game;
        if (busy || !remote.available() || (running != null && runningGame == g)) {
            status(running != null ? "請先停止遊戲再下載存檔" : busy ? "正在處理其他工作…" : TIP_CLOUD_OFF);
            return;
        }
        String variant = currentVariant(g);
        String slot = g.cloudSlot(variant);
        if (slot == null) {
            status(NEED_VARIANT_TEXT);
            return;
        }
        String key = syncKey(g, slot);
        SaveRemote r = remote.forProfile(profileName());
        String label = profileLabelText();
        int slotIdx = profileBox.getSelectedIndex();
        AtomicReference<Boolean> pulled = new AtomicReference<>(false);
        Path saves = g.saveDir(installer.gameHome(g), variant);
        Path backups = dataDir.resolve("save-backups").resolve(g.id());
        setBusy(true);
        status("正在下載存檔…");
        background.run(() -> {
            byte[] zip = r.download(slot);
            if (zip == null) {
                return "「" + label + "」還沒有 " + g.title() + " 的存檔";
            }
            List<String> names = SaveBundle.restore(zip, saves, g::isSaveFile, backups);
            byte[] now = SaveBundle.bundle(saves, g::isSaveFile);
            rememberSync(key, now == null ? "" : SaveBundle.sha256(now), SaveBundle.sha256(zip));
            rememberNames(slotIdx, slot, SaveBundle.sha256(zip), SlotInfo.zipNames(zip, g::isSaveFile));
            pulled.set(true);
            log.accept(LOG + "已從 " + label + " 還原 " + names.size() + " 個存檔");
            return "已從「" + label + "」還原 " + names.size() + " 個存檔";
        }, msg -> {
            setBusy(false);
            status(msg);
            if (pulled.get()) {
                loadSlotInfo(); // 下載後檔名與時間以雲端為準，立刻重讀
                updateSlotText();
            }
        }, err -> {
            setBusy(false);
            status("雲端同步失敗：" + message(err));
        });
    }

    /** 外掛停止：不再更新畫面；遊戲視窗保留（不強制關閉，避免沒存到的進度不見）。 */
    void dispose() {
        disposed = true;
        DownloadCancel c = download;
        if (c != null) {
            c.cancel(); // 下載中停用外掛：中斷下載、清掉暫存檔，背景緒乾淨結束
        }
        if (running != null) {
            log.accept(LOG + "外掛停止，遊戲視窗保留執行");
        }
    }

    // ---- 取消下載（#1736） ----

    /** 開始一次可取消的下載：顯示「取消下載」。 */
    private DownloadCancel beginDownload() {
        DownloadCancel c = new DownloadCancel();
        download = c;
        cancelButton.setText(CANCEL_TEXT);
        cancelButton.setEnabled(true);
        cancelButton.setVisible(true);
        revalidate();
        return c;
    }

    /** 下載結束（完成、失敗或取消）：藏起「取消下載」。 */
    private void endDownload(DownloadCancel c) {
        if (download == c) {
            download = null;
            cancelButton.setVisible(false);
            cancelButton.setText(CANCEL_TEXT);
            cancelButton.setEnabled(true);
            revalidate();
        }
    }

    /** 使用者按「取消下載」：按鈕改成「取消中…」並停用，背景下載收到後會中斷並清掉暫存檔。 */
    void cancelDownload() {
        DownloadCancel c = download;
        if (c == null || c.isCancelled()) {
            return;
        }
        cancelButton.setText(CANCELLING_TEXT);
        cancelButton.setEnabled(false);
        status(CANCELLING_TEXT);
        c.cancel();
    }

    /** 正在下載（「取消下載」看得到）。 */
    boolean isDownloading() {
        return download != null;
    }

    /** 選版本選單裡的某個版本（會記住）。 */
    private void selectVariant(String variant) {
        List<String[]> choices = game.variantChoices();
        for (int i = 0; i < choices.size(); i++) {
            if (choices.get(i)[0].equals(variant)) {
                fillingVariants = true;
                try {
                    variantBox.setSelectedIndex(i);
                } finally {
                    fillingVariants = false;
                }
                putString(game.id() + ".variant", variant);
                return;
            }
        }
    }

    /**
     * 還沒選資料、但遊戲資料夾裡已經有下載好的免費試玩版（例如以前用「經典遊戲」外掛下載過，資料夾共用）時，
     * 直接選用，不用再下載一次。只看本機、不連網、不跳窗。
     */
    void adoptDownloadedData() {
        NativeGameDescriptor g = game;
        if (g == null || dataPath() != null || g.freeData() == null) {
            return;
        }
        Path p = FreeDataDownloader.target(installer.gameHome(g), g.freeData());
        if (check(g, p).ok) {
            putString(g.id() + ".data", p.toAbsolutePath().toString());
            refresh();
        }
    }
}
