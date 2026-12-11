package com.example.plugin.gzdoom;

import com.example.plugin.PluginSettings;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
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
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * 「毀滅戰士」分頁（#1727）：引擎、遊戲資料（IWAD）、啟動、雲端存檔四區，最下面是狀態列與「取消下載」。
 *
 * <p>辦公室低調：所有結果只寫在狀態列，不跳窗、不搶焦點、不發音效；只有使用者自己按「匯入…」才會開檔案選擇視窗。
 * 遊戲開在獨立原生視窗，外掛停止時不強制關閉遊戲（避免沒存到的進度不見），但會取消還在跑的下載。
 */
final class GzdoomPanel extends JPanel {

    /** 背景工作（外掛裡用核心的 runInBackground，測試換成同步或另開執行緒）。 */
    interface Background {
        <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError);
    }

    static final String KEY_IWAD = "iwad";
    static final String KEY_WINDOWED = "windowed";
    static final String KEY_MUTED = "muted";
    static final String KEY_PROFILE = "cloud.profile";
    static final String KEY_CLOUD_LOCAL = "cloud.local.";
    static final String KEY_CLOUD_REMOTE = "cloud.remote.";
    static final String KEY_CLOUD_NAMES = "cloud.names.";
    static final String[] SLOT_LABELS = {"存檔一", "存檔二", "存檔三"};
    /** 「存檔一」用預設槽，其他用 slot-2、slot-3（與其他遊戲外掛相同的對應）。 */
    static final String[] SLOT_KEYS = {SaveRemote.DEFAULT_PROFILE, "slot-2", "slot-3"};
    static final String PROFILE_TIP = "選一個存檔槽：同事各選不同的槽就不會互相覆蓋；在另一台電腦選同一個槽就能接著玩";
    static final String SLOT_LOADING_TEXT = "正在讀取雲端存檔資訊…";
    static final String SLOT_FAILED_TEXT = "暫時讀不到雲端存檔資訊";
    static final String TIP_CLOUD_OFF = "開啟「設定 → 連線」的雲端連線後，就能把存檔同步到其他電腦";
    static final String IDLE_TEXT = "匯入遊戲資料或下載免費 Freedoom 後按「啟動」，遊戲會開在獨立視窗";
    static final String NO_IWAD_TEXT = "還沒有遊戲資料：按「匯入遊戲資料…」選 DOOM.WAD／DOOM2.WAD，或按「下載免費 Freedoom」";
    static final String CANCELLED_TEXT = "已取消下載";
    static final String CANCEL_TEXT = "取消下載";
    static final String CANCELLING_TEXT = "取消中…";
    static final String SUMMARY = "FPS 鼻祖《毀滅戰士》系列的開源引擎：高速走位、找鑰匙卡、迷宮探險，一關約 5～10 分鐘。"
            + "可用自備的 GOG／Steam 版資料，或免費的 Freedoom。";

    private final Path dataDir;
    private final PluginSettings settings;
    private final Consumer<String> log;
    private final Background background;
    private final SaveRemote remote;
    private final EngineInstaller installer;
    private final Net net;
    private final GameProcess.Launcher launcher;

    final JLabel headerState = new JLabel(" ");
    final JLabel summaryLabel = new JLabel(" ");
    final WrapLabel engineLabel = new WrapLabel();
    final CandyButton engineButton = new CandyButton("下載引擎", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton importEngineButton = new CandyButton("匯入引擎檔…", CandyButton.Variant.SECONDARY,
            CandyButton.Size.SMALL);
    final WrapLabel dataLabel = new WrapLabel();
    final JComboBox<Path> iwadBox = new JComboBox<>();
    final CandyButton importWadButton = new CandyButton("匯入遊戲資料…", CandyButton.Variant.SECONDARY,
            CandyButton.Size.SMALL);
    final CandyButton freedoomButton = new CandyButton("下載免費 Freedoom", CandyButton.Variant.SECONDARY,
            CandyButton.Size.SMALL);
    final JCheckBox windowedBox = new JCheckBox("視窗化");
    final JCheckBox muteBox = new JCheckBox("靜音");
    final WrapLabel runLabel = new WrapLabel();
    final CandyButton startButton = new CandyButton("啟動", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
    final CandyButton stopButton = new CandyButton("停止", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel profileLabel = new JLabel("存檔槽");
    final JComboBox<String> profileBox = new JComboBox<>(SLOT_LABELS);
    final CandyButton uploadButton = new CandyButton("上傳存檔", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton pullButton = new CandyButton("下載存檔", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final WrapLabel cloudHint = new WrapLabel();
    final WrapLabel slotSummary = new WrapLabel();
    final JLabel statusLabel = new JLabel(" ");
    /** 下載引擎或 Freedoom 時才出現在狀態列右邊。 */
    final CandyButton cancelButton = new CandyButton(CANCEL_TEXT, CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);

    private GameProcess running;
    private Path runningIwad;
    private boolean busy;
    private boolean disposed;
    /** 正在下載的取消開關；沒有下載時為 null。 */
    private Cancel download;
    private boolean fillingIwads;
    private String savedProfile;
    private String infoSlot;
    private final SlotInfo[] infos = new SlotInfo[SLOT_KEYS.length];
    private int infoGen;
    private boolean infoFailed;
    ZoneId zone = ZoneId.systemDefault();
    LongSupplier clock = System::currentTimeMillis;

    GzdoomPanel(Path dataDir, PluginSettings settings, Consumer<String> log, Background background,
                SaveRemote remote, EngineInstaller installer, Net net, GameProcess.Launcher launcher) {
        super(new BorderLayout(0, 6));
        this.dataDir = dataDir;
        this.settings = settings;
        this.log = log == null ? s -> { } : log;
        this.background = background;
        this.remote = remote == null ? SaveRemote.NONE : remote;
        this.installer = installer;
        this.net = net;
        this.launcher = launcher;

        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // ---- 標題列 ----
        JLabel title = new JLabel(GzdoomPlugin.TITLE);
        title.setFont(UiFonts.chineseBold(15));
        title.setForeground(CandyTheme.INK);
        headerState.setFont(UiFonts.chinesePlain(12));
        headerState.setForeground(CandyTheme.MUTED);
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(title, BorderLayout.WEST);
        header.add(headerState, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // ---- 內容 ----
        WrapLabel summary = new WrapLabel();
        summary.setPlain(SUMMARY);
        summary.setFont(UiFonts.chinesePlain(12));
        summary.setForeground(CandyTheme.MUTED);
        for (JLabel l : new JLabel[] {engineLabel, dataLabel, runLabel, cloudHint, profileLabel, statusLabel}) {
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
        muteBox.setToolTipText("關閉遊戲的音效與音樂");
        engineButton.setToolTipText("從 GZDoom 官方 GitHub Release 下載這台電腦適用的版本（" + EngineInstaller.VERSION + "）");
        importEngineButton.setToolTipText("已經自己下載好 GZDoom 官方 zip 時，直接從本機安裝");
        importWadButton.setToolTipText("選 GOG／Steam 版的 DOOM.WAD、DOOM2.WAD、HERETIC.WAD 等檔案，或整個遊戲資料夾");
        freedoomButton.setToolTipText("下載免費開源的 Freedoom 第一部與第二部（約 23 MB）");
        cancelButton.setToolTipText("停止目前的下載並清掉下載到一半的檔案");
        iwadBox.setFont(UiFonts.chinesePlain(12));
        iwadBox.setFocusable(false);
        iwadBox.setPrototypeDisplayValue(java.nio.file.Paths.get("最終毀滅：Plutonia 實驗 xx"));
        iwadBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus) {
                String text = value instanceof Path ? Iwads.label((Path) value) : "（尚未匯入）";
                JLabel l = (JLabel) super.getListCellRendererComponent(list, text, index, selected, false);
                l.setFont(iwadBox.getFont());
                l.setToolTipText(value instanceof Path ? ((Path) value).getFileName().toString() : null);
                return l;
            }
        });
        profileBox.setFont(UiFonts.chinesePlain(12));
        profileBox.setFocusable(false);
        profileBox.setPrototypeDisplayValue("存檔一（12/31 23:59 · 888 KB）");
        profileBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus) {
                int i = index >= 0 ? index : profileBox.getSelectedIndex();
                boolean sample = index < 0 && !Arrays.asList(SLOT_LABELS).contains(value);
                String text = !sample && i >= 0 && i < SLOT_LABELS.length ? slotLabel(i) : String.valueOf(value);
                JLabel l = (JLabel) super.getListCellRendererComponent(list, text, index, selected, false);
                l.setFont(profileBox.getFont());
                return l;
            }
        });
        profileBox.setToolTipText(PROFILE_TIP);
        slotSummary.setFont(UiFonts.chinesePlain(12));
        slotSummary.setForeground(CandyTheme.MUTED);

        JPanel engineSec = section("引擎", engineLabel, buttonRow(engineButton, importEngineButton));
        JPanel dataSec = section("遊戲資料", dataLabel, buttonRow(iwadBox, importWadButton, freedoomButton));
        JPanel runSec = section("啟動", runLabel, buttonRow(windowedBox, muteBox, startButton, stopButton));
        JPanel cloudBody = new JPanel(new BorderLayout(0, 2));
        cloudBody.setOpaque(false);
        cloudBody.add(buttonRow(profileLabel, profileBox, uploadButton, pullButton), BorderLayout.NORTH);
        cloudBody.add(slotSummary, BorderLayout.CENTER);
        JPanel cloudSec = section("雲端存檔", cloudHint, cloudBody);

        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        for (JComponent c : new JComponent[] {summary, engineSec, dataSec, runSec, cloudSec}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            column.add(c);
            column.add(Box.createVerticalStrut(6));
        }
        JPanel columnHolder = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                Container p = getParent();
                if (p != null && p.getWidth() > 0) {
                    d.width = p.getWidth(); // 寬度跟著捲動區，按鈕列折行而不是出現橫向捲軸
                }
                return d;
            }
        };
        columnHolder.setOpaque(false);
        columnHolder.add(column, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(columnHolder, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);

        // ---- 狀態列：左邊文字（含下載進度），右邊「取消下載」 ----
        JPanel statusBar = new JPanel(new BorderLayout(6, 0));
        statusBar.setOpaque(false);
        statusBar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, CandyTheme.EDGE),
                BorderFactory.createEmptyBorder(4, 0, 0, 0)));
        statusBar.add(statusLabel, BorderLayout.CENTER);
        cancelButton.setVisible(false);
        statusBar.add(cancelButton, BorderLayout.EAST);
        add(statusBar, BorderLayout.SOUTH);

        // ---- 設定與事件 ----
        windowedBox.setSelected(settings == null || settings.getBoolean(KEY_WINDOWED, true));
        muteBox.setSelected(settings == null || settings.getBoolean(KEY_MUTED, true));
        String savedSlot = settings == null ? "" : settings.getString(KEY_PROFILE, "");
        profileBox.setSelectedIndex(slotIndex(savedSlot));
        savedProfile = profileName();

        engineButton.addActionListener(e -> downloadEngine(false));
        importEngineButton.addActionListener(e -> importEngine());
        importWadButton.addActionListener(e -> importWads());
        freedoomButton.addActionListener(e -> downloadFreedoom());
        startButton.addActionListener(e -> start());
        stopButton.addActionListener(e -> stop());
        uploadButton.addActionListener(e -> upload(false));
        pullButton.addActionListener(e -> pull());
        cancelButton.addActionListener(e -> cancelDownload());
        windowedBox.addActionListener(e -> putBool(KEY_WINDOWED, windowedBox.isSelected()));
        muteBox.addActionListener(e -> putBool(KEY_MUTED, muteBox.isSelected()));
        iwadBox.addActionListener(e -> iwadChanged());
        profileBox.addActionListener(e -> profileChanged());

        reloadIwads(null);
        status(IDLE_TEXT);
        refresh();
    }

    // ---- 版面小工具 ----

    static JPanel buttonRow(JComponent... items) {
        JPanel row = new JPanel(new WrapFlow(FlowLayout.LEFT, 6, 4));
        row.setOpaque(false);
        for (JComponent c : items) {
            row.add(c);
        }
        return row;
    }

    static JPanel section(String title, JLabel info, JPanel body) {
        JPanel p = new JPanel(new BorderLayout(0, 2));
        p.setOpaque(false);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(CandyTheme.EDGE),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));
        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setOpaque(false);
        JLabel t = new JLabel(title);
        t.setFont(UiFonts.chineseBold(12));
        t.setForeground(CandyTheme.INK);
        t.setPreferredSize(new Dimension(Math.max(64, t.getPreferredSize().width), t.getPreferredSize().height));
        top.add(t, BorderLayout.WEST);
        top.add(info, BorderLayout.CENTER);
        p.add(top, BorderLayout.NORTH);
        p.add(body, BorderLayout.CENTER);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return p;
    }

    /** 依可用寬度自動折行的文字；內容一律跳脫。 */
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

    boolean isDownloading() {
        return download != null;
    }

    Path iwadDir() {
        return installer.home().resolve(Iwads.DIR);
    }

    /** 目前選的 IWAD；沒有回傳 null。 */
    Path selectedIwad() {
        Object v = iwadBox.getSelectedItem();
        return v instanceof Path ? (Path) v : null;
    }

    private void putBool(String key, boolean v) {
        if (settings != null) {
            try {
                settings.putBoolean(key, v);
            } catch (IOException e) {
                log.accept("毀滅戰士：記不住設定：" + e.getMessage());
            }
        }
    }

    private void putString(String key, String v) {
        if (settings != null) {
            try {
                settings.putString(key, v);
            } catch (IOException e) {
                log.accept("毀滅戰士：記不住設定：" + e.getMessage());
            }
        }
    }

    private String setting(String key) {
        return settings == null ? "" : settings.getString(key, "");
    }

    void refresh() {
        Platform platform = installer.platform();
        boolean supported = EngineInstaller.assetFor(platform) != null;
        Path exe = installer.executable();
        String ver = installer.installedVersion();
        if (exe != null) {
            engineLabel.setPlain("GZDoom " + (ver.isEmpty() ? "" : ver + " ") + "已就緒（" + platform.label + "）");
            headerState.setText("引擎 " + (ver.isEmpty() ? "已安裝" : ver));
        } else if (supported) {
            engineLabel.setPlain("尚未下載 GZDoom（第一次啟動時自動下載，約 "
                    + EngineInstaller.assetFor(platform).size / 1048576 + " MB）");
            headerState.setText("引擎未下載");
        } else {
            engineLabel.setPlain("GZDoom 目前不支援 " + platform.label + "（支援 Windows x64 與 macOS）");
            headerState.setText("不支援此平台");
        }
        Path iwad = selectedIwad();
        dataLabel.setPlain(iwad == null ? "尚未匯入遊戲資料" : "使用 " + iwad.getFileName() + "（共 " + iwadBox.getItemCount() + " 組）");
                boolean run = running != null;
        runLabel.setPlain(run ? "《" + Iwads.label(runningIwad) + "》執行中" : iwad == null ? "先選好遊戲資料" : "準備就緒");
        boolean idle = !busy && !run;
        engineButton.setText(exe == null ? "下載引擎" : "重新下載引擎");
        engineButton.setEnabled(idle && supported);
        importEngineButton.setEnabled(idle);
        importWadButton.setEnabled(!busy);
        freedoomButton.setEnabled(!busy);
        iwadBox.setEnabled(!busy && !run && iwadBox.getItemCount() > 0);
        windowedBox.setEnabled(!run);
        muteBox.setEnabled(!run);
        startButton.setEnabled(idle && iwad != null && (exe != null || supported));
        stopButton.setEnabled(run);
        boolean cloud = remote.available();
        cloudHint.setPlain(!cloud ? TIP_CLOUD_OFF : iwad == null ? "選好遊戲資料後才能同步存檔"
                : "同步《" + Iwads.label(iwad) + "》的存檔（不含遊戲資料檔）");
        profileBox.setEnabled(cloud && !busy);
        uploadButton.setEnabled(cloud && !busy && iwad != null);
        pullButton.setEnabled(cloud && !busy && iwad != null && !run);
        cancelButton.setVisible(download != null);
        syncSlotInfo();
        revalidate();
        repaint();
    }

    private void setBusy(boolean b) {
        busy = b;
        refresh();
    }

    private Net.Progress progress(String what) {
        return (done, total) -> SwingUtilities.invokeLater(() -> {
            if (!disposed && busy && download != null && !download.isCancelled()) {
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

    static boolean isCancelled(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof Cancel.Cancelled) {
                return true;
            }
        }
        return false;
    }

    // ---- 下載與取消 ----

    private Cancel beginDownload() {
        download = new Cancel();
        cancelButton.setText(CANCEL_TEXT);
        cancelButton.setEnabled(true);
        return download;
    }

    private void endDownload(Cancel c) {
        if (download == c) {
            download = null;
        }
        cancelButton.setText(CANCEL_TEXT);
        cancelButton.setEnabled(true);
    }

    /** 「取消下載」：馬上中斷串流，背景工作結束後狀態列顯示「已取消下載」。 */
    void cancelDownload() {
        Cancel c = download;
        if (c == null || c.isCancelled()) {
            return;
        }
        cancelButton.setText(CANCELLING_TEXT);
        cancelButton.setEnabled(false);
        status(CANCELLING_TEXT);
        log.accept("毀滅戰士：使用者取消下載");
        c.cancel();
    }

    /** 下載（或重新下載）引擎；{@code thenStart} 為 true 時裝好就接著啟動（取消時不會啟動）。 */
    void downloadEngine(boolean thenStart) {
        if (busy || running != null) {
            return;
        }
        Cancel c = beginDownload();
        setBusy(true);
        status("正在下載 GZDoom " + EngineInstaller.VERSION + "…");
        Net.Progress p = progress("正在下載 GZDoom…");
        background.run(() -> installer.install(p, c), exe -> {
            endDownload(c);
            setBusy(false);
            if (disposed) {
                return;
            }
            List<String> notes = installer.notes();
            log.accept("毀滅戰士：已安裝 GZDoom " + installer.installedVersion() + " → " + exe);
            status("GZDoom " + installer.installedVersion() + " 已就緒" + (notes.isEmpty() ? "" : "；" + notes.get(0)));
            if (thenStart && !c.isCancelled()) {
                start();
            }
        }, err -> {
            endDownload(c);
            setBusy(false);
            if (isCancelled(err) || c.isCancelled()) {
                status(CANCELLED_TEXT);
                return;
            }
            log.accept("毀滅戰士：下載 GZDoom 失敗：" + message(err));
            status("下載引擎失敗：" + message(err) + "（可改用「匯入引擎檔…」）");
        });
    }

    /** 從本機的 GZDoom 官方 zip 安裝（使用者自己按才開選檔視窗）。 */
    void importEngine() {
        if (busy || running != null) {
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("選擇 GZDoom 官方 zip");
        fc.setFileFilter(new FileNameExtensionFilter("GZDoom 壓縮檔（zip）", "zip"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || fc.getSelectedFile() == null) {
            return;
        }
        importEngine(fc.getSelectedFile().toPath());
    }

    void importEngine(Path archive) {
        if (busy || running != null) {
            return;
        }
        setBusy(true);
        status("正在安裝 " + archive.getFileName() + "…");
        background.run(() -> installer.installArchive(archive, "匯入", archive.getFileName().toString()), exe -> {
            setBusy(false);
            log.accept("毀滅戰士：已從 " + archive + " 安裝 GZDoom");
            List<String> notes = installer.notes();
            status("GZDoom 已就緒" + (notes.isEmpty() ? "" : "；" + notes.get(0)));
        }, err -> {
            setBusy(false);
            status("安裝引擎失敗：" + message(err));
        });
    }

    // ---- 遊戲資料 ----

    /** 重讀 iwads/；{@code prefer} 不為 null 時選它，否則選上次記住的。 */
    void reloadIwads(Path prefer) {
        List<Path> list = Iwads.installed(iwadDir());
        String want = prefer != null ? prefer.getFileName().toString() : setting(KEY_IWAD);
        fillingIwads = true;
        try {
            iwadBox.removeAllItems();
            Path pick = null;
            for (Path p : list) {
                iwadBox.addItem(p);
                if (p.getFileName().toString().equalsIgnoreCase(want)) {
                    pick = p;
                }
            }
            if (pick == null && !list.isEmpty()) {
                pick = list.get(0);
            }
            iwadBox.setSelectedItem(pick);
        } finally {
            fillingIwads = false;
        }
        Path sel = selectedIwad();
        if (sel != null && prefer != null) {
            putString(KEY_IWAD, sel.getFileName().toString());
        }
    }

    private void iwadChanged() {
        if (fillingIwads) {
            return;
        }
        Path sel = selectedIwad();
        if (sel != null) {
            putString(KEY_IWAD, sel.getFileName().toString());
            status("已選擇《" + Iwads.label(sel) + "》");
        }
        refresh();
    }

    /** 選 IWAD 檔（可多選）或整個遊戲資料夾。 */
    void importWads() {
        if (busy) {
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("選擇遊戲資料（DOOM.WAD、DOOM2.WAD…或遊戲資料夾）");
        fc.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        fc.setMultiSelectionEnabled(true);
        fc.setFileFilter(new FileNameExtensionFilter("遊戲資料（.wad）", "wad", "WAD"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File[] files = fc.getSelectedFiles();
        if ((files == null || files.length == 0) && fc.getSelectedFile() != null) {
            files = new File[] {fc.getSelectedFile()};
        }
        List<Path> picked = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                picked.add(f.toPath());
            }
        }
        importWads(picked);
    }

    void importWads(List<Path> picked) {
        if (busy || picked == null || picked.isEmpty()) {
            return;
        }
        Path dir = iwadDir();
        setBusy(true);
        status("正在匯入遊戲資料…");
        background.run(() -> {
            List<Path> found = new ArrayList<>();
            List<String> rejected = new ArrayList<>();
            for (Path p : picked) {
                List<Path> s = Iwads.scan(p);
                if (s.isEmpty()) {
                    rejected.add(java.nio.file.Files.isDirectory(p) ? p.getFileName() + " 裡找不到遊戲主資料檔（IWAD）"
                            : Iwads.rejectReason(p));
                }
                found.addAll(s);
            }
            List<Path> imported = new ArrayList<>();
            for (Path p : found) {
                Path copied = Iwads.importInto(p, dir);
                if (!imported.contains(copied)) {
                    imported.add(copied);
                }
            }
            if (imported.isEmpty()) {
                throw new IOException(rejected.isEmpty() ? "沒有找到遊戲主資料檔（IWAD）" : rejected.get(0));
            }
            return imported;
        }, imported -> {
            setBusy(false);
            reloadIwads(imported.get(0));
            List<String> names = new ArrayList<>();
            for (Path p : imported) {
                names.add(Iwads.label(p));
            }
            log.accept("毀滅戰士：已匯入 " + imported);
            status("已匯入 " + imported.size() + " 組遊戲資料：" + String.join("、", names));
            refresh();
        }, err -> {
            setBusy(false);
            status("匯入失敗：" + message(err));
        });
    }

    /** 下載免費 Freedoom 第一部與第二部，完成後自動選用（取消時清掉暫存）。 */
    void downloadFreedoom() {
        if (busy) {
            return;
        }
        Cancel c = beginDownload();
        setBusy(true);
        status("正在下載 Freedoom " + Freedoom.VERSION + "…");
        Path had = selectedIwad();
        background.run(() -> Freedoom.download(installer.home(), iwadDir(), net, progress("正在下載 Freedoom…"), c),
                wads -> {
                    endDownload(c);
                    setBusy(false);
                    if (disposed) {
                        return;
                    }
                    log.accept("毀滅戰士：已下載 " + wads);
                    boolean keep = had != null && !had.getFileName().toString().toLowerCase(Locale.ROOT).startsWith("freedoom");
                    reloadIwads(keep ? had : wads.get(wads.size() - 1));
                    status(keep ? "已下載 Freedoom（目前仍使用你選的遊戲資料，可從選單切換）"
                            : "已下載並選用免費的 Freedoom，按「啟動」就能玩");
                    refresh();
                }, err -> {
                    endDownload(c);
                    setBusy(false);
                    if (isCancelled(err) || c.isCancelled()) {
                        status(CANCELLED_TEXT);
                        return;
                    }
                    status("下載 Freedoom 失敗：" + message(err));
                });
    }

    // ---- 啟動／停止 ----

    void start() {
        if (busy || running != null) {
            return;
        }
        Path iwad = selectedIwad();
        if (iwad == null || !Iwads.isIwad(iwad)) {
            status(NO_IWAD_TEXT);
            return;
        }
        Path exe = installer.executable();
        if (exe == null) {
            if (EngineInstaller.assetFor(installer.platform()) == null) {
                status("GZDoom 目前不支援 " + installer.platform().label);
                return;
            }
            status("第一次啟動，先下載 GZDoom…");
            downloadEngine(true);
            return;
        }
        Path home = installer.home();
        Path saves = Launch.saveDir(home, iwad);
        List<String> cmd = Launch.command(exe, iwad, saves, Launch.config(home), windowedBox.isSelected(),
                muteBox.isSelected());
        boolean muted = muteBox.isSelected();
        boolean windowed = windowedBox.isSelected();
        setBusy(true);
        status("正在啟動《" + Iwads.label(iwad) + "》…");
        Path logFile = dataDir.resolve("logs").resolve("gzdoom.log");
        background.run(() -> {
            java.nio.file.Files.createDirectories(saves);
            Launch.prepareConfig(Launch.config(home), windowed);
            log.accept("毀滅戰士：啟動 " + String.join(" ", cmd));
            return GameProcess.start(launcher, cmd, exe.getParent(), logFile,
                    (proc, code) -> SwingUtilities.invokeLater(() -> onExit(iwad, proc, code)));
        }, proc -> {
            busy = false;
            if (!proc.hasExited()) {
                running = proc;
                runningIwad = iwad;
                status("《" + Iwads.label(iwad) + "》已開在獨立視窗" + (muted ? "（靜音）" : ""));
            }
            refresh();
        }, err -> {
            setBusy(false);
            log.accept("毀滅戰士：啟動失敗：" + message(err));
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
    void onExit(Path iwad, GameProcess p, int code) {
        boolean stopped = p.stopRequested();
        if (running == p) {
            running = null;
            runningIwad = null;
        }
        if (disposed) {
            return;
        }
        log.accept("毀滅戰士：遊戲結束（代碼 " + code + "）");
        status(stopped ? "遊戲已停止" : code == 0 ? "遊戲已結束"
                : "遊戲異常結束（代碼 " + code + "），詳細記錄在 " + dataDir.resolve("logs").resolve("gzdoom.log"));
        refresh();
        upload(true, iwad);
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
            loadSlotInfo();
        }
        refresh();
        updateSlotText();
    }

    String slotLabel(int i) {
        return SlotInfo.label(SLOT_LABELS[i], infos[i], zone, clock.getAsLong());
    }

    String slotSummaryText() {
        return slotSummary.plain();
    }

    private String currentCloudSlot() {
        Path iwad = selectedIwad();
        return iwad == null || !remote.available() ? null : Launch.cloudSlot(iwad);
    }

    private void syncSlotInfo() {
        String slot = currentCloudSlot();
        if (Objects.equals(slot, infoSlot)) {
            updateSlotText();
            return;
        }
        infoSlot = slot;
        infoGen++;
        Arrays.fill(infos, null);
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
        profileBox.repaint();
    }

    private static String nameKey(int i, String slot) {
        return KEY_CLOUD_NAMES + SaveRemote.profileKey(SLOT_KEYS[i]) + "/" + slot;
    }

    private static List<String> cachedNames(String cached, String sha) {
        if (cached == null || cached.isEmpty() || sha == null || sha.isEmpty()) {
            return null;
        }
        String[] parts = cached.split("\t");
        if (parts.length < 2 || !parts[0].equals(sha)) {
            return null;
        }
        List<String> out = new ArrayList<>(Arrays.asList(parts).subList(1, parts.length));
        out.removeIf(String::isEmpty);
        return out.isEmpty() ? null : out;
    }

    private void rememberNames(int i, String slot, String sha, List<String> names) {
        if (settings == null || sha == null || sha.isEmpty() || names == null || names.isEmpty()) {
            return;
        }
        putString(nameKey(i, slot), sha + "\t" + String.join("\t", names));
    }

    /** 背景讀三個存檔槽的摘要（時間、大小、檔數）；沒有檔名快取的槽順便下載一次算檔數，結果記起來。 */
    private void loadSlotInfo() {
        String slot = infoSlot;
        if (slot == null || !remote.available()) {
            return;
        }
        int gen = ++infoGen;
        infoFailed = false;
        String[] cached = new String[SLOT_KEYS.length];
        for (int i = 0; i < cached.length; i++) {
            cached[i] = setting(nameKey(i, slot));
        }
        SaveRemote base = remote;
        background.run(() -> {
            SlotInfo[] out = new SlotInfo[SLOT_KEYS.length];
            String[] shas = new String[SLOT_KEYS.length];
            for (int i = 0; i < out.length; i++) {
                SaveRemote r = base.forProfile(SLOT_KEYS[i]);
                SaveRemote.Meta m = r.info(slot);
                if (m == null) {
                    out[i] = SlotInfo.EMPTY;
                    continue;
                }
                List<String> names = cachedNames(cached[i], m.sha256);
                if (names == null) {
                    byte[] zip = r.download(slot);
                    names = zip == null ? null : SlotInfo.zipNames(zip, Launch::isSaveFile);
                    shas[i] = m.sha256;
                }
                out[i] = SlotInfo.of(m, names);
            }
            return new Object[] {out, shas};
        }, res -> {
            if (disposed || gen != infoGen) {
                return;
            }
            SlotInfo[] out = (SlotInfo[]) res[0];
            String[] shas = (String[]) res[1];
            for (int i = 0; i < out.length; i++) {
                infos[i] = out[i];
                if (shas[i] != null && out[i].names != null) {
                    rememberNames(i, slot, shas[i], out[i].names);
                }
            }
            updateSlotText();
        }, err -> {
            if (disposed || gen != infoGen) {
                return;
            }
            infoFailed = true;
            updateSlotText();
        });
    }

    String syncKey(String slot) {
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
            log.accept("毀滅戰士：記不住雲端同步狀態：" + e.getMessage());
        }
    }

    void upload(boolean auto) {
        upload(auto, selectedIwad());
    }

    /**
     * 上傳 {@code iwad} 的存檔。{@code auto}（遊戲結束時）：沒變就不傳；雲端在上次同步後被別台電腦改過就不覆蓋；
     * 沒開雲端時完全不出聲。
     */
    void upload(boolean auto, Path iwad) {
        if (busy || !remote.available() || iwad == null) {
            if (!auto) {
                status(busy ? "正在處理其他工作…" : !remote.available() ? TIP_CLOUD_OFF : NO_IWAD_TEXT);
            }
            return;
        }
        String slot = Launch.cloudSlot(iwad);
        String key = syncKey(slot);
        SaveRemote r = remote.forProfile(profileName());
        String label = profileLabelText();
        Path saves = Launch.saveDir(installer.home(), iwad);
        String lastLocal = setting(KEY_CLOUD_LOCAL + key);
        String lastRemote = setting(KEY_CLOUD_REMOTE + key);
        int slotIdx = profileBox.getSelectedIndex();
        AtomicReference<SlotInfo> uploaded = new AtomicReference<>();
        if (!auto) {
            status("正在整理存檔…");
        }
        setBusy(true);
        background.run(() -> {
            byte[] zip = SaveBundle.bundle(saves, Launch::isSaveFile);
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
            List<String> names = SlotInfo.zipNames(zip, Launch::isSaveFile);
            rememberNames(slotIdx, slot, m.sha256, names);
            uploaded.set(SlotInfo.of(m, names));
            log.accept("毀滅戰士：已上傳存檔到 " + label + "（" + zip.length + " bytes）");
            return "存檔已上傳到「" + label + "」";
        }, msg -> {
            SlotInfo now = uploaded.get();
            if (now != null && slot.equals(infoSlot) && slotIdx >= 0 && slotIdx < infos.length) {
                infos[slotIdx] = now;
            }
            setBusy(false);
            if (msg != null) {
                status(msg);
            }
            updateSlotText();
        }, err -> {
            setBusy(false);
            status(err instanceof SaveBundle.TooLarge ? err.getMessage() : "雲端同步失敗：" + message(err));
        });
    }

    /** 下載雲端存檔還原到存檔資料夾（會被覆蓋的檔案先備份）。遊戲執行中不能下載。 */
    void pull() {
        Path iwad = selectedIwad();
        if (busy || !remote.available() || running != null || iwad == null) {
            status(running != null ? "請先停止遊戲再下載存檔" : busy ? "正在處理其他工作…"
                    : !remote.available() ? TIP_CLOUD_OFF : NO_IWAD_TEXT);
            return;
        }
        String slot = Launch.cloudSlot(iwad);
        String key = syncKey(slot);
        SaveRemote r = remote.forProfile(profileName());
        String label = profileLabelText();
        int slotIdx = profileBox.getSelectedIndex();
        Path saves = Launch.saveDir(installer.home(), iwad);
        Path backups = dataDir.resolve("save-backups").resolve(Iwads.key(iwad));
        AtomicReference<SlotInfo> pulled = new AtomicReference<>();
        setBusy(true);
        status("正在下載存檔…");
        background.run(() -> {
            SaveRemote.Meta m = r.info(slot);
            byte[] zip = r.download(slot);
            if (zip == null) {
                return "「" + label + "」還沒有《" + Iwads.label(iwad) + "》的存檔";
            }
            List<String> names = SaveBundle.restore(zip, saves, Launch::isSaveFile, backups);
            byte[] now = SaveBundle.bundle(saves, Launch::isSaveFile);
            String sha = SaveBundle.sha256(zip);
            rememberSync(key, now == null ? "" : SaveBundle.sha256(now), sha);
            List<String> zipNames = SlotInfo.zipNames(zip, Launch::isSaveFile);
            rememberNames(slotIdx, slot, sha, zipNames);
            if (m != null) {
                pulled.set(SlotInfo.of(m, zipNames));
            }
            log.accept("毀滅戰士：已從 " + label + " 還原 " + names.size() + " 個存檔");
            return "已從「" + label + "」還原 " + names.size() + " 個存檔";
        }, msg -> {
            SlotInfo now = pulled.get();
            if (now != null && slot.equals(infoSlot) && slotIdx >= 0 && slotIdx < infos.length) {
                infos[slotIdx] = now;
            }
            setBusy(false);
            status(msg);
            updateSlotText();
        }, err -> {
            setBusy(false);
            status("雲端同步失敗：" + message(err));
        });
    }

    /** 外掛停止：取消還在跑的下載、不再更新畫面；遊戲視窗保留（不強制關閉，避免沒存到的進度不見）。 */
    void dispose() {
        disposed = true;
        Cancel c = download;
        if (c != null) {
            c.cancel();
        }
        if (running != null) {
            log.accept("毀滅戰士：外掛停止，遊戲視窗保留執行");
        }
    }
}
