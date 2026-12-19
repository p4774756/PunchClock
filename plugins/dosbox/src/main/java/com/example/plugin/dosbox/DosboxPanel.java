package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import com.example.plugin.PluginTheme;
import com.example.plugin.ui.StateColor;
import com.example.plugin.ui.StateColors;
import jdos.gui.EmbeddedDosboxHost;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.event.KeyEvent;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 經典 DOS 外掛主畫面（做法 A：單一外掛內建多款遊戲預設與 GOG／本機資料夾啟動器）：
 * - 啟動器頁（picker）：管理遊戲資料夾、自動掃描 GOG／本機路徑、選擇 GOG conf 或執行檔並啟動
 * - 遊玩頁（play）：4:3 比例內嵌 jDOSBox 畫布、精簡工具列（暫停／靜音／停止）與操作提示列
 */
public final class DosboxPanel extends JPanel {

    static final String CARD_PICKER = "picker";
    static final String CARD_PLAY = "play";

    private final PluginSettings settings;
    private final Path dataDir;
    private final Path runtimeConfPath;
    private final Consumer<String> logger;

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel cardContainer = new JPanel(cardLayout);

    // Picker UI
    private final JPanel pickerPanel = new JPanel(new BorderLayout(0, 10));
    private final JLabel titleLabel = new JLabel("經典 DOS（純 Java 內嵌模擬器）");
    private final JLabel subtitleLabel = new JLabel("內建 4 款官方免費試玩遊戲，點「開始遊玩」即自動下載並啟動；也可加入 GOG 或本機 DOS 遊戲資料夾");
    private final JButton addDirButton = new JButton("新增遊戲資料夾");
    private final JButton scanButton = new JButton("自動掃描 GOG／本機");
    private final JButton removeDirButton = new JButton("移除所選");
    private final GameTableModel gameTableModel = new GameTableModel();
    private final JTable gameTable = new JTable(gameTableModel);
    private final JScrollPane tableScroll = new JScrollPane(gameTable);
    private final JLabel execLabel = new JLabel("啟動指令：");
    private final JComboBox<DosboxConfigHelper.LaunchOption> execCombo = new JComboBox<>();
    private final JButton playButton = new JButton("開始遊玩");
    private final JLabel statusLabel = new JLabel(" ");
    private final JLabel footerHintLabel = new JLabel("提示：啟動預設靜音，視窗失焦或切換分頁時會自動暫停；毀滅公爵 3D 若缺設定檔將自動補齊 320×200 無聲設定。");

    // Play UI
    private final JPanel playPanel = new JPanel(new BorderLayout(0, 0));
    private final JPanel toolbarPanel = new JPanel(new BorderLayout(8, 0));
    private final JLabel playingTitleLabel = new JLabel("經典 DOS");
    private final JLabel playingStateBadge = new JLabel("執行中");
    private final JButton pauseButton = new JButton("暫停");
    private final JButton muteButton = new JButton("音效：關");
    private final JButton stopButton = new JButton("停止 / 回選單");
    private final DosboxCanvasPanel canvasPanel = new DosboxCanvasPanel();
    private final JLabel shortcutBar = new JLabel(DosGamePreset.GENERIC.controlsHint());
    private final JLabel shortcutKeysLabel = new JLabel(DosboxGameShortcuts.hintText(DosboxGameShortcuts.isMacOs()));

    private final DosDemoInstaller demoInstaller;
    private final Set<String> downloadingDemos = ConcurrentHashMap.newKeySet();

    private PluginTheme currentTheme;
    private EmbeddedDosboxHost activeHost;
    private boolean muted = true;
    private boolean gameKeyForwarderInstalled;
    private Window trackedWindow;
    private final DosboxGameShortcuts gameShortcuts = new DosboxGameShortcuts(new DosboxGameShortcuts.Host() {
        @Override
        public boolean shortcutsActive(KeyEvent event) {
            return isGameShortcutScopeActive(event);
        }

        @Override
        public void togglePause() {
            if (activeHost != null && activeHost.isRunning()) {
                setPaused(!activeHost.isPaused());
            }
        }

        @Override
        public void toggleMute() {
            DosboxPanel.this.toggleMute();
        }
    }, DosboxGameShortcuts.isMacOs());

    private final WindowFocusListener windowFocusListener = new WindowFocusListener() {
        @Override
        public void windowGainedFocus(WindowEvent e) {
            // 不主動搶焦點，由使用者點擊畫布或按「繼續」恢復
        }

        @Override
        public void windowLostFocus(WindowEvent e) {
            if (activeHost != null && activeHost.isRunning() && !activeHost.isPaused()) {
                setPaused(true);
            }
        }
    };

    public DosboxPanel(PluginSettings settings, Path dataDir, PluginTheme theme, Consumer<String> logger) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.dataDir = Objects.requireNonNull(dataDir, "dataDir");
        this.runtimeConfPath = dataDir.resolve("runtime").resolve("dosbox-launch.conf");
        this.logger = logger != null ? logger : msg -> {};
        this.demoInstaller = new DosDemoInstaller(this.dataDir);
        this.currentTheme = theme != null ? theme : PluginTheme.fromUIManager();

        setLayout(new BorderLayout());
        buildPickerCard();
        buildPlayCard();

        cardContainer.add(pickerPanel, CARD_PICKER);
        cardContainer.add(playPanel, CARD_PLAY);
        add(cardContainer, BorderLayout.CENTER);

        installAutoPauseHooks();
        for (JButton button : new JButton[] {addDirButton, scanButton, removeDirButton, playButton,
                pauseButton, muteButton, stopButton}) {
            DosPillButtonUI.install(button);
        }
        // 遊玩列按鈕不搶鍵盤焦點，點過「暫停」「音效」後方向鍵、Ctrl 仍直接進遊戲
        for (JButton button : new JButton[] {pauseButton, muteButton, stopButton}) {
            button.setFocusable(false);
        }
        applyTheme(this.currentTheme);
        restoreSavedGames();
    }

    private void buildPickerCard() {
        pickerPanel.setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));

        JPanel topBox = new JPanel(new BorderLayout(0, 8));
        topBox.setOpaque(false);

        JPanel headerBox = new JPanel(new BorderLayout(0, 2));
        headerBox.setOpaque(false);
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 15f));
        subtitleLabel.setFont(subtitleLabel.getFont().deriveFont(Font.PLAIN, 12f));
        headerBox.add(titleLabel, BorderLayout.NORTH);
        headerBox.add(subtitleLabel, BorderLayout.SOUTH);
        topBox.add(headerBox, BorderLayout.NORTH);

        JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        actionBar.setOpaque(false);
        actionBar.add(addDirButton);
        actionBar.add(scanButton);
        actionBar.add(removeDirButton);
        topBox.add(actionBar, BorderLayout.SOUTH);

        pickerPanel.add(topBox, BorderLayout.NORTH);

        // Table
        gameTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        gameTable.setRowHeight(26);
        gameTable.setFillsViewportHeight(true);
        gameTable.getTableHeader().setReorderingAllowed(false);
        gameTable.getColumnModel().getColumn(0).setPreferredWidth(160);
        gameTable.getColumnModel().getColumn(1).setPreferredWidth(130);
        gameTable.getColumnModel().getColumn(2).setPreferredWidth(180);
        gameTable.getColumnModel().getColumn(3).setPreferredWidth(260);
        gameTable.getColumnModel().getColumn(1).setCellRenderer(new PresetBadgeRenderer());

        gameTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                onGameSelectionChanged();
            }
        });
        gameTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && gameTable.getSelectedRow() >= 0) {
                    launchSelectedGame();
                }
            }
        });
        pickerPanel.add(tableScroll, BorderLayout.CENTER);

        // Bottom: launch selector + status + footer hint
        JPanel bottomBox = new JPanel(new BorderLayout(0, 6));
        bottomBox.setOpaque(false);

        JPanel launchBar = new JPanel(new BorderLayout(8, 0));
        launchBar.setOpaque(false);
        JPanel execLeft = new JPanel(new BorderLayout(6, 0));
        execLeft.setOpaque(false);
        execLeft.add(execLabel, BorderLayout.WEST);
        execCombo.setPreferredSize(new Dimension(340, 28));
        execLeft.add(execCombo, BorderLayout.CENTER);
        launchBar.add(execLeft, BorderLayout.CENTER);

        playButton.setFont(playButton.getFont().deriveFont(Font.BOLD, 13f));
        playButton.setEnabled(false);
        launchBar.add(playButton, BorderLayout.EAST);
        bottomBox.add(launchBar, BorderLayout.NORTH);

        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.PLAIN, 12f));
        footerHintLabel.setFont(footerHintLabel.getFont().deriveFont(Font.PLAIN, 11f));
        bottomBox.add(statusLabel, BorderLayout.CENTER);
        bottomBox.add(footerHintLabel, BorderLayout.SOUTH);

        pickerPanel.add(bottomBox, BorderLayout.SOUTH);

        // Wire actions
        addDirButton.addActionListener(e -> chooseAndAddDirectory());
        scanButton.addActionListener(e -> scanGogAndLocalFolders());
        removeDirButton.addActionListener(e -> removeSelectedDirectory());
        playButton.addActionListener(e -> launchSelectedGame());
        removeDirButton.setEnabled(false);
    }

    private void buildPlayCard() {
        toolbarPanel.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));

        JPanel leftInfo = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        leftInfo.setOpaque(false);
        playingTitleLabel.setFont(playingTitleLabel.getFont().deriveFont(Font.BOLD, 13f));
        playingStateBadge.setFont(playingStateBadge.getFont().deriveFont(Font.BOLD, 12f));
        leftInfo.add(playingTitleLabel);
        leftInfo.add(playingStateBadge);

        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rightControls.setOpaque(false);
        rightControls.add(pauseButton);
        rightControls.add(muteButton);
        rightControls.add(stopButton);

        toolbarPanel.add(leftInfo, BorderLayout.WEST);
        toolbarPanel.add(rightControls, BorderLayout.EAST);

        shortcutBar.setFont(shortcutBar.getFont().deriveFont(Font.PLAIN, 11.5f));
        shortcutKeysLabel.setFont(shortcutKeysLabel.getFont().deriveFont(Font.PLAIN, 11.5f));
        JPanel hintRow = new JPanel(new DosHintBarLayout());
        hintRow.setOpaque(false);
        hintRow.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        hintRow.add(shortcutBar, DosHintBarLayout.CONTROLS);
        hintRow.add(shortcutKeysLabel, DosHintBarLayout.SHORTCUTS);

        playPanel.add(toolbarPanel, BorderLayout.NORTH);
        playPanel.add(canvasPanel, BorderLayout.CENTER);
        playPanel.add(hintRow, BorderLayout.SOUTH);

        boolean mac = DosboxGameShortcuts.isMacOs();
        pauseButton.setToolTipText(DosboxGameShortcuts.pauseTooltip(mac));
        muteButton.setToolTipText(DosboxGameShortcuts.muteTooltip(mac));

        pauseButton.addActionListener(e -> {
            if (activeHost != null && activeHost.isRunning()) {
                setPaused(!activeHost.isPaused());
            }
        });
        muteButton.addActionListener(e -> toggleMute());
        stopButton.addActionListener(e -> stopAndReturnToPicker("已停止遊戲"));
        canvasPanel.setOnCanvasResumeRequest(() -> {
            if (activeHost != null && activeHost.isRunning() && activeHost.isPaused()) {
                setPaused(false);
            }
        });
    }

    private void installAutoPauseHooks() {
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0) {
                rebindWindowFocusListener();
            }
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (!isShowing() && activeHost != null && activeHost.isRunning() && !activeHost.isPaused()) {
                    setPaused(true);
                }
            }
        });
    }

    private void rebindWindowFocusListener() {
        Window newWindow = SwingUtilities.getWindowAncestor(this);
        if (trackedWindow == newWindow) {
            return;
        }
        if (trackedWindow != null) {
            trackedWindow.removeWindowFocusListener(windowFocusListener);
        }
        trackedWindow = newWindow;
        if (trackedWindow != null) {
            trackedWindow.addWindowFocusListener(windowFocusListener);
        }
    }

    public void applyTheme(PluginTheme theme) {
        if (theme == null) {
            return;
        }
        this.currentTheme = theme;
        Color bg = theme.background();
        Color fg = theme.foreground();
        Color mutedFg = theme.secondaryForeground();

        setBackground(bg);
        cardContainer.setBackground(bg);
        pickerPanel.setBackground(bg);
        playPanel.setBackground(bg);
        toolbarPanel.setBackground(bg);

        titleLabel.setForeground(fg);
        subtitleLabel.setForeground(mutedFg);
        execLabel.setForeground(fg);
        statusLabel.setForeground(mutedFg);
        footerHintLabel.setForeground(mutedFg);
        playingTitleLabel.setForeground(fg);
        shortcutBar.setForeground(mutedFg);
        shortcutKeysLabel.setForeground(mutedFg);

        gameTable.setBackground(theme.fieldBackground());
        gameTable.setForeground(theme.foreground());
        gameTable.setSelectionBackground(theme.selectionBackground());
        gameTable.setSelectionForeground(theme.selectionForeground());
        gameTable.setGridColor(theme.dark() ? new Color(0x38, 0x40, 0x4E) : new Color(0xDD, 0xE2, 0xEA));
        tableScroll.getViewport().setBackground(theme.fieldBackground());

        updatePlayingStateBadge();
        gameTable.repaint();
        repaint();
    }

    private void restoreSavedGames() {
        String raw = settings.getString(DosboxSettingsKeys.SAVED_DIRS, "");
        List<DosGameEntry> loaded = new ArrayList<>(DosDemoCatalog.entries(dataDir));
        int custom = 0;
        if (raw != null && !raw.trim().isEmpty()) {
            for (String line : raw.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                Path dir = Paths.get(trimmed);
                if (Files.isDirectory(dir) && !isInsideDemoCache(dir)) {
                    loaded.add(DosGameEntry.fromDirectory(dir));
                    custom++;
                }
            }
        }
        gameTableModel.setEntries(loaded);
        if (gameTableModel.getRowCount() > 0) {
            gameTable.setRowSelectionInterval(0, 0);
        }
        setStatus("內建 " + DosDemoCatalog.demos().size() + " 款官方免費試玩"
                + (custom > 0 ? "，已載入 " + custom + " 個自訂遊戲資料夾" : "；也可按「新增遊戲資料夾」加入自己的 DOS 遊戲"), false);
    }

    private boolean isInsideDemoCache(Path dir) {
        Path cache = DosDemoCatalog.cacheRoot(dataDir).toAbsolutePath().normalize();
        return dir.toAbsolutePath().normalize().startsWith(cache);
    }

    private void persistSavedGames() {
        StringBuilder sb = new StringBuilder();
        for (DosGameEntry entry : gameTableModel.getEntries()) {
            if (entry.isBuiltInDemo()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(entry.directory().toString());
        }
        try { settings.putString(DosboxSettingsKeys.SAVED_DIRS, sb.toString()); } catch (IOException ex) { logger.accept("[dosbox] 儲存遊戲清單失敗：" + ex.getMessage()); }
    }

    /**
     * 供測試或外部程式直接加入遊戲資料夾並選取。
     */
    public boolean addGameDirectory(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            setStatus("找不到指定資料夾", true);
            return false;
        }
        if (isInsideDemoCache(dir)) {
            for (DosDemoCatalog.Demo demo : DosDemoCatalog.demos()) {
                if (DosDemoCatalog.cacheDir(dataDir, demo).toAbsolutePath().normalize()
                        .equals(dir.toAbsolutePath().normalize())) {
                    int row = gameTableModel.indexOfBuiltIn(demo.id());
                    if (row >= 0) {
                        gameTable.setRowSelectionInterval(row, row);
                    }
                    setStatus("「" + demo.title() + "」是內建免費試玩，已在清單中", false);
                    return true;
                }
            }
        }
        DosGameEntry entry = DosGameEntry.fromDirectory(dir);
        int idx = gameTableModel.addOrReplace(entry);
        persistSavedGames();
        try { settings.putString(DosboxSettingsKeys.LAST_DIR, entry.directory().toString()); } catch (IOException ignored) {}
        gameTable.setRowSelectionInterval(idx, idx);
        onGameSelectionChanged();
        if (entry.launchOptions().isEmpty()) {
            setStatus("已加入「" + entry.displayName() + "」，但資料夾內找不到 .exe / .bat / .com", true);
        } else {
            setStatus("已加入「" + entry.displayName() + "」（預設：" + entry.preset().displayName() + "）", false);
        }
        return true;
    }

    private void chooseAndAddDirectory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("選擇 DOS 遊戲資料夾");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        String last = settings.getString(DosboxSettingsKeys.LAST_DIR, "");
        if (last != null && !last.isEmpty()) {
            File f = new File(last);
            if (f.isDirectory()) {
                chooser.setCurrentDirectory(f.getParentFile() != null ? f.getParentFile() : f);
            }
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            addGameDirectory(chooser.getSelectedFile().toPath());
        }
    }

    private void scanGogAndLocalFolders() {
        setStatus("正在掃描常見 GOG／本機遊戲資料夾…", false);
        List<DosGameEntry> scanned = DosGameScanner.scanRoots(DosGameScanner.defaultSearchRoots());
        int added = 0;
        for (DosGameEntry entry : scanned) {
            if (!gameTableModel.containsDirectory(entry.directory()) && !isInsideDemoCache(entry.directory())) {
                gameTableModel.addOrReplace(entry);
                added++;
            }
        }
        if (added > 0) {
            persistSavedGames();
            if (gameTable.getSelectedRow() < 0 && gameTableModel.getRowCount() > 0) {
                gameTable.setRowSelectionInterval(0, 0);
            }
            setStatus("掃描完成：新加入 " + added + " 款經典 DOS 遊戲", false);
        } else if (!scanned.isEmpty()) {
            setStatus("掃描完成：找到 " + scanned.size() + " 個遊戲資料夾（皆已在清單中）", false);
        } else {
            setStatus("常見路徑未偵測到 DOS 遊戲，請用「新增遊戲資料夾」手動挑選", false);
        }
    }

    private void removeSelectedDirectory() {
        int row = gameTable.getSelectedRow();
        if (row < 0) {
            return;
        }
        DosGameEntry selected = gameTableModel.getAt(row);
        if (selected != null && selected.isBuiltInDemo()) {
            removeBuiltInDemoDownload(row, selected);
            return;
        }
        DosGameEntry removed = gameTableModel.removeAt(row);
        persistSavedGames();
        if (gameTableModel.getRowCount() > 0) {
            int next = Math.min(row, gameTableModel.getRowCount() - 1);
            gameTable.setRowSelectionInterval(next, next);
        } else {
            onGameSelectionChanged();
        }
        if (removed != null) {
            setStatus("已移除「" + removed.displayName() + "」（不會刪除本機檔案）", false);
        }
    }

    private void removeBuiltInDemoDownload(int row, DosGameEntry entry) {
        DosDemoCatalog.Demo demo = entry.builtInDemo();
        if (demoInstaller.isDownloading(demo)) {
            setStatus("「" + demo.title() + "」正在下載中，請稍候再移除", true);
            return;
        }
        if (!demoInstaller.isDownloaded(demo)) {
            setStatus("「" + demo.title() + "」是內建免費試玩，不能從清單移除（尚未下載，沒有佔用空間）", false);
            return;
        }
        try {
            demoInstaller.deleteDownloaded(demo);
            gameTableModel.replaceAt(row, DosDemoCatalog.entryFor(dataDir, demo));
            gameTable.setRowSelectionInterval(row, row);
            onGameSelectionChanged();
            setStatus("已刪除「" + demo.title() + "」的下載檔案，釋放空間；下次點「開始遊玩」會重新下載", false);
        } catch (IOException ex) {
            setStatus("刪除「" + demo.title() + "」下載檔案失敗：" + ex.getMessage(), true);
        }
    }

    private void onGameSelectionChanged() {
        int row = gameTable.getSelectedRow();
        boolean hasRow = row >= 0 && row < gameTableModel.getRowCount();
        removeDirButton.setEnabled(hasRow);
        if (!hasRow) {
            execCombo.setModel(new DefaultComboBoxModel<>());
            playButton.setEnabled(false);
            return;
        }
        DosGameEntry entry = gameTableModel.getAt(row);
        DefaultComboBoxModel<DosboxConfigHelper.LaunchOption> model = new DefaultComboBoxModel<>();
        for (DosboxConfigHelper.LaunchOption opt : entry.launchOptions()) {
            model.addElement(opt);
        }
        execCombo.setModel(model);
        boolean builtinPending = entry.isBuiltInDemo() && !demoInstaller.isDownloaded(entry.builtInDemo());
        playButton.setEnabled(model.getSize() > 0 || builtinPending);
    }

    public void launchSelectedGame() {
        int row = gameTable.getSelectedRow();
        if (row < 0 || row >= gameTableModel.getRowCount()) {
            return;
        }
        DosGameEntry entry = gameTableModel.getAt(row);
        if (entry.isBuiltInDemo() && !demoInstaller.isDownloaded(entry.builtInDemo())) {
            downloadAndLaunchBuiltInDemo(entry.builtInDemo());
            return;
        }
        DosboxConfigHelper.LaunchOption opt = (DosboxConfigHelper.LaunchOption) execCombo.getSelectedItem();
        if (opt == null || opt.commands().isEmpty()) {
            setStatus("此資料夾沒有可執行的 DOS 程式", true);
            return;
        }
        launchGame(entry, opt);
    }

    private void downloadAndLaunchBuiltInDemo(DosDemoCatalog.Demo demo) {
        if (!downloadingDemos.add(demo.id())) {
            setStatus("「" + demo.title() + "」正在下載中，請稍候", false);
            return;
        }
        setStatus("下載中... 0%（" + demo.title() + "，約 " + demo.sizeLabel() + "）", false);
        playButton.setEnabled(false);
        SwingWorker<Path, String> worker = new SwingWorker<Path, String>() {
            @Override
            protected Path doInBackground() throws Exception {
                return demoInstaller.ensureInstalled(demo, new DosDemoInstaller.ProgressListener() {
                    @Override
                    public void onDownloadProgress(int percent, long downloaded, long total) {
                        if (percent >= 0) {
                            publish("下載中... " + percent + "%（" + demo.title() + "）");
                        } else {
                            publish("下載中... " + (downloaded / 1048576) + " MB（" + demo.title() + "）");
                        }
                    }

                    @Override
                    public void onExtracting() {
                        publish("解壓中...（" + demo.title() + "）");
                    }
                });
            }

            @Override
            protected void process(List<String> chunks) {
                if (!chunks.isEmpty()) {
                    setStatus(chunks.get(chunks.size() - 1), false);
                }
            }

            @Override
            protected void done() {
                downloadingDemos.remove(demo.id());
                int row = gameTableModel.indexOfBuiltIn(demo.id());
                try {
                    get();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    logger.accept("[dosbox] 下載內建試玩失敗 " + demo.id() + "：" + cause);
                    setStatus("下載「" + demo.title() + "」失敗：" + friendlyDownloadError(cause) + "，請確認網路後再按「開始遊玩」重試", true);
                    onGameSelectionChanged();
                    return;
                }
                if (row >= 0) {
                    gameTableModel.replaceAt(row, DosDemoCatalog.entryFor(dataDir, demo));
                }
                DosGameEntry refreshed = row >= 0 ? gameTableModel.getAt(row) : DosDemoCatalog.entryFor(dataDir, demo);
                DosboxConfigHelper.LaunchOption opt = pickLaunchOption(refreshed, demo);
                if (opt == null) {
                    setStatus("「" + demo.title() + "」下載完成，但找不到主程式 " + demo.mainExecutable(), true);
                    onGameSelectionChanged();
                    return;
                }
                if (row >= 0) {
                    gameTable.setRowSelectionInterval(row, row);
                    onGameSelectionChanged();
                }
                launchGame(refreshed, opt);
            }
        };
        worker.execute();
    }

    private static DosboxConfigHelper.LaunchOption pickLaunchOption(DosGameEntry entry, DosDemoCatalog.Demo demo) {
        DosboxConfigHelper.LaunchOption first = null;
        for (DosboxConfigHelper.LaunchOption opt : entry.launchOptions()) {
            if (first == null) {
                first = opt;
            }
            if (demo.mainExecutable().equalsIgnoreCase(opt.primaryCommand())) {
                return opt;
            }
        }
        return first;
    }

    static String friendlyDownloadError(Throwable cause) {
        if (cause instanceof java.net.UnknownHostException) {
            return "無法連線到下載伺服器";
        }
        if (cause instanceof java.net.SocketTimeoutException) {
            return "連線逾時";
        }
        String msg = cause.getMessage();
        return msg == null || msg.trim().isEmpty() ? cause.getClass().getSimpleName() : msg;
    }

    void removeSelectedForTest() {
        removeSelectedDirectory();
    }

    DosDemoInstaller demoInstallerForTest() {
        return demoInstaller;
    }

    JTable gameTableForTest() {
        return gameTable;
    }

    String statusTextForTest() {
        return statusLabel.getText();
    }

    public void launchGame(DosGameEntry entry, DosboxConfigHelper.LaunchOption option) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(option, "option");
        stopActiveHostOnly();

        try {
            if (entry.preset().needsDuke3dAutoConfig()) {
                boolean wrote = DosboxConfigHelper.ensureDuke3dConfig(entry.directory());
                if (wrote) {
                    logger.accept("[dosbox] 已為毀滅公爵 3D 自動建立無聲 320x200 DUKE3D.CFG");
                }
            }
            if (DosGameSoundSetup.enableSoundIfDisabled(entry.directory(), entry.preset())) {
                logger.accept("[dosbox] 遊戲設定檔原本關閉音效，已改為 Sound Blaster 設定");
            }
            // 啟動預設靜音（低調防雷）；nosound=false 搭配 AudioLayer.hostMuted=true 支援即時開關音效，
            // 無音訊裝置環境會自動退回 MIXER_Mix_NoSound。
            DosboxConfigHelper.writeLaunchConf(
                    runtimeConfPath,
                    entry.directory(),
                    option.commands(),
                    entry.preset(),
                    false
            );
        } catch (IOException ex) {
            setStatus("建立 DOSBox 設定檔失敗：" + ex.getMessage(), true);
            return;
        }

        muted = true;
        EmbeddedDosboxHost host = new EmbeddedDosboxHost();
        this.activeHost = host;
        canvasPanel.setHost(host);
        canvasPanel.setPausedOverlay(false);

        String titleText = entry.displayName().equals(entry.preset().displayName())
                ? entry.displayName()
                : entry.displayName() + "（" + entry.preset().displayName() + "）";
        playingTitleLabel.setText(titleText);
        shortcutBar.setText(entry.preset().controlsHint());
        updateMuteButtonText();
        pauseButton.setText("暫停");
        updatePlayingStateBadge();

        cardLayout.show(cardContainer, CARD_PLAY);

        host.start(
                runtimeConfPath,
                true,
                () -> SwingUtilities.invokeLater(canvasPanel::repaint),
                title -> {},
                reason -> SwingUtilities.invokeLater(() -> {
                    if (activeHost == host) {
                        activeHost = null;
                        gameShortcuts.uninstall();
                        uninstallGameKeyForwarder();
                        canvasPanel.setHost(null);
                        canvasPanel.setPausedOverlay(false);
                        cardLayout.show(cardContainer, CARD_PICKER);
                        setStatus(reason, false);
                    }
                })
        );
        gameShortcuts.install();
        installGameKeyForwarder();
        focusCanvasSoon();
        logger.accept("[dosbox] 啟動 " + entry.displayName() + " (" + option.primaryCommand() + ")");
    }

    /**
     * 鍵盤焦點不在遊戲畫布時（例如剛按「開始遊玩」後焦點是空的、或點了工具列按鈕），
     * 按鍵事件不會送到畫布的 KeyListener，方向鍵、Ctrl 等就沒反應。
     * 這裡在遊玩中把落在本外掛（或焦點為空時落在本視窗）的按下／放開事件轉送進畫布。
     */
    private final java.awt.KeyEventDispatcher gameKeyForwarder = e -> {
        if (e == null || !gameKeyForwarderInstalled) {
            return false;
        }
        int id = e.getID();
        if (id != KeyEvent.KEY_PRESSED && id != KeyEvent.KEY_RELEASED) {
            return false;
        }
        if (activeHost == null || !activeHost.isRunning() || !playPanel.isVisible() || !isShowing()) {
            return false;
        }
        Component src = e.getComponent();
        if (src == null || src == canvasPanel) {
            return false; // 畫布自己的 KeyListener 會處理
        }
        boolean inside = src == this || SwingUtilities.isDescendingFrom(src, this);
        if (!inside) {
            // 事件來源不在本外掛內：只要是同一個視窗、且焦點不在文字輸入元件上，就轉送進遊戲。
            // macOS 上焦點可能落在 RootPane／視窗本身或其他非輸入元件，舊判斷（只接受焦點為空）會讓
            // 方向鍵、Space、數字鍵等全部沒反應。
            Window w = SwingUtilities.getWindowAncestor(this);
            boolean sameWindow = w != null && (src == w || SwingUtilities.getWindowAncestor(src) == w);
            if (!sameWindow) {
                return false;
            }
            Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (owner != null && owner != canvasPanel && isTextInput(owner)
                    && SwingUtilities.getWindowAncestor(owner) == w) {
                return false;
            }
        }
        // 暫停／音效快捷鍵已由 gameShortcuts 先處理並吃掉
        if (e.isConsumed()) {
            return false;
        }
        canvasPanel.forwardKeyEvent(e);
        return e.isConsumed();
    };

    static boolean isTextInput(Component c) {
        return c instanceof javax.swing.text.JTextComponent;
    }

    private void installGameKeyForwarder() {
        if (!gameKeyForwarderInstalled) {
            gameKeyForwarderInstalled = true;
            java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(gameKeyForwarder);
        }
    }

    private void uninstallGameKeyForwarder() {
        if (gameKeyForwarderInstalled) {
            gameKeyForwarderInstalled = false;
            java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(gameKeyForwarder);
        }
    }

    /** 啟動遊戲後把鍵盤焦點放到畫布，不必先點一下畫面才能操作。 */
    private void focusCanvasSoon() {
        SwingUtilities.invokeLater(() -> {
            if (activeHost != null && canvasPanel.isShowing()) {
                canvasPanel.requestFocusInWindow();
            }
        });
    }

    private boolean isGameShortcutScopeActive(KeyEvent event) {
        if (activeHost == null || !activeHost.isRunning() || !playPanel.isVisible()) {
            return false;
        }
        Component source = event == null ? null : event.getComponent();
        if (source == null) {
            return false;
        }
        return source == this || SwingUtilities.isDescendingFrom(source, this);
    }

    DosboxGameShortcuts getGameShortcutsForTest() {
        return gameShortcuts;
    }

    JButton getPauseButtonForTest() {
        return pauseButton;
    }

    JButton getMuteButtonForTest() {
        return muteButton;
    }

    boolean isMutedForTest() {
        return muted;
    }

    public void setPaused(boolean pause) {
        if (activeHost == null || !activeHost.isRunning()) {
            return;
        }
        activeHost.setPaused(pause);
        canvasPanel.setPausedOverlay(pause);
        pauseButton.setText(pause ? "繼續" : "暫停");
        updatePlayingStateBadge();
        if (!pause) {
            canvasPanel.requestFocusInWindow();
        }
    }

    private void toggleMute() {
        muted = !muted;
        if (activeHost != null) {
            activeHost.setMuted(muted);
        }
        updateMuteButtonText();
    }

    private void updateMuteButtonText() {
        muteButton.setText(muted ? "音效：關（靜音）" : "音效：開");
    }

    private void updatePlayingStateBadge() {
        boolean paused = activeHost != null && activeHost.isPaused();
        playingStateBadge.setText(paused ? "已暫停" : "執行中");
        Color c = StateColors.resolve(paused ? StateColor.WARNING : StateColor.SUCCESS, currentTheme.background());
        playingStateBadge.setForeground(c);
    }

    public void stopAndReturnToPicker(String statusMessage) {
        stopActiveHostOnly();
        gameShortcuts.uninstall();
                        uninstallGameKeyForwarder();
        canvasPanel.setHost(null);
        canvasPanel.setPausedOverlay(false);
        cardLayout.show(cardContainer, CARD_PICKER);
        if (statusMessage != null && !statusMessage.isEmpty()) {
            setStatus(statusMessage, false);
        }
    }

    private void stopActiveHostOnly() {
        gameShortcuts.uninstall();
                        uninstallGameKeyForwarder();
        uninstallGameKeyForwarder();
        EmbeddedDosboxHost host = this.activeHost;
        this.activeHost = null;
        if (host != null) {
            host.stop();
        }
    }

    public void shutdown() {
        stopActiveHostOnly();
        gameShortcuts.uninstall();
                        uninstallGameKeyForwarder();
        if (trackedWindow != null) {
            trackedWindow.removeWindowFocusListener(windowFocusListener);
            trackedWindow = null;
        }
    }

    public EmbeddedDosboxHost getActiveHostForTest() {
        return activeHost;
    }

    public DosboxCanvasPanel getCanvasPanelForTest() {
        return canvasPanel;
    }

    private void setStatus(String message, boolean error) {
        statusLabel.setText(message);
        if (error) {
            statusLabel.setForeground(StateColors.resolve(StateColor.FAIL, currentTheme.background()));
        } else {
            statusLabel.setForeground(currentTheme.secondaryForeground());
        }
    }

    /**
     * 預設類型欄位渲染器：選取列維持系統反白高對比色，未選取列以狀態色凸顯內建預設。
     */
    private final class PresetBadgeRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (isSelected) {
                setForeground(table.getSelectionForeground());
                setBackground(table.getSelectionBackground());
            } else {
                setBackground(table.getBackground());
                DosGameEntry entry = gameTableModel.getAt(row);
                if (entry != null && entry.preset() != DosGamePreset.GENERIC) {
                    setForeground(StateColors.resolve(StateColor.SUCCESS, table.getBackground()));
                } else {
                    setForeground(currentTheme.secondaryForeground());
                }
            }
            return this;
        }
    }

    private static final class GameTableModel extends AbstractTableModel {
        private static final String[] COLUMNS = { "遊戲名稱", "內建預設", "預設啟動", "狀態／資料夾路徑" };
        private final List<DosGameEntry> entries = new ArrayList<>();

        void setEntries(List<DosGameEntry> list) {
            entries.clear();
            Map<Path, DosGameEntry> dedup = new LinkedHashMap<>();
            for (DosGameEntry e : list) {
                dedup.put(e.directory(), e);
            }
            entries.addAll(dedup.values());
            fireTableDataChanged();
        }

        List<DosGameEntry> getEntries() {
            return new ArrayList<>(entries);
        }

        boolean containsDirectory(Path dir) {
            Path norm = dir.toAbsolutePath().normalize();
            for (DosGameEntry e : entries) {
                if (e.directory().equals(norm)) {
                    return true;
                }
            }
            return false;
        }

        int addOrReplace(DosGameEntry entry) {
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).directory().equals(entry.directory())) {
                    entries.set(i, entry);
                    fireTableRowsUpdated(i, i);
                    return i;
                }
            }
            entries.add(entry);
            int idx = entries.size() - 1;
            fireTableRowsInserted(idx, idx);
            return idx;
        }

        int indexOfBuiltIn(String demoId) {
            for (int i = 0; i < entries.size(); i++) {
                DosGameEntry e = entries.get(i);
                if (e.isBuiltInDemo() && e.builtInDemo().id().equals(demoId)) {
                    return i;
                }
            }
            return -1;
        }

        void replaceAt(int row, DosGameEntry entry) {
            if (row < 0 || row >= entries.size()) {
                return;
            }
            entries.set(row, entry);
            fireTableRowsUpdated(row, row);
        }

        DosGameEntry removeAt(int row) {
            if (row < 0 || row >= entries.size()) {
                return null;
            }
            DosGameEntry removed = entries.remove(row);
            fireTableRowsDeleted(row, row);
            return removed;
        }

        DosGameEntry getAt(int row) {
            if (row < 0 || row >= entries.size()) {
                return null;
            }
            return entries.get(row);
        }

        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            DosGameEntry e = entries.get(rowIndex);
            switch (columnIndex) {
                case 0:
                    return e.displayName();
                case 1:
                    return e.preset().displayName();
                case 2:
                    return e.defaultLaunchSummary();
                case 3:
                    if (e.isBuiltInDemo()) {
                        if (e.launchOptions().isEmpty() || !Files.isDirectory(e.directory())
                                || DosDemoCatalog.findMainExecutable(e.directory(), e.builtInDemo()) == null) {
                            return "免費試玩（點開始遊玩自動下載，約 " + e.builtInDemo().sizeLabel() + "）";
                        }
                        return "已下載：" + e.directory();
                    }
                    return e.directory().toString();
                default:
                    return "";
            }
        }
    }
}
