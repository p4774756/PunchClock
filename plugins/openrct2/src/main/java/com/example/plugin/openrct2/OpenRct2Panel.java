package com.example.plugin.openrct2;

import com.example.plugin.PluginSettings;
import com.example.plugin.PluginTheme;
import com.example.plugin.ui.StateColor;
import com.example.plugin.ui.StateColors;
import com.example.plugin.ui.StateTableCellRenderer;
import com.example.ui.ClassicBevel;
import com.example.ui.UiScrollSpeed;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * OpenRCT2 管理器主面板：樂園存檔、JS 插件與環境路徑三個分頁。
 * 僅使用 {@code plugin-api} 與標準 Swing，不耦合主程式內部類別；預設靜音、不主動跳窗、不搶焦點。
 */
public final class OpenRct2Panel extends JPanel {

    public static final String KEY_EXECUTABLE = "executablePath";
    public static final String KEY_USER_DATA_DIR = "userDataPath";
    public static final String KEY_RCT2_DATA_PATH = "rct2DataPath";

    public static final String STATUS_ENABLED = "啟用中";
    public static final String STATUS_DISABLED = "已停用";

    @FunctionalInterface
    public interface Background {
        <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError);
    }

    private final PluginSettings settings;
    private final Consumer<String> logger;
    private final Background background;
    private final OpenRct2Paths.OsKind os;

    private PluginTheme theme;

    private final JTabbedPane tabs = new JTabbedPane();
    private final JLabel statusLabel = new JLabel("就緒");
    private StateColor statusState = StateColor.NEUTRAL;

    // 樂園存檔分頁
    private final SaveTableModel saveModel = new SaveTableModel();
    private final JTable saveTable = new JTable(saveModel);
    private final JLabel saveDirHint = new JLabel();

    // JS 插件分頁
    private final JsPluginTableModel jsModel = new JsPluginTableModel();
    private final JTable jsTable = new JTable(jsModel);
    private final JLabel pluginDirHint = new JLabel();

    // 環境與路徑分頁
    private final JTextField execField = new JTextField();
    private final JLabel execBadge = new JLabel();
    private final JTextField userDataField = new JTextField();
    private final JTextField rct2DataField = new JTextField();
    private final JLabel innoextractHint = new JLabel();
    private final JButton extractGogBtn = new JButton("從 GOG 安裝檔解出素材...");

    private final List<JPanel> themedPanels = new ArrayList<>();
    private final List<JLabel> primaryLabels = new ArrayList<>();
    private final List<JLabel> secondaryLabels = new ArrayList<>();
    private final List<JTextField> textFields = new ArrayList<>();

    public OpenRct2Panel(PluginSettings settings, PluginTheme initialTheme,
                         Consumer<String> logger, Background background) {
        this.settings = settings;
        this.theme = initialTheme != null ? initialTheme : PluginTheme.fromUIManager();
        this.logger = logger != null ? logger : msg -> { };
        this.background = background != null ? background : OpenRct2Panel::runImmediate;
        this.os = OpenRct2Paths.currentOs();

        setLayout(new BorderLayout(0, 6));
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        themedPanels.add(this);

        tabs.addTab("樂園存檔", buildSavesTab());
        tabs.addTab("JS 插件", buildJsPluginsTab());
        tabs.addTab("環境與路徑", buildEnvTab());
        add(tabs, BorderLayout.CENTER);

        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(ClassicBevel.sunkenBorder(4));
        statusBar.add(statusLabel, BorderLayout.CENTER);
        themedPanels.add(statusBar);
        add(statusBar, BorderLayout.SOUTH);

        loadSavedPaths();
        applyTheme(this.theme);
        refreshAll();
    }

    private static <T> void runImmediate(Callable<T> work, Consumer<? super T> onDone,
                                         Consumer<? super Throwable> onError) {
        try {
            T result = work.call();
            if (onDone != null) {
                onDone.accept(result);
            }
        } catch (Throwable t) {
            if (onError != null) {
                onError.accept(t);
            }
        }
    }

    private JPanel buildSavesTab() {
        JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        themedPanels.add(root);

        JPanel top = new JPanel(new BorderLayout(6, 0));
        themedPanels.add(top);
        secondaryLabels.add(saveDirHint);
        top.add(saveDirHint, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        themedPanels.add(actions);
        JButton launchBtn = new JButton("啟動樂園");
        JButton backupBtn = new JButton("備份存檔");
        JButton refreshBtn = new JButton("重新整理");

        launchBtn.setToolTipText("有選取存檔時直接載入該樂園，未選取則開啟 OpenRCT2 主選單");
        launchBtn.addActionListener(e -> launchSelectedOrMainMenu());
        backupBtn.addActionListener(e -> backupSelectedSave());
        refreshBtn.addActionListener(e -> refreshSaves());

        actions.add(launchBtn);
        actions.add(backupBtn);
        actions.add(refreshBtn);
        top.add(actions, BorderLayout.EAST);
        root.add(top, BorderLayout.NORTH);

        configureTable(saveTable, new StateTableCellRenderer((t, row, col, val) -> null));
        saveTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && saveTable.getSelectedRow() >= 0) {
                    launchSelectedOrMainMenu();
                }
            }
        });
        JScrollPane scroll = UiScrollSpeed.tune(new JScrollPane(saveTable));
        root.add(scroll, BorderLayout.CENTER);
        return root;
    }

    private JPanel buildJsPluginsTab() {
        JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        themedPanels.add(root);

        JPanel top = new JPanel(new BorderLayout(6, 0));
        themedPanels.add(top);
        secondaryLabels.add(pluginDirHint);
        top.add(pluginDirHint, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        themedPanels.add(actions);
        JButton toggleBtn = new JButton("啟用／停用");
        JButton refreshBtn = new JButton("重新整理");

        toggleBtn.addActionListener(e -> toggleSelectedJsPlugin());
        refreshBtn.addActionListener(e -> refreshJsPlugins());

        actions.add(toggleBtn);
        actions.add(refreshBtn);
        top.add(actions, BorderLayout.EAST);
        root.add(top, BorderLayout.NORTH);

        configureTable(jsTable, new StateTableCellRenderer((t, row, col, val) -> {
            if (col == 1) {
                return STATUS_ENABLED.equals(val) ? StateColor.SUCCESS : StateColor.NEUTRAL;
            }
            return null;
        }));
        jsTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && jsTable.getSelectedRow() >= 0) {
                    toggleSelectedJsPlugin();
                }
            }
        });
        JScrollPane scroll = UiScrollSpeed.tune(new JScrollPane(jsTable));
        root.add(scroll, BorderLayout.CENTER);
        return root;
    }

    private JPanel buildEnvTab() {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        themedPanels.add(wrapper);

        JPanel form = new JPanel(new GridBagLayout());
        themedPanels.add(form);
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(5, 4, 5, 4);
        gc.anchor = GridBagConstraints.WEST;

        // 第 0 列：OpenRCT2 執行檔
        addFormLabel(form, gc, 0, "OpenRCT2 執行檔：");
        addFormField(form, gc, 0, execField);
        JPanel execBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        themedPanels.add(execBtns);
        JButton autoDetectBtn = new JButton("自動偵測");
        JButton browseExecBtn = new JButton("瀏覽...");
        autoDetectBtn.addActionListener(e -> autoDetectExecutable());
        browseExecBtn.addActionListener(e -> browseFile(execField, "選擇 OpenRCT2 執行檔", JFileChooser.FILES_ONLY, null, this::saveExecutablePath));
        execField.addActionListener(e -> saveExecutablePath());
        execBtns.add(autoDetectBtn);
        execBtns.add(browseExecBtn);
        execBtns.add(execBadge);
        gc.gridx = 2;
        gc.gridy = 0;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        form.add(execBtns, gc);

        // 第 1 列：OpenRCT2 使用者資料目錄
        addFormLabel(form, gc, 1, "資料目錄（save／plugin）：");
        addFormField(form, gc, 1, userDataField);
        JPanel dataBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        themedPanels.add(dataBtns);
        JButton resetDataBtn = new JButton("重設預設");
        JButton browseDataBtn = new JButton("瀏覽...");
        resetDataBtn.addActionListener(e -> {
            userDataField.setText(OpenRct2Paths.defaultUserDataDir().toString());
            saveUserDataPath();
        });
        browseDataBtn.addActionListener(e -> browseFile(userDataField, "選擇 OpenRCT2 使用者資料目錄", JFileChooser.DIRECTORIES_ONLY, null, this::saveUserDataPath));
        userDataField.addActionListener(e -> saveUserDataPath());
        dataBtns.add(resetDataBtn);
        dataBtns.add(browseDataBtn);
        gc.gridx = 2;
        gc.gridy = 1;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        form.add(dataBtns, gc);

        // 第 2 列：RCT2 原版素材路徑
        addFormLabel(form, gc, 2, "RCT2 素材資料夾：");
        addFormField(form, gc, 2, rct2DataField);
        JPanel rct2Btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        themedPanels.add(rct2Btns);
        JButton browseRct2Btn = new JButton("瀏覽...");
        JButton applyIniBtn = new JButton("套用到 config.ini");
        browseRct2Btn.addActionListener(e -> browseFile(rct2DataField, "選擇 RCT2 原版素材資料夾", JFileChooser.DIRECTORIES_ONLY, null, this::saveRct2DataPath));
        applyIniBtn.addActionListener(e -> applyRct2PathToConfigIni());
        rct2DataField.addActionListener(e -> saveRct2DataPath());
        rct2Btns.add(browseRct2Btn);
        rct2Btns.add(applyIniBtn);
        gc.gridx = 2;
        gc.gridy = 2;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        form.add(rct2Btns, gc);

        // 第 3 列：GOG 安裝檔素材解出
        addFormLabel(form, gc, 3, "GOG 素材解檔：");
        JPanel gogRow = new JPanel();
        gogRow.setLayout(new BoxLayout(gogRow, BoxLayout.Y_AXIS));
        themedPanels.add(gogRow);
        extractGogBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        extractGogBtn.addActionListener(e -> extractGogInstaller());
        innoextractHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        secondaryLabels.add(innoextractHint);
        gogRow.add(extractGogBtn);
        gogRow.add(Box.createVerticalStrut(4));
        gogRow.add(innoextractHint);
        gc.gridx = 1;
        gc.gridy = 3;
        gc.gridwidth = 2;
        gc.weightx = 1.0;
        gc.fill = GridBagConstraints.HORIZONTAL;
        form.add(gogRow, gc);

        // 第 4 列：儲存按鈕與簡短說明
        JPanel saveRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        themedPanels.add(saveRow);
        JButton saveSettingsBtn = new JButton("儲存路徑設定");
        saveSettingsBtn.addActionListener(e -> saveAllSettings());
        saveRow.add(saveSettingsBtn);
        gc.gridx = 1;
        gc.gridy = 4;
        gc.gridwidth = 2;
        gc.weightx = 1.0;
        gc.fill = GridBagConstraints.HORIZONTAL;
        form.add(saveRow, gc);

        wrapper.add(form, BorderLayout.NORTH);
        return wrapper;
    }

    private void addFormLabel(JPanel form, GridBagConstraints gc, int row, String text) {
        JLabel label = new JLabel(text);
        primaryLabels.add(label);
        gc.gridx = 0;
        gc.gridy = row;
        gc.gridwidth = 1;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        form.add(label, gc);
    }

    private void addFormField(JPanel form, GridBagConstraints gc, int row, JTextField field) {
        field.setColumns(28);
        textFields.add(field);
        gc.gridx = 1;
        gc.gridy = row;
        gc.gridwidth = 1;
        gc.weightx = 1.0;
        gc.fill = GridBagConstraints.HORIZONTAL;
        form.add(field, gc);
    }

    private void configureTable(JTable table, StateTableCellRenderer renderer) {
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(24);
        table.setFillsViewportHeight(true);
        table.setDefaultRenderer(Object.class, renderer);
        table.getTableHeader().setReorderingAllowed(false);
    }

    private void loadSavedPaths() {
        String savedExec = settings != null ? settings.getString(KEY_EXECUTABLE, "") : "";
        if (savedExec.isBlank()) {
            Optional<Path> detected = OpenRct2Paths.detectExecutable();
            if (detected.isPresent()) {
                savedExec = detected.get().toString();
            }
        }
        execField.setText(savedExec);

        String savedDataDir = settings != null ? settings.getString(KEY_USER_DATA_DIR, "") : "";
        if (savedDataDir.isBlank()) {
            savedDataDir = OpenRct2Paths.defaultUserDataDir().toString();
        }
        userDataField.setText(savedDataDir);

        String savedRct2 = settings != null ? settings.getString(KEY_RCT2_DATA_PATH, "") : "";
        rct2DataField.setText(savedRct2);

        updateEnvIndicators();
    }

    private void updateEnvIndicators() {
        Path exec = parsePath(execField.getText());
        OpenRct2Paths.ExecutableCheck execCheck = OpenRct2Paths.checkExecutable(exec, os);
        boolean execReady = execCheck.ready();
        boolean execMissing = exec == null || !Files.exists(exec);
        execBadge.setText(execReady ? "已就緒" : (execMissing ? "未找到" : "不可用"));
        execBadge.setToolTipText(execReady || exec == null ? null : execCheck.message());
        execBadge.setForeground(StateColors.resolve(
                execReady ? StateColor.SUCCESS : StateColor.WARNING, theme.background()));

        Optional<Path> inno = OpenRct2Paths.detectInnoextract();
        if (inno.isPresent()) {
            innoextractHint.setText("已偵測到 innoextract：" + inno.get());
        } else {
            innoextractHint.setText(GogExtractor.installHint(os));
        }

        Path userData = currentUserDataDir();
        saveDirHint.setText("存檔目錄：" + OpenRct2Paths.saveDir(userData));
        pluginDirHint.setText("插件目錄：" + OpenRct2Paths.pluginDir(userData));
    }

    private Path currentUserDataDir() {
        Path p = parsePath(userDataField.getText());
        return p != null ? p : OpenRct2Paths.defaultUserDataDir();
    }

    private static Path parsePath(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Paths.get(raw.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private void autoDetectExecutable() {
        Optional<Path> detected = OpenRct2Paths.detectExecutable();
        if (detected.isPresent()) {
            execField.setText(detected.get().toString());
            saveExecutablePath();
            setStatus("已自動偵測到 OpenRCT2：" + detected.get(), StateColor.SUCCESS);
        } else {
            updateEnvIndicators();
            setStatus("未在預設路徑偵測到 OpenRCT2，請點「瀏覽...」手動指定執行檔", StateColor.WARNING);
        }
    }

    private void saveExecutablePath() {
        persistSetting(KEY_EXECUTABLE, execField.getText().trim());
        updateEnvIndicators();
        Path exec = parsePath(execField.getText());
        if (exec != null) {
            OpenRct2Paths.ExecutableCheck check = OpenRct2Paths.checkExecutable(exec, os);
            if (!check.ready()) {
                setStatus(check.message(), StateColor.WARNING);
            }
        }
    }

    private void saveUserDataPath() {
        persistSetting(KEY_USER_DATA_DIR, userDataField.getText().trim());
        updateEnvIndicators();
        refreshAll();
    }

    private void saveRct2DataPath() {
        persistSetting(KEY_RCT2_DATA_PATH, rct2DataField.getText().trim());
    }

    private void saveAllSettings() {
        saveExecutablePath();
        saveUserDataPath();
        saveRct2DataPath();
        setStatus("已儲存路徑設定", StateColor.SUCCESS);
    }

    private void persistSetting(String key, String value) {
        if (settings == null) {
            return;
        }
        try {
            if (value == null || value.isBlank()) {
                settings.remove(key);
            } else {
                settings.putString(key, value);
            }
        } catch (IOException ex) {
            logger.accept("[OpenRCT2] 寫入設定失敗：" + ex.getMessage());
            setStatus("寫入設定失敗：" + ex.getMessage(), StateColor.FAIL);
        }
    }

    private void applyRct2PathToConfigIni() {
        Path rct2Dir = parsePath(rct2DataField.getText());
        if (rct2Dir == null) {
            setStatus("請先輸入或選擇 RCT2 原版素材資料夾", StateColor.WARNING);
            return;
        }
        saveRct2DataPath();
        Path ini = OpenRct2Paths.configIni(currentUserDataDir());
        try {
            OpenRct2Paths.applyRct2DataPathToConfigIni(ini, rct2Dir);
            logger.accept("[OpenRCT2] 已寫入 game_path 到 " + ini);
            setStatus("已將素材路徑寫入 " + ini, StateColor.SUCCESS);
        } catch (IOException ex) {
            logger.accept("[OpenRCT2] 寫入 config.ini 失敗：" + ex.getMessage());
            setStatus("寫入 config.ini 失敗：" + ex.getMessage(), StateColor.FAIL);
        }
    }

    private void extractGogInstaller() {
        Optional<Path> inno = OpenRct2Paths.detectInnoextract();
        if (inno.isEmpty()) {
            String hint = GogExtractor.installHint(os);
            innoextractHint.setText(hint);
            setStatus(hint, StateColor.WARNING);
            return;
        }
        JFileChooser exeChooser = new JFileChooser();
        exeChooser.setDialogTitle("選擇 GOG RCT2 安裝檔（.exe）");
        exeChooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        exeChooser.setFileFilter(new FileNameExtensionFilter("GOG Windows 安裝檔 (*.exe)", "exe"));
        if (exeChooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path installer = exeChooser.getSelectedFile().toPath();

        JFileChooser outChooser = new JFileChooser();
        outChooser.setDialogTitle("選擇解出素材的目標資料夾");
        outChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        Path currentRct2 = parsePath(rct2DataField.getText());
        if (currentRct2 != null && Files.isDirectory(currentRct2)) {
            outChooser.setCurrentDirectory(currentRct2.toFile());
        }
        if (outChooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path outputDir = outChooser.getSelectedFile().toPath();

        extractGogBtn.setEnabled(false);
        setStatus("正在使用 innoextract 解出 GOG 素材，請稍候...", StateColor.NEUTRAL);
        Path innoBin = inno.get();

        background.run(
                () -> GogExtractor.extract(innoBin, installer, outputDir),
                result -> {
                    extractGogBtn.setEnabled(true);
                    Path dataDir = result.rct2DataDir();
                    rct2DataField.setText(dataDir.toString());
                    saveRct2DataPath();
                    logger.accept("[OpenRCT2] GOG 素材解出完成：" + dataDir);
                    setStatus("GOG 素材解出完成，已自動填入：" + dataDir, StateColor.SUCCESS);
                },
                err -> {
                    extractGogBtn.setEnabled(true);
                    logger.accept("[OpenRCT2] GOG 素材解出失敗：" + err.getMessage());
                    setStatus("解出失敗：" + err.getMessage(), StateColor.FAIL);
                }
        );
    }

    private void browseFile(JTextField targetField, String title, int selectionMode,
                            FileNameExtensionFilter filter, Runnable onChosen) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setFileSelectionMode(selectionMode);
        if (targetField == execField && os == OpenRct2Paths.OsKind.MAC) {
            // macOS 的 OpenRCT2.app 是資料夾，只列檔案會選不到，所以連資料夾一起列出。
            chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        }
        if (filter != null) {
            chooser.setFileFilter(filter);
        }
        Path existing = parsePath(targetField.getText());
        if (existing != null) {
            File f = existing.toFile();
            if (f.isDirectory()) {
                chooser.setCurrentDirectory(f);
            } else if (f.getParentFile() != null && f.getParentFile().isDirectory()) {
                chooser.setCurrentDirectory(f.getParentFile());
            }
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            targetField.setText(chooser.getSelectedFile().getAbsolutePath());
            if (onChosen != null) {
                onChosen.run();
            }
        }
    }

    public void refreshAll() {
        refreshSaves();
        refreshJsPlugins();
        updateEnvIndicators();
    }

    public void refreshSaves() {
        Path saveDir = OpenRct2Paths.saveDir(currentUserDataDir());
        saveDirHint.setText("存檔目錄：" + saveDir);
        try {
            List<ParkSaveManager.ParkSaveEntry> entries = ParkSaveManager.listSaves(saveDir);
            saveModel.setEntries(entries);
            if (!Files.isDirectory(saveDir)) {
                setStatus("尚無存檔目錄：" + saveDir + "（請先啟動一次 OpenRCT2 或調整資料目錄）", StateColor.NEUTRAL);
            } else {
                setStatus("已載入 " + entries.size() + " 個樂園存檔", StateColor.NEUTRAL);
            }
        } catch (IOException ex) {
            logger.accept("[OpenRCT2] 掃描存檔失敗：" + ex.getMessage());
            setStatus("掃描存檔失敗：" + ex.getMessage(), StateColor.FAIL);
        }
    }

    public void refreshJsPlugins() {
        Path pluginDir = OpenRct2Paths.pluginDir(currentUserDataDir());
        pluginDirHint.setText("插件目錄：" + pluginDir);
        try {
            List<JsPluginManager.JsPluginEntry> entries = JsPluginManager.listPlugins(pluginDir);
            jsModel.setEntries(entries);
        } catch (IOException ex) {
            logger.accept("[OpenRCT2] 掃描 JS 插件失敗：" + ex.getMessage());
            setStatus("掃描 JS 插件失敗：" + ex.getMessage(), StateColor.FAIL);
        }
    }

    private void launchSelectedOrMainMenu() {
        Path exec = parsePath(execField.getText());
        OpenRct2Paths.ExecutableCheck execCheck = OpenRct2Paths.checkExecutable(exec, os);
        if (!execCheck.ready()) {
            String reason = exec == null
                    ? "找不到 OpenRCT2 執行檔，請先至「環境與路徑」分頁設定"
                    : execCheck.message();
            setStatus(reason, StateColor.WARNING);
            return;
        }
        exec = execCheck.launchPath();
        int row = saveTable.getSelectedRow();
        Path saveFile = row >= 0 ? saveModel.entryAt(row).path() : null;
        Path userData = parsePath(userDataField.getText());
        Path rct2Data = parsePath(rct2DataField.getText());

        List<String> cmd = OpenRct2Paths.buildLaunchCommand(exec, userData, rct2Data, saveFile);
        try {
            new ProcessBuilder(cmd).start();
            String label = saveFile != null ? saveFile.getFileName().toString() : "主選單";
            logger.accept("[OpenRCT2] 啟動：" + String.join(" ", cmd));
            setStatus("已啟動 OpenRCT2（" + label + "）", StateColor.SUCCESS);
        } catch (IOException ex) {
            logger.accept("[OpenRCT2] 啟動失敗：" + ex.getMessage());
            setStatus("啟動 OpenRCT2 失敗：" + ex.getMessage(), StateColor.FAIL);
        }
    }

    private void backupSelectedSave() {
        int row = saveTable.getSelectedRow();
        if (row < 0) {
            setStatus("請先在清單選取要備份的樂園存檔", StateColor.WARNING);
            return;
        }
        ParkSaveManager.ParkSaveEntry entry = saveModel.entryAt(row);
        Path saveDir = OpenRct2Paths.saveDir(currentUserDataDir());
        try {
            Path backup = ParkSaveManager.backupSave(entry.path(), saveDir, Instant.now(), ZoneId.systemDefault());
            logger.accept("[OpenRCT2] 已備份存檔至 " + backup);
            setStatus("已備份存檔：" + backup.getFileName(), StateColor.SUCCESS);
        } catch (IOException ex) {
            logger.accept("[OpenRCT2] 備份存檔失敗：" + ex.getMessage());
            setStatus("備份失敗：" + ex.getMessage(), StateColor.FAIL);
        }
    }

    private void toggleSelectedJsPlugin() {
        int row = jsTable.getSelectedRow();
        if (row < 0) {
            setStatus("請先在清單選取要切換的 JS 插件", StateColor.WARNING);
            return;
        }
        JsPluginManager.JsPluginEntry entry = jsModel.entryAt(row);
        try {
            JsPluginManager.toggle(entry);
            String stateText = entry.enabled() ? STATUS_DISABLED : STATUS_ENABLED;
            logger.accept("[OpenRCT2] JS 插件 " + entry.displayName() + " 已切換為" + stateText);
            refreshJsPlugins();
            setStatus(entry.displayName() + " 已切換為" + stateText, StateColor.SUCCESS);
        } catch (IOException ex) {
            logger.accept("[OpenRCT2] 切換 JS 插件失敗：" + ex.getMessage());
            setStatus("切換失敗：" + ex.getMessage(), StateColor.FAIL);
        }
    }

    public void applyTheme(PluginTheme newTheme) {
        if (newTheme == null) {
            return;
        }
        this.theme = newTheme;
        Runnable apply = () -> {
            Color bg = theme.background();
            Color fg = theme.foreground();
            Color fieldBg = theme.fieldBackground();
            Color selBg = theme.selectionBackground();
            Color selFg = theme.selectionForeground();
            Color muted = theme.secondaryForeground();

            for (JPanel p : themedPanels) {
                p.setBackground(bg);
            }
            for (JLabel l : primaryLabels) {
                l.setForeground(fg);
            }
            for (JLabel l : secondaryLabels) {
                l.setForeground(muted);
            }
            for (JTextField f : textFields) {
                f.setBackground(fieldBg);
                f.setForeground(fg);
                f.setCaretColor(fg);
            }
            for (JTable t : new JTable[]{saveTable, jsTable}) {
                t.setBackground(fieldBg);
                t.setForeground(fg);
                t.setSelectionBackground(selBg);
                t.setSelectionForeground(selFg);
            }
            tabs.setBackground(bg);
            tabs.setForeground(fg);
            updateEnvIndicators();
            applyStatusColor();
            repaint();
        };
        if (SwingUtilities.isEventDispatchThread()) {
            apply.run();
        } else {
            SwingUtilities.invokeLater(apply);
        }
    }

    private void setStatus(String text, StateColor state) {
        statusLabel.setText(text);
        statusState = state != null ? state : StateColor.NEUTRAL;
        applyStatusColor();
    }

    private void applyStatusColor() {
        Color bg = theme.background();
        if (statusState == StateColor.NEUTRAL) {
            statusLabel.setForeground(theme.secondaryForeground());
        } else {
            statusLabel.setForeground(StateColors.resolve(statusState, bg));
        }
    }

    // 供測試檢查表格與狀態用
    JTable saveTable() {
        return saveTable;
    }

    JTable jsTable() {
        return jsTable;
    }

    String statusText() {
        return statusLabel.getText();
    }

    private static final class SaveTableModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"檔案名稱", "大小", "最後修改時間"};
        private final ZoneId zone = ZoneId.systemDefault();
        private List<ParkSaveManager.ParkSaveEntry> entries = new ArrayList<>();

        void setEntries(List<ParkSaveManager.ParkSaveEntry> next) {
            this.entries = new ArrayList<>(next);
            fireTableDataChanged();
        }

        ParkSaveManager.ParkSaveEntry entryAt(int row) {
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
            ParkSaveManager.ParkSaveEntry e = entries.get(rowIndex);
            switch (columnIndex) {
                case 0:
                    return e.fileName();
                case 1:
                    return e.formattedSize();
                case 2:
                    return e.formattedModified(zone);
                default:
                    return "";
            }
        }
    }

    private static final class JsPluginTableModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"插件名稱", "狀態", "大小"};
        private List<JsPluginManager.JsPluginEntry> entries = new ArrayList<>();

        void setEntries(List<JsPluginManager.JsPluginEntry> next) {
            this.entries = new ArrayList<>(next);
            fireTableDataChanged();
        }

        JsPluginManager.JsPluginEntry entryAt(int row) {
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
            JsPluginManager.JsPluginEntry e = entries.get(rowIndex);
            switch (columnIndex) {
                case 0:
                    return e.displayName();
                case 1:
                    return e.enabled() ? STATUS_ENABLED : STATUS_DISABLED;
                case 2:
                    return e.formattedSize();
                default:
                    return "";
            }
        }
    }
}
