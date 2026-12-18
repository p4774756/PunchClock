package com.example.plugin.doom;

import com.example.plugin.PluginSettings;
import com.example.plugin.PluginTheme;
import com.example.plugin.ui.StateColor;
import com.example.plugin.ui.StateColors;
import mochadoom.EmbeddedDoomHost;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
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
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 毀滅戰士外掛主畫面：
 * - 選擇器頁（picker）：挑選 GOG／本機資料夾或單一 WAD，自動掃描 IWAD／PWAD 並一鍵啟動
 * - 遊玩頁（play）：內嵌純 Java Mocha Doom 畫布、精簡 BBS 工具列（暫停／靜音／停止）與底部快捷鍵列
 */
public final class DoomPanel extends JPanel {

    static final String CARD_PICKER = "picker";
    static final String CARD_PLAY = "play";

    private final PluginSettings settings;
    private final Path dataDir;
    private final Path savesDir;
    private final Path configDir;
    private final Consumer<String> logger;

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel cardContainer = new JPanel(cardLayout);

    // Picker UI
    private final JPanel pickerPanel = new JPanel(new BorderLayout(0, 10));
    private final JLabel titleLabel = new JLabel("毀滅戰士（純 Java 內嵌引擎）");
    private final JLabel subtitleLabel = new JLabel("載入 GOG 或本機正版 DOOM.WAD / DOOM2.WAD 即可直接遊玩，免裝外部引擎");
    private final JTextField sourcePathField = new JTextField();
    private final JButton chooseDirButton = new JButton("選擇資料夾");
    private final JButton chooseFileButton = new JButton("選擇單一 WAD");
    private final JButton rescanButton = new JButton("重新掃描");
    private final IwadTableModel iwadTableModel = new IwadTableModel();
    private final JTable iwadTable = new JTable(iwadTableModel);
    private final JScrollPane tableScroll = new JScrollPane(iwadTable);
    private final JLabel pwadLabel = new JLabel("額外 PWAD（可選）：");
    private final JComboBox<PwadChoice> pwadCombo = new JComboBox<>();
    private final JButton playButton = new JButton("開始遊玩");
    private final JLabel statusLabel = new JLabel(" ");
    private final JLabel footerHintLabel = new JLabel();

    // Play UI
    private final JPanel playPanel = new JPanel(new BorderLayout(0, 0));
    private final JPanel toolbarPanel = new JPanel(new BorderLayout(8, 0));
    private final JLabel playingTitleLabel = new JLabel("DOOM");
    private final JLabel playingStateBadge = new JLabel("執行中");
    private final JButton pauseButton = new JButton("暫停");
    private final JButton muteButton = new JButton("靜音");
    private final JButton stopButton = new JButton("停止 / 換 WAD");
    private final DoomCanvasPanel canvasPanel = new DoomCanvasPanel();
    private final JLabel shortcutBar = new JLabel(
            "WASD／方向鍵 移動轉向 ｜ Ctrl／F 開火 ｜ E／Space 互動 ｜ Shift 跑步 ｜ 1–7 武器 ｜ Tab 地圖 ｜ Esc 選單");

    private PluginTheme currentTheme;
    private EmbeddedDoomHost activeHost;
    private Window trackedWindow;
    private final WindowFocusListener windowFocusListener = new WindowFocusListener() {
        @Override
        public void windowGainedFocus(WindowEvent e) {
            // 不主動搶焦點或自動恢復，讓使用者點畫面／按「繼續」自己控制
        }

        @Override
        public void windowLostFocus(WindowEvent e) {
            if (activeHost != null && activeHost.isRunning() && !activeHost.isPaused()) {
                setPaused(true);
            }
        }
    };

    public DoomPanel(PluginSettings settings, Path dataDir, PluginTheme theme, Consumer<String> logger) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.dataDir = Objects.requireNonNull(dataDir, "dataDir");
        this.savesDir = dataDir.resolve("saves");
        this.configDir = dataDir.resolve("config");
        this.logger = logger != null ? logger : msg -> {};
        this.currentTheme = theme != null ? theme : PluginTheme.fromUIManager();

        setLayout(new BorderLayout());
        buildPickerCard();
        buildPlayCard();

        cardContainer.add(pickerPanel, CARD_PICKER);
        cardContainer.add(playPanel, CARD_PLAY);
        add(cardContainer, BorderLayout.CENTER);

        installAutoPauseHooks();
        applyTheme(this.currentTheme);
        restoreSavedSource();
    }

    private void buildPickerCard() {
        pickerPanel.setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));

        // Top: title + path bar
        JPanel topBox = new JPanel(new BorderLayout(0, 8));
        topBox.setOpaque(false);

        JPanel headerBox = new JPanel(new BorderLayout(0, 2));
        headerBox.setOpaque(false);
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 15f));
        subtitleLabel.setFont(subtitleLabel.getFont().deriveFont(Font.PLAIN, 12f));
        headerBox.add(titleLabel, BorderLayout.NORTH);
        headerBox.add(subtitleLabel, BorderLayout.SOUTH);
        topBox.add(headerBox, BorderLayout.NORTH);

        JPanel pathBar = new JPanel(new BorderLayout(6, 0));
        pathBar.setOpaque(false);
        sourcePathField.setEditable(false);
        sourcePathField.setToolTipText("GOG 解壓資料夾或 WAD 檔路徑");
        pathBar.add(sourcePathField, BorderLayout.CENTER);

        JPanel pathButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        pathButtons.setOpaque(false);
        pathButtons.add(chooseDirButton);
        pathButtons.add(chooseFileButton);
        pathButtons.add(rescanButton);
        pathBar.add(pathButtons, BorderLayout.EAST);
        topBox.add(pathBar, BorderLayout.SOUTH);

        pickerPanel.add(topBox, BorderLayout.NORTH);

        // Center: IWAD table
        iwadTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        iwadTable.setRowHeight(26);
        iwadTable.setShowHorizontalLines(true);
        iwadTable.setShowVerticalLines(false);
        iwadTable.getTableHeader().setReorderingAllowed(false);
        iwadTable.getColumnModel().getColumn(0).setPreferredWidth(210);
        iwadTable.getColumnModel().getColumn(1).setPreferredWidth(110);
        iwadTable.getColumnModel().getColumn(2).setPreferredWidth(80);
        iwadTable.getColumnModel().getColumn(3).setPreferredWidth(260);
        iwadTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updatePlayButtonState();
            }
        });
        iwadTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && iwadTable.getSelectedRow() >= 0) {
                    launchSelected();
                }
            }
        });
        pickerPanel.add(tableScroll, BorderLayout.CENTER);

        // Bottom: PWAD selector + Play button + status + footer hint
        JPanel bottomBox = new JPanel(new BorderLayout(0, 6));
        bottomBox.setOpaque(false);

        JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        actionRow.setOpaque(false);

        JPanel pwadPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        pwadPanel.setOpaque(false);
        pwadCombo.setPreferredSize(new Dimension(240, 26));
        pwadCombo.setModel(new DefaultComboBoxModel<>(new PwadChoice[]{PwadChoice.NONE}));
        pwadPanel.add(pwadLabel);
        pwadPanel.add(pwadCombo);
        actionRow.add(pwadPanel, BorderLayout.WEST);

        JPanel launchPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        launchPanel.setOpaque(false);
        playButton.setFont(playButton.getFont().deriveFont(Font.BOLD, 13f));
        playButton.setEnabled(false);
        launchPanel.add(playButton);
        actionRow.add(launchPanel, BorderLayout.EAST);

        bottomBox.add(actionRow, BorderLayout.NORTH);

        JPanel infoRow = new JPanel(new BorderLayout(0, 2));
        infoRow.setOpaque(false);
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.PLAIN, 12f));
        footerHintLabel.setFont(footerHintLabel.getFont().deriveFont(Font.PLAIN, 11.5f));
        footerHintLabel.setText("預設靜音、視窗失焦自動暫停 ｜ 存檔資料夾：" + savesDir.toAbsolutePath());
        infoRow.add(statusLabel, BorderLayout.NORTH);
        infoRow.add(footerHintLabel, BorderLayout.SOUTH);
        bottomBox.add(infoRow, BorderLayout.SOUTH);

        pickerPanel.add(bottomBox, BorderLayout.SOUTH);

        chooseDirButton.addActionListener(e -> pickDirectory());
        chooseFileButton.addActionListener(e -> pickSingleWad());
        rescanButton.addActionListener(e -> rescanCurrentSource());
        playButton.addActionListener(e -> launchSelected());
    }

    private void buildPlayCard() {
        toolbarPanel.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));

        JPanel leftInfo = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        leftInfo.setOpaque(false);
        playingTitleLabel.setFont(playingTitleLabel.getFont().deriveFont(Font.BOLD, 13f));
        playingStateBadge.setFont(playingStateBadge.getFont().deriveFont(Font.BOLD, 11.5f));
        playingStateBadge.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        leftInfo.add(playingTitleLabel);
        leftInfo.add(playingStateBadge);
        toolbarPanel.add(leftInfo, BorderLayout.WEST);

        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rightControls.setOpaque(false);
        pauseButton.setFocusable(false);
        muteButton.setFocusable(false);
        stopButton.setFocusable(false);
        rightControls.add(pauseButton);
        rightControls.add(muteButton);
        rightControls.add(stopButton);
        toolbarPanel.add(rightControls, BorderLayout.EAST);

        playPanel.add(toolbarPanel, BorderLayout.NORTH);
        playPanel.add(canvasPanel, BorderLayout.CENTER);

        shortcutBar.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        shortcutBar.setFont(shortcutBar.getFont().deriveFont(Font.PLAIN, 11.5f));
        shortcutBar.setOpaque(true);
        playPanel.add(shortcutBar, BorderLayout.SOUTH);

        canvasPanel.setOnCanvasResumeRequest(() -> {
            if (activeHost != null && activeHost.isPaused()) {
                setPaused(false);
            }
        });
        pauseButton.addActionListener(e -> {
            if (activeHost != null) {
                setPaused(!activeHost.isPaused());
            }
        });
        muteButton.addActionListener(e -> {
            if (activeHost != null) {
                setMuted(!activeHost.isMuted());
            }
        });
        stopButton.addActionListener(e -> stopGameAndReturnToPicker("已停止遊戲，可切換其他 WAD"));
    }

    private void installAutoPauseHooks() {
        addHierarchyListener(e -> {
            long flags = e.getChangeFlags();
            if ((flags & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0) {
                attachWindowFocusListener();
            }
            if ((flags & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (!isShowing() && activeHost != null && activeHost.isRunning() && !activeHost.isPaused()) {
                    setPaused(true);
                }
            }
        });
    }

    private void attachWindowFocusListener() {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w == trackedWindow) {
            return;
        }
        if (trackedWindow != null) {
            trackedWindow.removeWindowFocusListener(windowFocusListener);
        }
        trackedWindow = w;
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
        Color fieldBg = theme.fieldBackground();
        Color mutedFg = theme.secondaryForeground();
        Color selBg = theme.selectionBackground();
        Color selFg = theme.selectionForeground();
        Color borderColor = theme.dark() ? new Color(0x3A, 0x3A, 0x44) : new Color(0xB8, 0xB8, 0xB8);

        setBackground(bg);
        cardContainer.setBackground(bg);
        pickerPanel.setBackground(bg);
        playPanel.setBackground(Color.BLACK);

        titleLabel.setForeground(fg);
        subtitleLabel.setForeground(mutedFg);
        pwadLabel.setForeground(fg);
        footerHintLabel.setForeground(mutedFg);
        if (statusLabel.getForeground() == null) {
            statusLabel.setForeground(mutedFg);
        }

        sourcePathField.setBackground(fieldBg);
        sourcePathField.setForeground(fg);
        sourcePathField.setCaretColor(fg);
        sourcePathField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(borderColor),
                BorderFactory.createEmptyBorder(3, 6, 3, 6)));

        iwadTable.setBackground(fieldBg);
        iwadTable.setForeground(fg);
        iwadTable.setSelectionBackground(selBg);
        iwadTable.setSelectionForeground(selFg);
        iwadTable.setGridColor(borderColor);
        iwadTable.getTableHeader().setBackground(bg);
        iwadTable.getTableHeader().setForeground(fg);
        tableScroll.getViewport().setBackground(fieldBg);
        tableScroll.setBorder(BorderFactory.createLineBorder(borderColor));

        DefaultTableCellRenderer cellRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                c.setBackground(isSelected ? selBg : fieldBg);
                if (isSelected) {
                    c.setForeground(selFg);
                } else if (column == 0) {
                    c.setForeground(fg);
                } else {
                    c.setForeground(mutedFg);
                }
                if (c instanceof JComponent) {
                    ((JComponent) c).setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
                }
                return c;
            }
        };
        for (int i = 0; i < iwadTable.getColumnCount(); i++) {
            iwadTable.getColumnModel().getColumn(i).setCellRenderer(cellRenderer);
        }

        toolbarPanel.setBackground(bg);
        toolbarPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, borderColor),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));
        playingTitleLabel.setForeground(fg);

        shortcutBar.setBackground(bg);
        shortcutBar.setForeground(mutedFg);
        shortcutBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, borderColor),
                BorderFactory.createEmptyBorder(5, 10, 5, 10)));

        refreshToolbarState();
        repaint();
    }

    private void restoreSavedSource() {
        String saved = settings.getString(DoomSettingsKeys.WAD_SOURCE_PATH, "");
        if (saved != null && !saved.isEmpty()) {
            sourcePathField.setText(saved);
            scanPath(Paths.get(saved));
        } else {
            setStatus("尚未選擇 WAD：請點「選擇資料夾」挑選 GOG 解壓目錄，或點「選擇單一 WAD」選擇 DOOM.WAD / DOOM2.WAD", StateColor.NEUTRAL);
        }
    }

    private void pickDirectory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("選擇 GOG / Doom WAD 資料夾");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        String current = sourcePathField.getText();
        if (current != null && !current.isEmpty()) {
            File f = new File(current);
            chooser.setCurrentDirectory(f.isDirectory() ? f : f.getParentFile());
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            setSourcePath(chooser.getSelectedFile().toPath());
        }
    }

    private void pickSingleWad() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("選擇單一 Doom WAD 檔案");
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setFileFilter(new FileNameExtensionFilter("Doom WAD 檔案 (*.wad)", "wad", "WAD"));
        String current = sourcePathField.getText();
        if (current != null && !current.isEmpty()) {
            File f = new File(current);
            chooser.setCurrentDirectory(f.isDirectory() ? f : f.getParentFile());
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            setSourcePath(chooser.getSelectedFile().toPath());
        }
    }

    public void setSourcePath(Path path) {
        if (path == null) {
            return;
        }
        String normalized = path.toAbsolutePath().normalize().toString();
        sourcePathField.setText(normalized);
        saveSetting(DoomSettingsKeys.WAD_SOURCE_PATH, normalized);
        scanPath(path);
    }

    private void rescanCurrentSource() {
        String current = sourcePathField.getText();
        if (current == null || current.trim().isEmpty()) {
            setStatus("請先選擇 WAD 資料夾或檔案", StateColor.WARNING);
            return;
        }
        scanPath(Paths.get(current.trim()));
    }

    public void scanPath(Path source) {
        WadScanner.ScanResult result = WadScanner.scan(source);
        iwadTableModel.setEntries(result.iwads());

        DefaultComboBoxModel<PwadChoice> pwadModel = new DefaultComboBoxModel<>();
        pwadModel.addElement(PwadChoice.NONE);
        for (WadEntry pwad : result.pwads()) {
            pwadModel.addElement(new PwadChoice(pwad));
        }
        pwadCombo.setModel(pwadModel);
        pwadCombo.setEnabled(result.pwads().size() > 0);

        if (result.iwads().isEmpty()) {
            setStatus("此路徑下找不到可用的 IWAD（請確認目錄內有 DOOM.WAD、DOOM2.WAD 等主遊戲檔）", StateColor.WARNING);
            updatePlayButtonState();
            return;
        }

        // 恢復上次選取的 IWAD
        String lastIwad = settings.getString(DoomSettingsKeys.LAST_IWAD_PATH, "");
        int selectIdx = 0;
        for (int i = 0; i < result.iwads().size(); i++) {
            if (result.iwads().get(i).path().toString().equals(lastIwad)) {
                selectIdx = i;
                break;
            }
        }
        iwadTable.setRowSelectionInterval(selectIdx, selectIdx);
        setStatus("找到 " + result.iwads().size() + " 個 IWAD"
                + (result.pwads().isEmpty() ? "" : "、" + result.pwads().size() + " 個 PWAD")
                + "，點擊「開始遊玩」或連點兩下即可開打", StateColor.SUCCESS);
        updatePlayButtonState();
    }

    private void updatePlayButtonState() {
        playButton.setEnabled(iwadTable.getSelectedRow() >= 0);
    }

    private void launchSelected() {
        int row = iwadTable.getSelectedRow();
        if (row < 0) {
            return;
        }
        WadEntry iwad = iwadTableModel.getEntry(row);
        if (iwad == null) {
            return;
        }
        PwadChoice pwadChoice = (PwadChoice) pwadCombo.getSelectedItem();
        WadEntry pwad = pwadChoice != null ? pwadChoice.entry : null;
        startGame(iwad, pwad);
    }

    public void startGame(WadEntry iwad, WadEntry optionalPwad) {
        Objects.requireNonNull(iwad, "iwad");
        stopGameQuietly();

        saveSetting(DoomSettingsKeys.LAST_IWAD_PATH, iwad.path().toString());
        try {
            Files.createDirectories(savesDir);
            Files.createDirectories(configDir);
        } catch (IOException ignored) {
        }

        List<String> args = buildLaunchArgs(iwad.path(), optionalPwad != null ? optionalPwad.path() : null, configDir);
        playingTitleLabel.setText(iwad.displayName()
                + (optionalPwad != null ? " + " + optionalPwad.fileName() : ""));

        canvasPanel.clearFrame();
        EmbeddedDoomHost host = new EmbeddedDoomHost(
                savesDir,
                canvasPanel::updateFrame,
                () -> SwingUtilities.invokeLater(() -> {
                    if (activeHost != null && !activeHost.isRunning()) {
                        activeHost = null;
                        canvasPanel.setHost(null);
                        cardLayout.show(cardContainer, CARD_PICKER);
                    }
                }),
                err -> SwingUtilities.invokeLater(() -> {
                    activeHost = null;
                    canvasPanel.setHost(null);
                    cardLayout.show(cardContainer, CARD_PICKER);
                    setStatus("引擎已安全停止：" + err, StateColor.FAIL);
                    logger.accept("[Doom] 引擎結束：" + err);
                })
        );
        // 預設靜音（低調防雷）
        host.setMuted(true);
        this.activeHost = host;
        canvasPanel.setHost(host);
        cardLayout.show(cardContainer, CARD_PLAY);
        refreshToolbarState();

        logger.accept("[Doom] 啟動 " + iwad.displayName() + "（" + iwad.fileName() + "），預設靜音");
        host.start(args);
        SwingUtilities.invokeLater(canvasPanel::requestFocusInWindow);
    }

    public static List<String> buildLaunchArgs(Path iwadPath, Path optionalPwadPath, Path configDir) {
        List<String> args = new ArrayList<>();
        args.add("-iwad");
        args.add(iwadPath.toAbsolutePath().toString());
        if (optionalPwadPath != null) {
            args.add("-file");
            args.add(optionalPwadPath.toAbsolutePath().toString());
        }
        args.add("-config");
        args.add(configDir.resolve("default.cfg").toAbsolutePath().toString());
        args.add(configDir.resolve("mochadoom.cfg").toAbsolutePath().toString());
        args.add("-multiply");
        args.add("2");
        return args;
    }

    public void setPaused(boolean paused) {
        EmbeddedDoomHost h = activeHost;
        if (h == null) {
            return;
        }
        h.setPaused(paused);
        canvasPanel.setPausedOverlay(paused);
        refreshToolbarState();
        if (!paused) {
            canvasPanel.requestFocusInWindow();
        }
    }

    public void setMuted(boolean muted) {
        EmbeddedDoomHost h = activeHost;
        if (h == null) {
            return;
        }
        h.setMuted(muted);
        refreshToolbarState();
    }

    public boolean isGameRunning() {
        return activeHost != null && activeHost.isRunning();
    }

    public boolean isGamePaused() {
        return activeHost != null && activeHost.isPaused();
    }

    public boolean isGameMuted() {
        return activeHost == null || activeHost.isMuted();
    }

    public DoomCanvasPanel getCanvasPanel() {
        return canvasPanel;
    }

    public void stopGameAndReturnToPicker(String statusMessage) {
        stopGameQuietly();
        cardLayout.show(cardContainer, CARD_PICKER);
        if (statusMessage != null && !statusMessage.isEmpty()) {
            setStatus(statusMessage, StateColor.NEUTRAL);
        }
    }

    private void stopGameQuietly() {
        EmbeddedDoomHost h = activeHost;
        activeHost = null;
        canvasPanel.setHost(null);
        canvasPanel.clearFrame();
        if (h != null) {
            h.requestStop();
        }
    }

    public void shutdown() {
        stopGameQuietly();
        if (trackedWindow != null) {
            trackedWindow.removeWindowFocusListener(windowFocusListener);
            trackedWindow = null;
        }
    }

    private void refreshToolbarState() {
        boolean paused = activeHost != null && activeHost.isPaused();
        boolean muted = activeHost == null || activeHost.isMuted();
        pauseButton.setText(paused ? "繼續" : "暫停");
        muteButton.setText(muted ? "靜音" : "音效");
        playingStateBadge.setText(paused ? "已暫停" : "執行中");
        Color bg = currentTheme != null ? currentTheme.background() : Color.BLACK;
        playingStateBadge.setForeground(StateColors.resolve(
                paused ? StateColor.WARNING : StateColor.SUCCESS, bg));
    }

    private void saveSetting(String key, String value) {
        try {
            settings.putString(key, value);
        } catch (IOException e) {
            logger.accept("[Doom] 儲存設定失敗：" + e.getMessage());
        }
    }

    private void setStatus(String text, StateColor color) {
        statusLabel.setText(text);
        Color bg = currentTheme != null ? currentTheme.background() : Color.BLACK;
        statusLabel.setForeground(StateColors.resolve(color, bg));
    }

    private static final class PwadChoice {
        static final PwadChoice NONE = new PwadChoice(null);
        final WadEntry entry;

        PwadChoice(WadEntry entry) {
            this.entry = entry;
        }

        @Override
        public String toString() {
            return entry == null ? "不載入額外 PWAD" : entry.fileName() + " (" + entry.formattedSize() + ")";
        }
    }

    private static final class IwadTableModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"遊戲版本", "檔名", "大小", "路徑"};
        private List<WadEntry> entries = Collections.emptyList();

        void setEntries(List<WadEntry> list) {
            this.entries = list != null ? new ArrayList<>(list) : Collections.emptyList();
            fireTableDataChanged();
        }

        WadEntry getEntry(int row) {
            return row >= 0 && row < entries.size() ? entries.get(row) : null;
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
            WadEntry e = entries.get(rowIndex);
            switch (columnIndex) {
                case 0:
                    return e.displayName();
                case 1:
                    return e.fileName();
                case 2:
                    return e.formattedSize();
                case 3:
                    return e.path().getParent() != null ? e.path().getParent().toString() : e.path().toString();
                default:
                    return "";
            }
        }
    }
}
