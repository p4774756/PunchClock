package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * DOS 模擬器分頁（#1649）。選資料夾或 ZIP 掛成 C:，列出可執行檔點兩下就跑，或直接開 DOS 命令列。
 *
 * <p>辦公室低調：預設靜音、不跳窗、不搶焦點（只有點畫面才拿鍵盤）；分頁看不到就暫停模擬器，
 * 外掛停止時結束模擬器並放掉整個引擎。
 */
final class DosPanel extends JPanel {

    static final String KEY_SOUND = "sound";
    static final String KEY_SOURCE = "source";
    static final String HINT = "點畫面開始操作　Ctrl+F10 鎖定／釋放滑鼠　Ctrl+F9 結束 DOS";
    static final String IDLE_TEXT = "在遊戲庫選好程式，按「執行」或「DOS 命令列」開始";
    /** #1681 兩頁：遊戲庫頁與遊玩畫面頁。 */
    static final String PAGE_LIBRARY = "library";
    static final String PAGE_PLAY = "play";

    /** 背景工作（外掛裡用核心的 runInBackground，測試裡可以換成同步執行）。 */
    interface Background {
        <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError);
    }

    private final Path dataDir;
    private final PluginSettings settings;
    private final Consumer<String> log;
    private final Background background;

    private final DosScreen screen = new DosScreen();
    private final DefaultListModel<String> programs = new DefaultListModel<>();
    private final JList<String> programList = new JList<>(programs);
    private final JLabel sourceLabel = new JLabel("尚未選擇程式資料夾");
    private final JLabel statusLabel = new JLabel(" ");
    private final JCheckBox soundBox = new JCheckBox("音效");
    private final CandyButton folderButton = new CandyButton("選擇資料夾…", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    private final CandyButton zipButton = new CandyButton("選擇 ZIP…", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    private final CandyButton runButton = new CandyButton("執行", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
    private final CandyButton promptButton = new CandyButton("DOS 命令列", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    private final CandyButton pauseButton = new CandyButton("暫停", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    private final CandyButton stopButton = new CandyButton("結束", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    /** #1661 雲端存檔：只同步跟原始遊戲不同的檔案。 */
    final CandyButton uploadButton = new CandyButton("上傳進度", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton pullButton = new CandyButton("下載進度", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel profileLabel = new JLabel("存檔槽");
    /** #1679 存檔槽固定四格下拉；顯示中文，雲端用純英數代號（見 {@link #SLOT_KEYS}）。 */
    final javax.swing.JComboBox<String> profileBox = new javax.swing.JComboBox<>(SLOT_LABELS);

    // #1681 兩頁切換用的元件
    private final java.awt.CardLayout cardLayout = new java.awt.CardLayout();
    private final JPanel cards = new JPanel(cardLayout);
    private String page = PAGE_LIBRARY;
    final CandyButton backButton = new CandyButton("← 遊戲庫", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton resumeButton = new CandyButton("回到遊戲", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
    final JLabel gameNameLabel = new JLabel(" ");
    final JLabel runningLabel = new JLabel(" ");
    private final JPanel resumeRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
    private final JLabel libStatusLabel = new JLabel(" ");
    final JPanel playBar = new JPanel(new TwoRowLayout());

    static final String KEY_CLOUD_LOCAL = "cloud.local.";
    static final String KEY_CLOUD_REMOTE = "cloud.remote.";
    static final String TIP_CLOUD_OFF = "需要先在「設定 → 連線」啟用雲端連線";

    private final SaveRemote remote;
    /** #1665 私人雲端遊戲庫（平台 dos）。 */
    private final GameRemote games;
    private Path mountSource;
    private DosCloudSaves.Baseline baseline;
    private boolean syncing;
    private boolean played;

    private Path mountDir;
    /** #1664：每個執行中的模擬器對應的掛載連結（路徑含非 ASCII 字元時才有）。 */
    private final Map<EngineLoader.Session, MountPathBridge.Link> links = new IdentityHashMap<>();
    private EngineLoader.Session session;
    private int generation;
    private boolean userPaused;
    private boolean hidden = true;
    private boolean disposed;

    DosPanel(Path dataDir, PluginSettings settings, Consumer<String> log, Background background) {
        this(dataDir, settings, log, background, SaveRemote.NONE);
    }

    DosPanel(Path dataDir, PluginSettings settings, Consumer<String> log, Background background, SaveRemote remote) {
        this(dataDir, settings, log, background, remote, GameRemote.NONE);
    }

    DosPanel(Path dataDir, PluginSettings settings, Consumer<String> log, Background background, SaveRemote remote,
             GameRemote games) {
        super(new BorderLayout());
        this.remote = remote == null ? SaveRemote.NONE : remote;
        this.games = games == null ? GameRemote.NONE : games;
        this.dataDir = dataDir;
        this.settings = settings;
        this.log = log == null ? s -> { } : log;
        this.background = background;
        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        Font font = UiFonts.chinesePlain(13);
        sourceLabel.setFont(font);
        sourceLabel.setForeground(CandyTheme.MUTED);
        statusLabel.setFont(font);
        statusLabel.setForeground(CandyTheme.INK);
        soundBox.setFont(font);
        soundBox.setOpaque(false);
        soundBox.setFocusable(false);
        soundBox.setToolTipText("預設關閉；開機時決定是否啟用音效裝置");
        soundBox.setSelected(settings != null && settings.getBoolean(KEY_SOUND, false));
        soundBox.addActionListener(e -> soundChanged());

        // #1681 兩頁切換：遊戲庫頁（選來源、雲端遊戲庫、可執行檔）↔ 遊玩畫面頁（精簡控制列＋全幅畫面）
        cards.setOpaque(false);
        cards.add(buildLibraryPage(font), PAGE_LIBRARY);
        cards.add(buildPlayPage(font), PAGE_PLAY);
        add(cards, BorderLayout.CENTER);

        folderButton.addActionListener(e -> chooseFolder());
        zipButton.addActionListener(e -> chooseZip());
        runButton.addActionListener(e -> {
            String p = programList.getSelectedValue();
            if (p == null) {
                status("請先在清單選一個程式");
            } else {
                launch(p);
            }
        });
        promptButton.addActionListener(e -> launch(null));
        pauseButton.addActionListener(e -> togglePause());
        stopButton.addActionListener(e -> stopSession(false));
        initProfileField();
        uploadButton.addActionListener(e -> uploadProgress(false));
        pullButton.addActionListener(e -> pullProgress());

        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                setHidden(!isShowing());
                updateButtons();
                if (isShowing() && games.available() && (!libraryLoaded
                        || (!libraryOnline && System.currentTimeMillis() - libraryRefreshedAt > 60_000))) {
                    refreshLibrary();
                }
            }
        });
        updateButtons();
        restoreSource();
    }

    // ---- 版面（#1681）----

    /** 一個有標題的區塊（Win95 風：細框、粗體小標題）。 */
    private static JPanel section(JLabel title, java.awt.Component content) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setOpaque(false);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(CandyTheme.EDGE),
                BorderFactory.createEmptyBorder(6, 8, 8, 8)));
        title.setFont(UiFonts.chineseBold(12));
        title.setForeground(CandyTheme.INK);
        p.add(title, BorderLayout.NORTH);
        p.add(content, BorderLayout.CENTER);
        return p;
    }

    private static JPanel row(int align) {
        JPanel p = new JPanel(new FlowLayout(align, 6, 0));
        p.setOpaque(false);
        return p;
    }

    /** 遊戲庫頁：本機來源、雲端遊戲庫、可執行檔清單；有遊戲在跑時右上角可以「回到遊戲」。 */
    private JPanel buildLibraryPage(Font font) {
        JPanel pageLib = new JPanel(new BorderLayout(0, 8));
        pageLib.setOpaque(false);

        JLabel title = new JLabel("DOS 遊戲庫");
        title.setFont(UiFonts.chineseBold(14));
        title.setForeground(CandyTheme.INK);
        runningLabel.setFont(UiFonts.chinesePlain(12));
        runningLabel.setForeground(CandyTheme.MUTED);
        resumeButton.setToolTipText("切回遊玩畫面（暫停中的遊戲會繼續）");
        resumeButton.addActionListener(e -> resumeGame());
        resumeRow.setOpaque(false);
        resumeRow.add(runningLabel);
        resumeRow.add(resumeButton);
        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.setOpaque(false);
        header.add(title, BorderLayout.WEST);
        header.add(resumeRow, BorderLayout.EAST);
        pageLib.add(header, BorderLayout.NORTH);

        // 本機來源
        JPanel pick = row(FlowLayout.LEFT);
        pick.add(folderButton);
        pick.add(zipButton);
        JPanel local = new JPanel(new BorderLayout(8, 0));
        local.setOpaque(false);
        local.add(pick, BorderLayout.WEST);
        local.add(sourceLabel, BorderLayout.CENTER);
        JPanel sources = new JPanel();
        sources.setOpaque(false);
        sources.setLayout(new javax.swing.BoxLayout(sources, javax.swing.BoxLayout.Y_AXIS));
        JPanel localSection = section(new JLabel("本機來源（掛成 C:）"), local);
        sources.add(localSection);
        JPanel cloud = buildLibraryRow();
        sources.add(javax.swing.Box.createVerticalStrut(8));
        sources.add(cloud);
        for (javax.swing.JComponent c : new javax.swing.JComponent[] {localSection, cloud}) {
            c.setAlignmentX(LEFT_ALIGNMENT);
        }

        // 可執行檔清單
        programList.setFont(UiFonts.latinPlain(13));
        programList.setForeground(CandyTheme.INK);
        programList.setBackground(CandyTheme.FIELD);
        programList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        programList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && programList.getSelectedValue() != null) {
                    launch(programList.getSelectedValue());
                }
            }
        });
        JScrollPane listScroll = new JScrollPane(programList);
        listScroll.setPreferredSize(new Dimension(240, 120));
        JLabel listHint = new JLabel("點兩下直接執行");
        listHint.setFont(UiFonts.chinesePlain(12));
        listHint.setForeground(CandyTheme.MUTED);
        JPanel runRow = row(FlowLayout.RIGHT);
        runRow.add(runButton);
        runRow.add(promptButton);
        JPanel listFoot = new JPanel(new BorderLayout(6, 0));
        listFoot.setOpaque(false);
        listFoot.add(listHint, BorderLayout.WEST);
        listFoot.add(runRow, BorderLayout.EAST);
        JPanel listBody = new JPanel(new BorderLayout(0, 6));
        listBody.setOpaque(false);
        listBody.add(listScroll, BorderLayout.CENTER);
        listBody.add(listFoot, BorderLayout.SOUTH);

        JPanel body = new JPanel(new BorderLayout(0, 8));
        body.setOpaque(false);
        body.add(sources, BorderLayout.NORTH);
        body.add(section(new JLabel("可執行檔（.exe／.com／.bat）"), listBody), BorderLayout.CENTER);
        pageLib.add(body, BorderLayout.CENTER);

        libStatusLabel.setFont(font);
        libStatusLabel.setForeground(CandyTheme.INK);
        pageLib.add(libStatusLabel, BorderLayout.SOUTH);
        return pageLib;
    }

    /** 遊玩畫面頁：上面一條精簡控制列（窄視窗自動折成兩列），中間全幅 DOS 畫面，下面一行狀態與快捷鍵。 */
    private JPanel buildPlayPage(Font font) {
        JPanel play = new JPanel(new BorderLayout(0, 6));
        play.setOpaque(false);

        backButton.setToolTipText("回到遊戲庫（遊戲會先暫停，按「回到遊戲」繼續）");
        backButton.addActionListener(e -> backToLibrary());
        gameNameLabel.setFont(UiFonts.chineseBold(13));
        gameNameLabel.setForeground(CandyTheme.INK);
        JPanel left = new JPanel(new BorderLayout(8, 0));
        left.setOpaque(false);
        left.add(backButton, BorderLayout.WEST);
        left.add(gameNameLabel, BorderLayout.CENTER);

        uploadButton.setFont(UiFonts.chinesePlain(12));
        pullButton.setFont(UiFonts.chinesePlain(12));
        profileLabel.setForeground(CandyTheme.MUTED);
        JPanel right = row(FlowLayout.RIGHT);
        right.add(profileLabel);
        right.add(profileBox);
        right.add(uploadButton);
        right.add(pullButton);
        right.add(soundBox);
        right.add(pauseButton);
        right.add(stopButton);
        playBar.setOpaque(false);
        playBar.add(left);
        playBar.add(right);
        play.add(playBar, BorderLayout.NORTH);

        screen.setPlaceholder(IDLE_TEXT);
        screen.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        play.add(screen, BorderLayout.CENTER);

        JLabel hint = new JLabel(HINT);
        hint.setFont(UiFonts.chinesePlain(12));
        hint.setForeground(CandyTheme.MUTED);
        JPanel bottom = new JPanel(new BorderLayout(6, 0));
        bottom.setOpaque(false);
        bottom.add(statusLabel, BorderLayout.CENTER);
        bottom.add(hint, BorderLayout.EAST);
        play.add(bottom, BorderLayout.SOUTH);
        return play;
    }

    /**
     * 遊玩頁控制列（#1681）：左邊（← 遊戲庫、遊戲名稱）右邊（存檔槽…結束）。放得下就一列；
     * 太窄就折成兩列（右邊那組靠右放第二列），不截字、不溢出。
     */
    static final class TwoRowLayout implements java.awt.LayoutManager {
        static final int GAP = 12;
        static final int ROW_GAP = 4;

        @Override
        public void addLayoutComponent(String name, java.awt.Component comp) {
        }

        @Override
        public void removeLayoutComponent(java.awt.Component comp) {
        }

        private static int available(java.awt.Container parent) {
            // 用外層（遊玩頁）的寬度判斷：外層剛被拉窄時，控制列自己還是舊寬度
            java.awt.Container host = parent.getParent();
            int w = parent.getWidth();
            if (host != null && host.getWidth() > 0) {
                java.awt.Insets hi = host.getInsets();
                w = host.getWidth() - hi.left - hi.right;
            }
            java.awt.Insets in = parent.getInsets();
            return w <= 0 ? Integer.MAX_VALUE : w - in.left - in.right;
        }

        static boolean twoRows(java.awt.Container parent) {
            if (parent.getComponentCount() < 2) {
                return false;
            }
            Dimension l = parent.getComponent(0).getPreferredSize();
            Dimension r = parent.getComponent(1).getPreferredSize();
            return l.width + GAP + r.width > available(parent);
        }

        @Override
        public Dimension preferredLayoutSize(java.awt.Container parent) {
            java.awt.Insets in = parent.getInsets();
            if (parent.getComponentCount() < 2) {
                return new Dimension(in.left + in.right, in.top + in.bottom);
            }
            Dimension l = parent.getComponent(0).getPreferredSize();
            Dimension r = parent.getComponent(1).getPreferredSize();
            if (twoRows(parent)) {
                return new Dimension(Math.max(l.width, r.width) + in.left + in.right,
                        l.height + ROW_GAP + r.height + in.top + in.bottom);
            }
            return new Dimension(l.width + GAP + r.width + in.left + in.right,
                    Math.max(l.height, r.height) + in.top + in.bottom);
        }

        @Override
        public Dimension minimumLayoutSize(java.awt.Container parent) {
            return preferredLayoutSize(parent);
        }

        @Override
        public void layoutContainer(java.awt.Container parent) {
            if (parent.getComponentCount() < 2) {
                return;
            }
            java.awt.Insets in = parent.getInsets();
            int w = parent.getWidth() - in.left - in.right;
            java.awt.Component left = parent.getComponent(0);
            java.awt.Component right = parent.getComponent(1);
            Dimension l = left.getPreferredSize();
            Dimension r = right.getPreferredSize();
            if (l.width + GAP + r.width > w) {
                left.setBounds(in.left, in.top, w, l.height);
                int rw = Math.min(r.width, w);
                right.setBounds(in.left + w - rw, in.top + l.height + ROW_GAP, rw, r.height);
            } else {
                int h = Math.max(l.height, r.height);
                left.setBounds(in.left, in.top + (h - l.height) / 2, w - r.width - GAP, l.height);
                right.setBounds(in.left + w - r.width, in.top + (h - r.height) / 2, r.width, r.height);
            }
        }
    }

    String currentPage() {
        return page;
    }

    void showPage(String name) {
        if (!name.equals(page)) {
            page = name;
            cardLayout.show(cards, name);
            revalidate();
            repaint();
        }
        applyPause();
        updateButtons();
    }

    /** 「← 遊戲庫」：切回遊戲庫頁，執行中的遊戲先暫停（按「回到遊戲」繼續）。 */
    void backToLibrary() {
        showPage(PAGE_LIBRARY);
        if (session != null) {
            status("遊戲已暫停，按「回到遊戲」繼續");
        }
    }

    /** 「回到遊戲」：切回遊玩畫面頁（使用者點的，才把鍵盤給畫面）。 */
    void resumeGame() {
        if (session == null) {
            return;
        }
        showPage(PAGE_PLAY);
        status(userPaused ? "已暫停" : "繼續執行");
        if (isShowing()) {
            screen.requestFocusInWindow();
        }
    }

    // ---- 掛載 ----

    private void restoreSource() {
        String last = settings == null ? null : settings.getString(KEY_SOURCE, null);
        if (last == null || last.isEmpty()) {
            return;
        }
        Path p = Paths.get(last);
        if (Files.isDirectory(p)) {
            mountFolder(p, false);
        } else if (Files.isRegularFile(p)) {
            mountZip(p, false);
        }
    }

    private void chooseFolder() {
        JFileChooser fc = chooser();
        fc.setDialogTitle("選擇程式資料夾（掛成 C:）");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && fc.getSelectedFile() != null) {
            mountFolder(fc.getSelectedFile().toPath(), true);
        }
    }

    private void chooseZip() {
        JFileChooser fc = chooser();
        fc.setDialogTitle("選擇 ZIP（解壓後掛成 C:）");
        fc.setFileSelectionMode(JFileChooser.FILES_ONLY);
        fc.setFileFilter(new FileNameExtensionFilter("ZIP 壓縮檔", "zip"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && fc.getSelectedFile() != null) {
            mountZip(fc.getSelectedFile().toPath(), true);
        }
    }

    private JFileChooser chooser() {
        JFileChooser fc = new JFileChooser();
        String last = settings == null ? null : settings.getString(KEY_SOURCE, null);
        if (last != null && !last.isEmpty()) {
            File f = new File(last);
            fc.setCurrentDirectory(f.isDirectory() ? f : f.getParentFile());
        }
        return fc;
    }

    /** 掛上資料夾並列出可執行檔（背景掃描）。 */
    void mountFolder(Path dir, boolean remember) {
        status("正在列出程式…");
        Path baselineFile = DosCloudSaves.baselineFile(dataDir, dir);
        background.run(() -> new Object[] {GameFiles.scanExecutables(dir), baselineQuietly(() ->
                DosCloudSaves.folderBaseline(dir, baselineFile))}, r -> {
            @SuppressWarnings("unchecked")
            List<String> list = (List<String>) r[0];
            setMount(dir, dir.toString(), list, dir, (DosCloudSaves.Baseline) r[1]);
            if (remember) {
                remember(dir);
            }
        }, err -> status("讀不到資料夾：" + message(err)));
    }

    /** 把 ZIP 解到外掛資料夾再掛上；同一個 ZIP 解過就沿用（存檔也留在那裡）。 */
    void mountZip(Path zip, boolean remember) {
        status("正在解壓 " + zip.getFileName() + "…");
        background.run(() -> {
            Path dir = GameFiles.extractZip(zip, dataDir.resolve("zip-cache"));
            return new Object[] {dir, GameFiles.scanExecutables(dir),
                    baselineQuietly(() -> DosCloudSaves.fromZip(zip, dir))};
        }, r -> {
            @SuppressWarnings("unchecked")
            List<String> list = (List<String>) r[1];
            setMount((Path) r[0], zip.getFileName() + "（已解壓）", list, zip, (DosCloudSaves.Baseline) r[2]);
            if (remember) {
                remember(zip);
            }
        }, err -> status("ZIP 解壓失敗：" + message(err)));
    }

    private DosCloudSaves.Baseline baselineQuietly(Callable<DosCloudSaves.Baseline> work) {
        try {
            return work.call();
        } catch (Exception e) {
            log.accept("DOS 模擬器：無法建立雲端存檔基準（只影響雲端同步）：" + message(e));
            return null;
        }
    }

    private void setMount(Path dir, String label, List<String> list, Path source, DosCloudSaves.Baseline base) {
        mountDir = dir;
        mountSource = source;
        baseline = base;
        sourceLabel.setText("C: = " + label);
        sourceLabel.setToolTipText(dir.toString());
        programs.clear();
        for (String s : list) {
            programs.addElement(s);
        }
        if (!programs.isEmpty()) {
            programList.setSelectedIndex(0);
        }
        status(list.isEmpty() ? "這個資料夾沒有 .exe／.com／.bat，可以開 DOS 命令列自行操作"
                : "找到 " + list.size() + " 個程式");
        updateButtons();
    }

    private void remember(Path source) {
        if (settings == null) {
            return;
        }
        try {
            settings.putString(KEY_SOURCE, source.toAbsolutePath().toString());
        } catch (IOException e) {
            log.accept("DOS 模擬器：無法儲存設定：" + e.getMessage());
        }
    }

    // ---- 開機與生命週期 ----

    /** 執行 {@code program}（DOS 路徑）；{@code null} 表示只開到 C:\> 命令列。 */
    void launch(String program) {
        if (disposed) {
            return;
        }
        if (mountDir == null) {
            status("請先選擇程式資料夾或 ZIP");
            return;
        }
        final Path realDir = mountDir;
        final boolean sound = soundBox.isSelected();
        final EngineLoader.Session old = detachSession();
        final int gen = ++generation;
        played = true;
        final Path confFile = dataDir.resolve("dosbox.conf");
        userPaused = false;
        status(program == null ? "正在開啟 DOS 命令列…" : "正在啟動 " + program + "…");
        gameNameLabel.setText(program == null ? "DOS 命令列" : program);
        gameNameLabel.setToolTipText(sourceLabel.getText());
        showPage(PAGE_PLAY);
        background.run(() -> {
            closeSession(old);
            Files.createDirectories(dataDir);
            // #1664：路徑含中文等非 ASCII 字元時，改掛純 ASCII 的連結（連結只是別名，存檔仍寫回原資料夾）
            MountPathBridge.Link link = MountPathBridge.prepare(dataDir, realDir);
            try {
                String conf = DosConfig.build(link.mountPath(), program, sound);
                Files.write(confFile, conf.getBytes(StandardCharsets.UTF_8));
                EngineLoader.Session opened = EngineLoader.open();
                synchronized (links) {
                    links.put(opened, link);
                }
                return opened;
            } catch (IOException | RuntimeException e) {
                link.close();
                throw e;
            }
        }, s -> begin(gen, s, confFile, program), err -> {
            if (gen == generation) {
                status("無法啟動模擬器：" + message(err));
                log.accept("DOS 模擬器啟動失敗：" + err);
                updateButtons();
            }
        });
    }

    private void begin(int gen, EngineLoader.Session s, Path confFile, String program) {
        if (gen != generation || disposed) {
            background.run(() -> {
                closeSession(s);
                return Boolean.TRUE;
            }, null, null);
            return;
        }
        session = s;
        screen.setEngine(s.engine);
        s.engine.setMuted(!soundBox.isSelected());
        s.engine.setPaused(hidden || userPaused || PAGE_LIBRARY.equals(page));
        s.engine.start(new String[] {"-applet", "-conf", confFile.toAbsolutePath().toString()}, display(s));
        status(program == null ? "DOS 命令列執行中" : "DOS 執行中（已啟動 " + program + "）");
        updateButtons();
        if (isShowing()) {
            screen.requestFocusInWindow();
        }
    }

    private DosEngine.Display display(EngineLoader.Session s) {
        return new DosEngine.Display() {
            @Override
            public void frameReady() {
                screen.repaint();
            }

            @Override
            public void screenResized(int width, int height) {
                screen.repaint();
            }

            @Override
            public void cursorVisible(boolean visible) {
                screen.setGameCursorVisible(visible);
            }

            @Override
            public void mouseLocked(boolean locked) {
                screen.setLocked(locked);
            }

            @Override
            public void ended(Throwable error) {
                SwingUtilities.invokeLater(() -> onEnded(s, error));
            }
        };
    }

    private void onEnded(EngineLoader.Session s, Throwable error) {
        if (session != s) {
            return;
        }
        session = null;
        screen.setEngine(null);
        screen.setPlaceholder(error == null ? "DOS 已結束\n點「執行」或「DOS 命令列」重新開始" : "模擬器停止了");
        status(error == null ? "DOS 已結束" : "模擬器停止：" + message(error));
        showPage(PAGE_LIBRARY);
        if (error != null) {
            log.accept("DOS 模擬器停止：" + error);
        }
        background.run(() -> {
            closeSession(s);
            return Boolean.TRUE;
        }, done -> autoUpload(), null);
        updateButtons();
    }

    private EngineLoader.Session detachSession() {
        EngineLoader.Session s = session;
        session = null;
        screen.setEngine(null);
        return s;
    }

    /** 結束模擬器。{@code wait} 為 true 時在這個執行緒等它收尾（外掛停止時用）。 */
    void stopSession(boolean wait) {
        generation++;
        EngineLoader.Session s = detachSession();
        userPaused = false;
        screen.setPlaceholder(disposed ? "" : IDLE_TEXT);
        if (s != null) {
            if (wait) {
                closeSession(s);
            } else {
                background.run(() -> {
                    closeSession(s);
                    return Boolean.TRUE;
                }, done -> autoUpload(), null);
            }
            status("DOS 已結束");
        }
        showPage(PAGE_LIBRARY);
    }

    /** 關掉模擬器後，順便移除它用的掛載連結（只刪連結，不動原資料夾）。 */
    private void closeSession(EngineLoader.Session s) {
        if (s == null) {
            return;
        }
        try {
            shutdown(s);
        } finally {
            MountPathBridge.Link link;
            synchronized (links) {
                link = links.remove(s);
            }
            if (link != null) {
                link.close();
            }
        }
    }

    static void shutdown(EngineLoader.Session s) {
        if (s == null) {
            return;
        }
        try {
            s.engine.stop(3000);
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
                // 關不掉也沒關係，類別載入器會被回收
            }
        }
    }

    /** 外掛停止或 App 關閉。 */
    void dispose() {
        disposed = true;
        stopSession(true);
    }

    private void setHidden(boolean h) {
        hidden = h;
        applyPause();
        if (h && session != null) {
            status("分頁不在前景，已暫停");
        } else if (!h && session != null && !userPaused) {
            status("繼續執行");
        }
    }

    private void togglePause() {
        if (session == null) {
            return;
        }
        userPaused = !userPaused;
        applyPause();
        status(userPaused ? "已暫停" : "繼續執行");
        updateButtons();
    }

    private void applyPause() {
        EngineLoader.Session s = session;
        if (s != null) {
            s.engine.setPaused(hidden || userPaused || PAGE_LIBRARY.equals(page));
        }
    }

    private void soundChanged() {
        boolean on = soundBox.isSelected();
        if (settings != null) {
            try {
                settings.putBoolean(KEY_SOUND, on);
            } catch (IOException e) {
                log.accept("DOS 模擬器：無法儲存設定：" + e.getMessage());
            }
        }
        EngineLoader.Session s = session;
        if (s != null) {
            s.engine.setMuted(!on);
            status(on ? "音效已開啟（若開機時是靜音，下次執行才會有聲音）" : "已靜音");
        }
    }

    private void updateButtons() {
        boolean running = session != null;
        boolean mounted = mountDir != null;
        boolean cloud = remote.available();
        boolean canSync = cloud && mounted && baseline != null && !syncing && !disposed;
        uploadButton.setEnabled(canSync);
        pullButton.setEnabled(canSync && !running);
        profileBox.setEnabled(cloud && !syncing && !disposed);
        resumeRow.setVisible(running);
        runningLabel.setText(running ? "暫停中：" + gameNameLabel.getText() : " ");
        uploadButton.setToolTipText(cloud ? "只上傳跟原始遊戲不同的檔案（存檔、設定），上限 5 MB" : TIP_CLOUD_OFF);
        pullButton.setToolTipText(cloud ? "從雲端下載進度到目前掛載的資料夾（會被覆蓋的檔案先備份；執行中不能下載）"
                : TIP_CLOUD_OFF);
        runButton.setEnabled(mounted);
        promptButton.setEnabled(mounted);
        pauseButton.setEnabled(running);
        pauseButton.setText(userPaused ? "繼續" : "暫停");
        stopButton.setEnabled(running);
        updateLibraryButtons();
    }

    // ---- 雲端存檔（#1661）----

    // ---- 存檔槽（#1661）：同事各用各的槽，兩台電腦輸入同一個槽就能接著玩 ----

    static final String KEY_PROFILE = "cloud.profile";
    static final String TIP_PROFILE = "選一個存檔槽：同事各選不同的槽就不會互相覆蓋；在另一台電腦選同一個槽就能接著玩";
    static final String[] SLOT_LABELS = {"存檔一", "存檔二", "存檔三", "存檔四"};
    /**
     * #1679 每格對應的雲端代號（純英數）。「存檔一」沿用舊版預設槽 default，原本存在雲端的進度不會不見；
     * 其他格用 slot-2～slot-4。
     */
    static final String[] SLOT_KEYS = {SaveRemote.DEFAULT_PROFILE, "slot-2", "slot-3", "slot-4"};

    /** 設定裡存的值 → 下拉第幾格；舊版自填的名稱（不是這四格）一律回到「存檔一」。 */
    static int slotIndex(String saved) {
        if (saved != null) {
            String t = saved.trim();
            for (int i = 0; i < SLOT_KEYS.length; i++) {
                if (SLOT_KEYS[i].equals(t) || SLOT_LABELS[i].equals(t)) {
                    return i;
                }
            }
            if ("slot-1".equals(t)) {
                return 0;
            }
        }
        return 0;
    }

    /** 目前存檔槽的雲端代號。 */
    String profileName() {
        int i = profileBox.getSelectedIndex();
        return SLOT_KEYS[i < 0 || i >= SLOT_KEYS.length ? 0 : i];
    }

    String profileLabelText() {
        int i = profileBox.getSelectedIndex();
        return SLOT_LABELS[i < 0 || i >= SLOT_LABELS.length ? 0 : i];
    }

    /** 本機同步紀錄的鍵：預設槽沿用舊格式，其他槽加上槽代號。 */
    String syncKey(String slot) {
        String pk = SaveRemote.profileKey(profileName());
        return SaveRemote.DEFAULT_PROFILE.equals(pk) ? slot : pk + "/" + slot;
    }

    private String savedProfile;

    private void initProfileField() {
        profileBox.setFont(UiFonts.chinesePlain(12));
        profileBox.setFocusable(false); // 切換存檔槽不搶走遊戲畫面的鍵盤
        profileBox.setPrototypeDisplayValue("存檔一");
        profileBox.setToolTipText(TIP_PROFILE);
        profileLabel.setFont(UiFonts.chinesePlain(12));
        profileLabel.setToolTipText(TIP_PROFILE);
        profileLabel.setLabelFor(profileBox);
        String saved = settings == null ? "" : settings.getString(KEY_PROFILE, "");
        profileBox.setSelectedIndex(slotIndex(saved));
        savedProfile = profileName();
        profileBox.addActionListener(e -> profileChanged());
    }

    /** 存檔槽改了：記住並在狀態列說明，不跳窗。 */
    void profileChanged() {
        String name = profileName();
        if (name.equals(savedProfile)) {
            return;
        }
        savedProfile = name;
        if (settings != null) {
            try {
                settings.putString(KEY_PROFILE, name);
            } catch (IOException e) {
                log.accept("記不住存檔槽：" + e.getMessage());
            }
        }
        status("存檔槽：" + profileLabelText());
        onProfileChanged();
    }

    private void onProfileChanged() {
        updateButtons();
    }

    private void autoUpload() {
        if (played && !disposed) {
            played = false;
            uploadProgress(true);
        }
    }

    private String setting(String key) {
        return settings == null ? "" : settings.getString(key, "");
    }

    private void rememberSync(String slot, String localSha, String remoteSha) {
        if (settings == null) {
            return;
        }
        try {
            java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
            m.put(KEY_CLOUD_LOCAL + slot, localSha == null ? "" : localSha);
            m.put(KEY_CLOUD_REMOTE + slot, remoteSha == null ? "" : remoteSha);
            settings.putAll(m);
        } catch (IOException e) {
            log.accept("DOS 模擬器：記不住雲端同步狀態：" + e.getMessage());
        }
    }

    private void runCloud(Callable<String> work) {
        syncing = true;
        updateButtons();
        background.run(work, msg -> {
            syncing = false;
            if (msg != null) {
                status(msg);
            }
            updateButtons();
        }, err -> {
            syncing = false;
            status(err instanceof DosCloudSaves.TooLarge ? err.getMessage() : "雲端同步失敗：" + message(err));
            updateButtons();
        });
    }

    /**
     * 上傳跟原始遊戲不同的檔案。{@code auto}（模擬器結束時）：沒變就不傳；雲端在上次同步後被別台電腦改過就不覆蓋；
     * 沒開雲端時完全不出聲。
     */
    void uploadProgress(boolean auto) {
        String slot = DosCloudSaves.slotFor(mountSource);
        String key = syncKey(slot);
        SaveRemote r = remote.forProfile(profileName());
        Path dir = mountDir;
        DosCloudSaves.Baseline base = baseline;
        if (slot == null || dir == null || base == null || syncing || !remote.available()) {
            if (!auto) {
                status(dir == null ? "請先選擇程式資料夾或 ZIP" : syncing ? "正在同步雲端進度…"
                        : !remote.available() ? TIP_CLOUD_OFF : "這個資料夾無法比對變更，不能上傳");
            }
            return;
        }
        if (!auto) {
            status("正在整理變更的檔案…");
        }
        String lastLocal = setting(KEY_CLOUD_LOCAL + key);
        String lastRemote = setting(KEY_CLOUD_REMOTE + key);
        runCloud(() -> {
            byte[] zip = DosCloudSaves.bundle(dir, base);
            if (zip == null) {
                return auto ? null : "沒有新的進度需要上傳";
            }
            String localSha = DosCloudSaves.sha256(zip);
            if (auto) {
                if (localSha.equals(lastLocal)) {
                    return null;
                }
                SaveRemote.Meta cloud = r.info(slot);
                if (cloud != null && !cloud.sha256.equals(lastRemote) && !cloud.sha256.equals(localSha)) {
                    return "雲端有其他電腦的進度，未自動上傳（可手動按「上傳進度」或「下載進度」）";
                }
            }
            SaveRemote.Meta m = r.upload(slot, zip);
            rememberSync(key, localSha, m.sha256);
            log.accept("DOS 模擬器：已上傳雲端進度 " + slot + "（" + zip.length + " bytes）");
            return "進度已上傳到雲端";
        });
    }

    /** 下載雲端進度解到目前掛載的資料夾（會被覆蓋的檔案先備份）。執行中不能下載。 */
    void pullProgress() {
        String slot = DosCloudSaves.slotFor(mountSource);
        String key = syncKey(slot);
        SaveRemote r = remote.forProfile(profileName());
        Path dir = mountDir;
        DosCloudSaves.Baseline base = baseline;
        if (slot == null || dir == null || syncing || session != null || !remote.available()) {
            status(dir == null ? "請先選擇程式資料夾或 ZIP" : syncing ? "正在同步雲端進度…"
                    : session != null ? "請先結束 DOS 再下載進度" : TIP_CLOUD_OFF);
            return;
        }
        status("正在下載進度…");
        Path backups = dataDir.resolve(DosCloudSaves.BACKUP_DIR).resolve(slot);
        runCloud(() -> {
            byte[] zip = r.download(slot);
            if (zip == null) {
                return "雲端還沒有這個遊戲的進度";
            }
            List<String> names = DosCloudSaves.restore(zip, dir, backups);
            String localSha = "";
            if (base != null) {
                try {
                    byte[] now = DosCloudSaves.bundle(dir, base);
                    localSha = now == null ? "" : DosCloudSaves.sha256(now);
                } catch (IOException ignored) {
                    // 只影響下次是否自動上傳
                }
            }
            rememberSync(key, localSha, DosCloudSaves.sha256(zip));
            log.accept("DOS 模擬器：已從雲端還原進度 " + slot + "（" + names.size() + " 個檔案）");
            return "已從雲端還原 " + names.size() + " 個檔案（原本的檔案已備份）";
        });
    }

    boolean syncing() {
        return syncing;
    }

    // ---- 私人雲端遊戲庫（#1665）----

    static final String TIP_LIBRARY = "傳一次遊戲（資料夾或 ZIP）到自己的伺服器，每台電腦直接從雲端開啟（下載過的會留在本機，沒更新就不重抓）";
    static final String LIBRARY_OFFLINE = "雲端連不上，只列出本機已下載的遊戲";
    static final long DELETE_ARM_MS = 4000;

    final JLabel libraryLabel = new JLabel("雲端遊戲庫");
    final javax.swing.JComboBox<GameRemote.Game> gameBox = new javax.swing.JComboBox<>();
    final CandyButton cloudOpenButton = new CandyButton("從雲端開啟", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton cloudUploadButton = new CandyButton("上傳目前遊戲", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton cloudDeleteButton = new CandyButton("刪除", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel libraryStatus = new JLabel(" ");
    private JPanel libraryRow;
    private boolean libraryLoaded;
    private boolean libraryBusy;
    private boolean libraryOnline;
    private String deleteArmedId;
    private long deleteArmedAt;
    private volatile int lastPercent = -1;
    private long libraryRefreshedAt;

    private JPanel buildLibraryRow() {
        Font small = UiFonts.chinesePlain(12);
        libraryLabel.setFont(UiFonts.chineseBold(12));
        libraryLabel.setToolTipText(TIP_LIBRARY);
        gameBox.setFont(small);
        gameBox.setFocusable(false);
        gameBox.setPrototypeDisplayValue(new GameRemote.Game("x", "仙劍奇俠傳 98 柔情版 (DOS)", "zip", 0, "", 0));
        gameBox.setToolTipText(TIP_LIBRARY);
        gameBox.addActionListener(e -> {
            deleteArmedId = null;
            cloudDeleteButton.setText("刪除");
            updateLibraryButtons();
        });
        for (CandyButton b : new CandyButton[] {cloudOpenButton, cloudUploadButton, cloudDeleteButton}) {
            b.setFont(small);
        }
        cloudOpenButton.setToolTipText("下載（本機已有最新版就直接開）並掛成 C:");
        cloudUploadButton.setToolTipText("把目前掛載的資料夾或 ZIP 上傳到雲端遊戲庫（資料夾會自動打包，略過系統雜檔；單款上限 50 MB）");
        cloudDeleteButton.setToolTipText("從雲端遊戲庫刪除（再按一次確認）");
        libraryStatus.setFont(small);
        libraryStatus.setForeground(CandyTheme.MUTED);
        cloudOpenButton.addActionListener(e -> openFromCloud());
        cloudUploadButton.addActionListener(e -> uploadCurrentGame());
        cloudDeleteButton.addActionListener(e -> deleteSelected());
        JPanel actions = row(FlowLayout.RIGHT);
        actions.add(cloudOpenButton);
        actions.add(cloudUploadButton);
        actions.add(cloudDeleteButton);
        JPanel line = new JPanel(new BorderLayout(6, 0));
        line.setOpaque(false);
        line.add(gameBox, BorderLayout.CENTER);
        line.add(actions, BorderLayout.EAST);
        JPanel content = new JPanel(new BorderLayout(0, 4));
        content.setOpaque(false);
        content.add(line, BorderLayout.NORTH);
        content.add(libraryStatus, BorderLayout.SOUTH);
        libraryRow = section(libraryLabel, content);
        libraryRow.setVisible(games.available());
        return libraryRow;
    }

    /** 重新抓雲端清單（背景）；連不上時改列本機快取，只在小字狀態說明，不跳窗。 */
    void refreshLibrary() {
        if (disposed || libraryBusy || !games.available()) {
            updateLibraryButtons();
            return;
        }
        libraryLoaded = true;
        libraryRefreshedAt = System.currentTimeMillis();
        libraryBusy = true;
        libraryStatus("正在讀取雲端遊戲庫…");
        updateLibraryButtons();
        String keep = selectedGame() == null ? null : selectedGame().id;
        Path dir = dataDir;
        background.run(() -> {
            try {
                return new Object[] {Boolean.TRUE, games.list()};
            } catch (IOException e) {
                log.accept("DOS 模擬器：雲端遊戲庫連不上（改列本機快取）：" + message(e));
                return new Object[] {Boolean.FALSE, DosCloudGames.cachedGames(dir)};
            }
        }, r -> {
            libraryBusy = false;
            libraryOnline = (Boolean) r[0];
            @SuppressWarnings("unchecked")
            List<GameRemote.Game> list = (List<GameRemote.Game>) r[1];
            fillGames(list, keep);
            libraryStatus(libraryOnline ? (list.isEmpty() ? "雲端還沒有遊戲，可以先上傳目前的遊戲" : list.size() + " 款遊戲")
                    : LIBRARY_OFFLINE);
            updateLibraryButtons();
        }, err -> {
            libraryBusy = false;
            libraryOnline = false;
            libraryStatus(LIBRARY_OFFLINE);
            updateLibraryButtons();
        });
    }

    private void fillGames(List<GameRemote.Game> list, String keepId) {
        gameBox.removeAllItems();
        int select = list.isEmpty() ? -1 : 0;
        for (int i = 0; i < list.size(); i++) {
            gameBox.addItem(list.get(i));
            if (list.get(i).id.equals(keepId)) {
                select = i;
            }
        }
        if (select >= 0) {
            gameBox.setSelectedIndex(select);
        }
    }

    GameRemote.Game selectedGame() {
        Object o = gameBox.getSelectedItem();
        return o instanceof GameRemote.Game ? (GameRemote.Game) o : null;
    }

    /** 開啟選取的雲端遊戲：本機快取的 sha256 跟雲端一樣就直接掛載，否則背景串流下載後掛載。 */
    void openFromCloud() {
        GameRemote.Game g = selectedGame();
        if (g == null || libraryBusy || disposed) {
            return;
        }
        libraryBusy = true;
        lastPercent = -1;
        libraryStatus(libraryOnline ? "正在檢查 " + g.name + "…" : "正在開啟本機快取的 " + g.name + "…");
        updateLibraryButtons();
        Path dir = dataDir;
        boolean online = libraryOnline;
        background.run(() -> {
            if (!online) {
                Path cache = DosCloudGames.cacheFile(dir, g.id);
                if (!Files.isRegularFile(cache)) {
                    throw new IOException("本機沒有這款遊戲的快取");
                }
                return new DosCloudGames.Local(cache, false);
            }
            return DosCloudGames.ensureLocal(games, g, dir, (done, total) -> progress("正在下載 " + g.name, done, total));
        }, local -> {
            libraryBusy = false;
            libraryStatus(local.downloaded ? "已下載 " + g.name : "本機已是最新版，直接開啟 " + g.name);
            log.accept("DOS 模擬器：從雲端遊戲庫開啟 " + g.id + (local.downloaded ? "（已下載）" : "（快取命中）"));
            updateLibraryButtons();
            mountZip(local.file, true);
        }, err -> {
            libraryBusy = false;
            libraryStatus("開啟失敗：" + message(err));
            updateLibraryButtons();
        });
    }

    /** 目前掛載的本機來源（資料夾或 ZIP）才能上傳；沒掛載回傳 null。 */
    Path currentUploadSource() {
        Path src = mountSource;
        if (src == null || (!Files.isDirectory(src) && !isZipName(src))) {
            return null;
        }
        return src;
    }

    private static boolean isZipName(Path p) {
        return p.getFileName() != null && p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip");
    }

    /** 資料夾上傳時的預設遊戲名稱：取資料夾名稱（根目錄之類沒有名稱就叫「遊戲」）。 */
    static String folderGameName(Path dir) {
        Path n = dir.toAbsolutePath().normalize().getFileName();
        String s = n == null ? "" : n.toString().trim();
        return s.isEmpty() ? "遊戲" : s;
    }

    /**
     * 把目前掛載的遊戲上傳到雲端遊戲庫（背景）：ZIP 直接串流上傳；資料夾先在背景打包成暫存 ZIP
     * （略過系統雜檔、同樣的 50 MB 上限），上傳完成或失敗後都會清掉暫存檔。按鈕停用防連點、小字顯示進度。
     */
    void uploadCurrentGame() {
        Path src = currentUploadSource();
        if (src == null || libraryBusy || disposed || !games.available()) {
            libraryStatus(src != null ? libraryStatus.getText() : mountSource != null && !disposed
                    ? "找不到 " + folderGameName(mountSource) + "，請重新選擇" : "請先選擇程式資料夾或 ZIP");
            return;
        }
        boolean folder = Files.isDirectory(src);
        String cached = folder ? null : DosCloudGames.cachedId(dataDir, src);
        String file = folder ? folderGameName(src) : src.getFileName().toString();
        String id = cached != null ? cached : GameRemote.suggestId(file);
        String name = folder ? file : cached != null && selectedGame() != null && cached.equals(selectedGame().id)
                ? selectedGame().name : file.substring(0, file.length() - 4);
        libraryBusy = true;
        lastPercent = -1;
        libraryStatus(folder ? "正在打包 " + name + "…" : "正在上傳 " + name + "…");
        updateLibraryButtons();
        Path dir = dataDir;
        background.run(() -> {
            Path zip = src;
            Path tmpZip = null;
            try {
                if (folder) {
                    Files.createDirectories(dir);
                    tmpZip = Files.createTempFile(dir, "upload-", ".zip");
                    GameFiles.zipFolder(src, tmpZip, GameFiles.MAX_UPLOAD_BYTES);
                    zip = tmpZip;
                    SwingUtilities.invokeLater(() -> {
                        if (libraryBusy) {
                            libraryStatus("正在上傳 " + name + "…");
                        }
                    });
                }
                if (!Files.isRegularFile(zip)) {
                    throw new IOException("找不到 " + file);
                }
                if (Files.size(zip) > GameFiles.MAX_UPLOAD_BYTES) {
                    throw new IOException("ZIP 超過單款上限 50 MB");
                }
                GameRemote.Game up = games.upload(id, name, zip,
                        (done, total) -> progress("正在上傳 " + name, done, total));
                if (cached == null) {
                    // 上傳的檔案順便放進快取，之後從雲端開啟就不用再下載
                    Path cache = DosCloudGames.cacheFile(dir, up.id);
                    Files.createDirectories(cache.getParent());
                    Files.copy(zip, cache, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                DosCloudGames.remember(dir, up);
                return up;
            } finally {
                if (tmpZip != null) {
                    try {
                        Files.deleteIfExists(tmpZip);
                    } catch (IOException ignored) {
                        // 暫存檔清不掉不影響結果
                    }
                }
            }
        }, up -> {
            libraryBusy = false;
            log.accept("DOS 模擬器：已上傳到雲端遊戲庫 " + up.id + "（" + up.sizeBytes + " bytes）");
            fillGames(withGame(up), up.id);
            libraryStatus("已上傳 " + up.name + "（" + DosCloudGames.size(up.sizeBytes) + "）");
            updateLibraryButtons();
        }, err -> {
            libraryBusy = false;
            libraryStatus("上傳失敗：" + message(err));
            updateLibraryButtons();
        });
    }

    private List<GameRemote.Game> withGame(GameRemote.Game g) {
        List<GameRemote.Game> list = new java.util.ArrayList<>();
        for (int i = 0; i < gameBox.getItemCount(); i++) {
            GameRemote.Game x = gameBox.getItemAt(i);
            if (!x.id.equals(g.id)) {
                list.add(x);
            }
        }
        list.add(g);
        list.sort(java.util.Comparator.comparing((GameRemote.Game x) -> x.name.toLowerCase(java.util.Locale.ROOT)));
        return list;
    }

    /** 刪除選取的雲端遊戲：第一次按只把按鈕改成「確定刪除？」（不跳窗），幾秒內再按一次才刪。 */
    void deleteSelected() {
        GameRemote.Game g = selectedGame();
        if (g == null || libraryBusy || disposed || !libraryOnline) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!g.id.equals(deleteArmedId) || now - deleteArmedAt > DELETE_ARM_MS) {
            deleteArmedId = g.id;
            deleteArmedAt = now;
            cloudDeleteButton.setText("確定刪除？");
            libraryStatus("再按一次「確定刪除？」從雲端刪除 " + g.name);
            return;
        }
        deleteArmedId = null;
        cloudDeleteButton.setText("刪除");
        libraryBusy = true;
        libraryStatus("正在刪除 " + g.name + "…");
        updateLibraryButtons();
        Path dir = dataDir;
        background.run(() -> {
            boolean removed = games.delete(g.id);
            DosCloudGames.forget(dir, g.id);
            return removed;
        }, removed -> {
            libraryBusy = false;
            gameBox.removeItem(g);
            libraryStatus(removed ? "已從雲端刪除 " + g.name : "雲端已經沒有 " + g.name);
            log.accept("DOS 模擬器：已從雲端遊戲庫刪除 " + g.id);
            updateLibraryButtons();
        }, err -> {
            libraryBusy = false;
            libraryStatus("刪除失敗：" + message(err));
            updateLibraryButtons();
        });
    }

    /** 背景執行緒回報的進度，百分比有變才回到事件緒更新小字。 */
    private void progress(String label, long done, long total) {
        if (total <= 0) {
            return;
        }
        int pct = (int) Math.min(100, done * 100 / total);
        if (pct == lastPercent) {
            return;
        }
        lastPercent = pct;
        SwingUtilities.invokeLater(() -> {
            if (libraryBusy) {
                libraryStatus(label + " " + pct + "%");
            }
        });
    }

    private void updateLibraryButtons() {
        boolean cloud = games.available();
        libraryRow.setVisible(cloud);
        boolean idle = cloud && !libraryBusy && !disposed;
        GameRemote.Game g = selectedGame();
        gameBox.setEnabled(idle && gameBox.getItemCount() > 0);
        cloudOpenButton.setEnabled(idle && g != null);
        cloudUploadButton.setEnabled(idle && libraryOnline && currentUploadSource() != null);
        cloudDeleteButton.setEnabled(idle && libraryOnline && g != null);
    }

    private void libraryStatus(String text) {
        libraryStatus.setText(text == null || text.isEmpty() ? " " : text);
    }

    String libraryStatusText() {
        return libraryStatus.getText();
    }

    boolean libraryOnline() {
        return libraryOnline;
    }

    boolean libraryBusy() {
        return libraryBusy;
    }

    private void status(String text) {
        String t = text == null || text.isEmpty() ? " " : text;
        statusLabel.setText(t);
        libStatusLabel.setText(t);
    }

    private static String message(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null && c.getMessage() == null) {
            c = c.getCause();
        }
        return c.getMessage() != null ? c.getMessage() : c.getClass().getSimpleName();
    }

    // ---- 測試用 ----

    DosScreen screen() {
        return screen;
    }

    EngineLoader.Session session() {
        return session;
    }

    Path mountDir() {
        return mountDir;
    }

    DefaultListModel<String> programs() {
        return programs;
    }

    boolean soundEnabled() {
        return soundBox.isSelected();
    }

    String statusText() {
        return statusLabel.getText();
    }

    boolean isHostPaused() {
        return hidden;
    }
}
