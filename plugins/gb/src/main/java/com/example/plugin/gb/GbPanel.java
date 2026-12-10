package com.example.plugin.gb;

import com.example.plugin.PluginSettings;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * GB／GBC 模擬器分頁（#1668）。選 .gb／.gbc 或 ZIP 就開始玩；電池存檔放外掛資料夾，可同步到雲端存檔槽，
 * 遊戲本身也能放進私人雲端遊戲庫（#1665）。
 *
 * <p>辦公室低調：預設靜音、不跳窗、不搶焦點（只有點畫面才拿鍵盤）；分頁看不到或主視窗失去焦點就暫停，
 * 點畫面或按 P 繼續。外掛停止時結束模擬器並寫回存檔。
 */
final class GbPanel extends JPanel {

    static final String KEY_SOUND = "sound";
    static final String KEY_SOURCE = "source";
    static final String KEY_PROFILE = "cloud.profile";
    static final String KEY_CLOUD_LOCAL = "cloud.local.";
    static final String KEY_CLOUD_REMOTE = "cloud.remote.";
    static final String HINT = "點畫面開始操作　方向鍵／WASD 移動　Z/J＝A　X/K＝B　Enter＝Start　Shift/Backspace＝Select　P 暫停";
    static final String IDLE_TEXT = "選擇 .gb／.gbc ROM 或 ZIP 開始玩\n也可以從下方的雲端遊戲庫開啟";
    static final String PAUSED_OVERLAY = "已暫停，點畫面繼續";
    static final String TIP_CLOUD_OFF = "需要先在「設定 → 連線」啟用雲端連線";
    static final String TIP_PROFILE = "存檔槽名稱（預設 default）。同事各用各的名稱就不會互相覆蓋；"
            + "在另一台電腦輸入同一個名稱就能接著玩。可以用中文。";
    static final String TIP_LIBRARY = "傳一次 ROM 到自己的伺服器，每台電腦直接從雲端開啟（下載過的會留在本機，沒更新就不重抓）";
    static final String LIBRARY_OFFLINE = "雲端連不上，只列出本機已下載的遊戲";
    static final long DELETE_ARM_MS = 4000;

    /** 背景工作（外掛裡用核心的 runInBackground，測試裡可以換成同步執行）。 */
    interface Background {
        <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError);
    }

    private final Path dataDir;
    private final PluginSettings settings;
    private final Consumer<String> log;
    private final Background background;
    private final SaveRemote remote;
    private final GameRemote games;

    private final GbScreen screen = new GbScreen();
    private final GbKeys keys = new GbKeys();
    private final GbSound sound = new GbSound();
    final JLabel sourceLabel = new JLabel("尚未選擇 ROM");
    final JLabel statusLabel = new JLabel(" ");
    final JCheckBox soundBox = new JCheckBox("音效");
    final CandyButton openButton = new CandyButton("選擇 ROM…", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton pauseButton = new CandyButton("暫停", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton stopButton = new CandyButton("結束", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton uploadButton = new CandyButton("上傳進度", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton pullButton = new CandyButton("下載進度", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel profileLabel = new JLabel("存檔槽");
    final JTextField profileField = new JTextField(8);

    final JLabel libraryLabel = new JLabel("雲端遊戲庫");
    final JComboBox<GameRemote.Game> gameBox = new JComboBox<>();
    final CandyButton cloudOpenButton = new CandyButton("從雲端開啟", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton cloudUploadButton = new CandyButton("上傳目前 ROM", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton cloudDeleteButton = new CandyButton("刪除", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel libraryStatus = new JLabel(" ");
    private final JPanel libraryRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));

    private Path source;
    private String romKey;
    private GbEngine engine;
    private SramBattery battery;
    private int generation;
    private boolean userPaused;
    private boolean hostPaused = true;
    private boolean disposed;
    private boolean syncing;
    private boolean played;
    private String savedProfile;

    private boolean libraryLoaded;
    private boolean libraryBusy;
    private boolean libraryOnline;
    private long libraryRefreshedAt;
    private String deleteArmedId;
    private long deleteArmedAt;
    private volatile int lastPercent = -1;

    private Window window;
    private final WindowFocusListener windowFocus = new WindowAdapter() {
        @Override
        public void windowLostFocus(WindowEvent e) {
            hostPause("主視窗不在前景，已暫停");
        }
    };

    GbPanel(Path dataDir, PluginSettings settings, Consumer<String> log, Background background) {
        this(dataDir, settings, log, background, SaveRemote.NONE, GameRemote.NONE);
    }

    GbPanel(Path dataDir, PluginSettings settings, Consumer<String> log, Background background, SaveRemote remote,
            GameRemote games) {
        super(new BorderLayout(6, 6));
        this.dataDir = dataDir;
        this.settings = settings;
        this.log = log == null ? s -> { } : log;
        this.background = background;
        this.remote = remote == null ? SaveRemote.NONE : remote;
        this.games = games == null ? GameRemote.NONE : games;
        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        Font font = UiFonts.chinesePlain(13);
        Font small = UiFonts.chinesePlain(12);
        sourceLabel.setFont(font);
        sourceLabel.setForeground(CandyTheme.MUTED);
        statusLabel.setFont(font);
        statusLabel.setForeground(CandyTheme.INK);
        soundBox.setFont(font);
        soundBox.setOpaque(false);
        soundBox.setFocusable(false);
        soundBox.setToolTipText("預設關閉");
        soundBox.setSelected(settings != null && settings.getBoolean(KEY_SOUND, false));
        sound.setEnabled(soundBox.isSelected());
        soundBox.addActionListener(e -> soundChanged());
        for (CandyButton b : new CandyButton[] {openButton, pauseButton, stopButton, uploadButton, pullButton}) {
            b.setFocusable(false);
        }
        uploadButton.setFont(small);
        pullButton.setFont(small);
        profileLabel.setForeground(CandyTheme.MUTED);

        JPanel pick = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        pick.setOpaque(false);
        pick.add(openButton);
        pick.add(sourceLabel);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        controls.setOpaque(false);
        controls.add(profileLabel);
        controls.add(profileField);
        controls.add(uploadButton);
        controls.add(pullButton);
        controls.add(soundBox);
        controls.add(pauseButton);
        controls.add(stopButton);
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setOpaque(false);
        top.add(pick, BorderLayout.CENTER);
        top.add(controls, BorderLayout.EAST);
        JPanel north = new JPanel(new BorderLayout(0, 4));
        north.setOpaque(false);
        north.add(top, BorderLayout.CENTER);
        north.add(buildLibraryRow(small), BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);

        screen.setFont(font);
        screen.setPlaceholder(IDLE_TEXT);
        screen.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        add(screen, BorderLayout.CENTER);

        JLabel hint = new JLabel(HINT);
        hint.setFont(small);
        hint.setForeground(CandyTheme.MUTED);
        JPanel bottom = new JPanel(new BorderLayout(6, 0));
        bottom.setOpaque(false);
        bottom.add(statusLabel, BorderLayout.CENTER);
        bottom.add(hint, BorderLayout.EAST);
        add(bottom, BorderLayout.SOUTH);

        openButton.addActionListener(e -> chooseRom());
        pauseButton.addActionListener(e -> togglePause());
        stopButton.addActionListener(e -> stopGame(false));
        uploadButton.addActionListener(e -> uploadProgress(false));
        pullButton.addActionListener(e -> pullProgress());
        initProfileField();

        screen.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                screen.requestFocusInWindow();
                resumeFromClick();
            }
        });
        screen.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == GbKeys.PAUSE_KEY) {
                    togglePause();
                    e.consume();
                } else if (keys.press(e.getKeyCode())) {
                    e.consume();
                }
            }

            @Override
            public void keyReleased(KeyEvent e) {
                if (keys.release(e.getKeyCode())) {
                    e.consume();
                }
            }
        });
        screen.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                keys.releaseAll();
            }
        });
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (!isShowing()) {
                    hostPause("分頁不在前景，已暫停");
                } else if (games.available() && (!libraryLoaded
                        || (!libraryOnline && System.currentTimeMillis() - libraryRefreshedAt > 60_000))) {
                    refreshLibrary();
                }
                updateButtons();
            }
            if ((e.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0) {
                bindWindow(isDisplayable() ? SwingUtilities.getWindowAncestor(this) : null);
            }
        });
        updateButtons();
        restoreSource();
    }

    private void bindWindow(Window w) {
        if (window == w) {
            return;
        }
        if (window != null) {
            window.removeWindowFocusListener(windowFocus);
        }
        window = w;
        if (window != null) {
            window.addWindowFocusListener(windowFocus);
        }
    }

    // ---- 開啟 ROM ----

    private void restoreSource() {
        String last = settings == null ? null : settings.getString(KEY_SOURCE, null);
        if (last == null || last.isEmpty()) {
            return;
        }
        Path p = Paths.get(last);
        if (Files.isRegularFile(p) && RomFiles.isSupported(p)) {
            source = p;
            romKey = RomFiles.romKey(p);
            sourceLabel.setText("上次：" + p.getFileName() + "（點畫面或按「選擇 ROM…」開始）");
            sourceLabel.setToolTipText(p.toString());
            screen.setPlaceholder("上次玩的是 " + p.getFileName() + "\n點這裡繼續玩");
            updateButtons();
        }
    }

    private void chooseRom() {
        JFileChooser fc = new JFileChooser();
        String last = settings == null ? null : settings.getString(KEY_SOURCE, null);
        if (last != null && !last.isEmpty()) {
            File f = new File(last);
            fc.setCurrentDirectory(f.isDirectory() ? f : f.getParentFile());
        }
        fc.setDialogTitle("選擇 GB／GBC ROM");
        fc.setFileSelectionMode(JFileChooser.FILES_ONLY);
        fc.setFileFilter(new FileNameExtensionFilter("GB／GBC ROM（.gb、.gbc、.zip）", "gb", "gbc", "zip"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && fc.getSelectedFile() != null) {
            openRom(fc.getSelectedFile().toPath(), true);
        }
    }

    /** 讀 ROM（背景）並開始玩；原本在玩的遊戲先結束並寫回存檔。 */
    void openRom(Path file, boolean remember) {
        if (disposed || file == null) {
            return;
        }
        GbEngine old = detachEngine();
        SramBattery oldBattery = battery;
        String oldKey = romKey;
        boolean autoUpload = old != null && played;
        int gen = ++generation;
        String key = RomFiles.romKey(file);
        Path sav = GbCloudSaves.savFile(dataDir, key);
        status("正在讀取 " + file.getFileName() + "…");
        background.run(() -> {
            shutdown(old, oldBattery);
            RomFiles.Rom rom = RomFiles.load(file);
            SramBattery b = new SramBattery(sav);
            GbEngine e = new GbEngine(rom.bytes, b, screen, keys, sound);
            return new Object[] {rom, b, e};
        }, r -> {
            if (gen != generation || disposed) {
                shutdown((GbEngine) r[2], (SramBattery) r[1]);
                return;
            }
            if (autoUpload && oldKey != null) {
                autoUploadFor(oldKey);
            }
            begin(file, key, (RomFiles.Rom) r[0], (SramBattery) r[1], (GbEngine) r[2]);
            if (remember) {
                remember(file);
            }
        }, err -> {
            if (gen == generation) {
                status("無法開啟 ROM：" + message(err));
                log.accept("GB 模擬器：無法開啟 " + file.getFileName() + "：" + err);
                updateButtons();
            }
        });
    }

    private void begin(Path file, String key, RomFiles.Rom rom, SramBattery b, GbEngine e) {
        source = file;
        romKey = key;
        battery = b;
        engine = e;
        played = true;
        userPaused = false;
        String title = rom.title().isEmpty() ? rom.entryName : rom.title();
        sourceLabel.setText(file.getFileName() + (title.isEmpty() ? "" : "　" + title)
                + (e.cartridge().isGbc() ? "（GBC）" : "（GB）"));
        sourceLabel.setToolTipText(file.toString());
        screen.setOverlay(null);
        screen.setPlaceholder("");
        int gen = generation;
        e.setPaused(hostPaused || userPaused);
        e.start(err -> SwingUtilities.invokeLater(() -> onEnded(gen, e, err)));
        status(hostPaused ? "已載入，點畫面開始" : "執行中" + (e.cartridge().hasBattery() ? "（會自動存檔）" : ""));
        if (hostPaused) {
            screen.setOverlay("點畫面開始");
        }
        updateButtons();
    }

    private void onEnded(int gen, GbEngine e, Throwable err) {
        if (err != null) {
            log.accept("GB 模擬器停止：" + err);
        }
        if (engine != e) {
            return;
        }
        if (err != null) {
            status("模擬器停止：" + message(err));
            stopGame(false);
        }
    }

    private void remember(Path file) {
        if (settings == null) {
            return;
        }
        try {
            settings.putString(KEY_SOURCE, file.toAbsolutePath().toString());
        } catch (IOException e) {
            log.accept("GB 模擬器：無法儲存設定：" + e.getMessage());
        }
    }

    // ---- 生命週期 ----

    private GbEngine detachEngine() {
        GbEngine e = engine;
        engine = null;
        return e;
    }

    /** 停止模擬器並寫回 SRAM（呼叫端決定在哪個執行緒）。 */
    void shutdown(GbEngine e, SramBattery b) {
        if (e != null) {
            e.stop(3000);
        }
        if (b != null) {
            try {
                if (b.flushNow()) {
                    log.accept("GB 模擬器：已寫入存檔 " + b.file().getFileName());
                }
            } catch (IOException ex) {
                log.accept("GB 模擬器：存檔寫入失敗：" + ex.getMessage());
            }
        }
    }

    /** 結束遊戲。{@code wait} 為 true 時在這個執行緒等它收尾（外掛停止時用）。 */
    void stopGame(boolean wait) {
        generation++;
        GbEngine e = detachEngine();
        SramBattery b = battery;
        String key = romKey;
        userPaused = false;
        screen.setOverlay(null);
        screen.setPlaceholder(disposed ? "" : IDLE_TEXT);
        if (e != null) {
            boolean upload = played && !disposed;
            played = false;
            if (wait) {
                shutdown(e, b);
            } else {
                background.run(() -> {
                    shutdown(e, b);
                    return Boolean.TRUE;
                }, done -> {
                    if (upload) {
                        autoUploadFor(key);
                    }
                }, null);
            }
            status("已結束（存檔已寫回）");
        }
        updateButtons();
    }

    /** 外掛停止或 App 關閉。 */
    void dispose() {
        disposed = true;
        bindWindow(null);
        stopGame(true);
    }

    /** 分頁看不到或主視窗失去焦點：暫停並把存檔寫回硬碟（不連網）。 */
    void hostPause(String why) {
        boolean wasRunning = engine != null && !hostPaused && !userPaused;
        hostPaused = true;
        applyPause();
        keys.releaseAll();
        if (engine != null && wasRunning) {
            status(why);
            screen.setOverlay(PAUSED_OVERLAY);
            flushInBackground();
        }
        updateButtons();
    }

    /** 點畫面：拿焦點並繼續（使用者按的暫停也一起解除）。沒在玩但有上次的 ROM 就直接開。 */
    void resumeFromClick() {
        if (engine == null) {
            if (source != null && Files.isRegularFile(source)) {
                hostPaused = false;
                openRom(source, false);
            }
            return;
        }
        hostPaused = false;
        userPaused = false;
        applyPause();
        screen.setOverlay(null);
        status("執行中");
        updateButtons();
    }

    void togglePause() {
        if (engine == null) {
            return;
        }
        if (userPaused || hostPaused) {
            resumeFromClick();
            return;
        }
        userPaused = true;
        applyPause();
        screen.setOverlay("已暫停（按 P 或點畫面繼續）");
        status("已暫停");
        flushInBackground();
        updateButtons();
    }

    private void applyPause() {
        GbEngine e = engine;
        if (e != null) {
            e.setPaused(hostPaused || userPaused);
        }
    }

    private void flushInBackground() {
        SramBattery b = battery;
        if (b == null || !b.isDirty()) {
            return;
        }
        background.run(() -> b.flushNow(), null, err -> log.accept("GB 模擬器：存檔寫入失敗：" + message(err)));
    }

    private void soundChanged() {
        boolean on = soundBox.isSelected();
        sound.setEnabled(on);
        if (settings != null) {
            try {
                settings.putBoolean(KEY_SOUND, on);
            } catch (IOException e) {
                log.accept("GB 模擬器：無法儲存設定：" + e.getMessage());
            }
        }
        status(on ? "音效已開啟" : "已靜音");
    }

    private void updateButtons() {
        boolean running = engine != null;
        pauseButton.setEnabled(running);
        pauseButton.setText(running && (userPaused || hostPaused) ? "繼續" : "暫停");
        stopButton.setEnabled(running);
        boolean cloud = remote.available();
        boolean canSync = cloud && romKey != null && !syncing && !disposed;
        uploadButton.setEnabled(canSync);
        pullButton.setEnabled(canSync && !running);
        profileField.setEnabled(cloud && !syncing && !disposed);
        uploadButton.setToolTipText(cloud ? "把這片遊戲的電池存檔上傳到雲端存檔槽" : TIP_CLOUD_OFF);
        pullButton.setToolTipText(cloud ? "從雲端存檔槽下載這片遊戲的存檔（原本的存檔先備份；執行中不能下載）"
                : TIP_CLOUD_OFF);
        updateLibraryButtons();
    }

    // ---- 雲端存檔（存檔槽）----

    String profileName() {
        String t = profileField.getText();
        return t == null || t.trim().isEmpty() ? SaveRemote.DEFAULT_PROFILE : t.trim();
    }

    String syncKey(String slot) {
        String pk = SaveRemote.profileKey(profileName());
        return SaveRemote.DEFAULT_PROFILE.equals(pk) ? slot : pk + "/" + slot;
    }

    private void initProfileField() {
        profileField.setFont(UiFonts.chinesePlain(12));
        profileField.setToolTipText(TIP_PROFILE);
        profileLabel.setFont(UiFonts.chinesePlain(12));
        profileLabel.setToolTipText(TIP_PROFILE);
        profileLabel.setLabelFor(profileField);
        String saved = settings == null ? "" : settings.getString(KEY_PROFILE, "");
        profileField.setText(saved == null || saved.isBlank() ? SaveRemote.DEFAULT_PROFILE : saved);
        savedProfile = profileName();
        profileField.addActionListener(e -> profileChanged());
        profileField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                profileChanged();
            }
        });
    }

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
        String pk = SaveRemote.profileKey(name);
        status(pk.equals(name) ? "存檔槽：" + name : "存檔槽：" + name + "（雲端代號 " + pk + "）");
        updateButtons();
    }

    private String setting(String key) {
        return settings == null ? "" : settings.getString(key, "");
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
            log.accept("GB 模擬器：記不住雲端同步狀態：" + e.getMessage());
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
            status("雲端同步失敗：" + message(err));
            updateButtons();
        });
    }

    private void autoUploadFor(String key) {
        if (!disposed && key != null && remote.available()) {
            uploadFor(key, true);
        }
    }

    /** 上傳目前遊戲的存檔。 */
    void uploadProgress(boolean auto) {
        if (romKey == null) {
            status("請先開啟一片遊戲");
            return;
        }
        uploadFor(romKey, auto);
    }

    /**
     * 上傳某片遊戲的存檔。{@code auto}（結束或換遊戲時）：沒變就不傳；雲端在上次同步後被別台電腦改過就不覆蓋；
     * 沒開雲端時完全不出聲。
     */
    private void uploadFor(String key, boolean auto) {
        if (syncing || !remote.available()) {
            if (!auto) {
                status(syncing ? "正在同步雲端進度…" : TIP_CLOUD_OFF);
            }
            return;
        }
        String slot = GbCloudSaves.slotFor(key);
        String sk = syncKey(slot);
        SaveRemote r = remote.forProfile(profileName());
        Path sav = GbCloudSaves.savFile(dataDir, key);
        SramBattery live = key.equals(romKey) ? battery : null;
        String lastLocal = setting(KEY_CLOUD_LOCAL + sk);
        String lastRemote = setting(KEY_CLOUD_REMOTE + sk);
        if (!auto) {
            status("正在上傳進度…");
        }
        runCloud(() -> {
            if (live != null) {
                live.flushNow();
            }
            byte[] zip = GbCloudSaves.bundle(sav, key);
            if (zip == null) {
                return auto ? null : "這片遊戲還沒有存檔";
            }
            String localSha = GbCloudSaves.fileSha(sav);
            if (auto) {
                if (localSha.equals(lastLocal)) {
                    return null;
                }
                SaveRemote.Meta cur = r.info(slot);
                if (cur != null && !lastRemote.isEmpty() && !cur.sha256.equals(lastRemote)) {
                    return "雲端進度已被其他電腦更新，這次沒有自動上傳（可手動「上傳進度」覆蓋）";
                }
            }
            SaveRemote.Meta m = r.upload(slot, zip);
            rememberSync(sk, localSha, m.sha256);
            log.accept("GB 模擬器：已上傳雲端進度 " + slot);
            return "進度已上傳到雲端";
        });
    }

    /** 下載雲端存檔覆蓋本機（舊檔先備份）。執行中不能下載。 */
    void pullProgress() {
        if (romKey == null || syncing || engine != null || !remote.available()) {
            status(romKey == null ? "請先開啟一片遊戲" : syncing ? "正在同步雲端進度…"
                    : engine != null ? "請先結束遊戲再下載進度" : TIP_CLOUD_OFF);
            return;
        }
        String key = romKey;
        String slot = GbCloudSaves.slotFor(key);
        String sk = syncKey(slot);
        SaveRemote r = remote.forProfile(profileName());
        Path sav = GbCloudSaves.savFile(dataDir, key);
        Path backups = dataDir.resolve(GbCloudSaves.BACKUP_DIR);
        status("正在下載進度…");
        runCloud(() -> {
            byte[] zip = r.download(slot);
            if (zip == null) {
                return "雲端還沒有這片遊戲的進度";
            }
            byte[] data = GbCloudSaves.extract(zip);
            GbCloudSaves.restore(data, sav, backups);
            rememberSync(sk, GbCloudSaves.sha256(data), GbCloudSaves.sha256(zip));
            log.accept("GB 模擬器：已從雲端還原進度 " + slot);
            return "已從雲端還原進度（原本的存檔已備份）";
        });
    }

    // ---- 私人雲端遊戲庫（#1665，平台 gb）----

    private JPanel buildLibraryRow(Font small) {
        libraryRow.setOpaque(false);
        libraryLabel.setFont(UiFonts.chineseBold(12));
        libraryLabel.setToolTipText(TIP_LIBRARY);
        gameBox.setFont(small);
        gameBox.setFocusable(false);
        gameBox.setPrototypeDisplayValue(new GameRemote.Game("x", "神奇寶貝 水晶版（GBC）", "gbc", 0, "", 0));
        gameBox.setToolTipText(TIP_LIBRARY);
        gameBox.addActionListener(e -> {
            deleteArmedId = null;
            cloudDeleteButton.setText("刪除");
            updateLibraryButtons();
        });
        for (CandyButton b : new CandyButton[] {cloudOpenButton, cloudUploadButton, cloudDeleteButton}) {
            b.setFont(small);
            b.setFocusable(false);
        }
        cloudOpenButton.setToolTipText("下載（本機已有最新版就直接開）並開始玩");
        cloudUploadButton.setToolTipText("把目前的 ROM 或 ZIP 上傳到雲端遊戲庫");
        cloudDeleteButton.setToolTipText("從雲端遊戲庫刪除（再按一次確認）");
        libraryStatus.setFont(small);
        libraryStatus.setForeground(CandyTheme.MUTED);
        cloudOpenButton.addActionListener(e -> openFromCloud());
        cloudUploadButton.addActionListener(e -> uploadCurrentRom());
        cloudDeleteButton.addActionListener(e -> deleteSelected());
        libraryRow.add(libraryLabel);
        libraryRow.add(gameBox);
        libraryRow.add(cloudOpenButton);
        libraryRow.add(cloudUploadButton);
        libraryRow.add(cloudDeleteButton);
        libraryRow.add(libraryStatus);
        libraryRow.setVisible(games.available());
        return libraryRow;
    }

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
                log.accept("GB 模擬器：雲端遊戲庫連不上（改列本機快取）：" + message(e));
                return new Object[] {Boolean.FALSE, GbCloudGames.cachedGames(dir)};
            }
        }, r -> {
            libraryBusy = false;
            libraryOnline = (Boolean) r[0];
            @SuppressWarnings("unchecked")
            List<GameRemote.Game> list = (List<GameRemote.Game>) r[1];
            fillGames(list, keep);
            libraryStatus(libraryOnline ? (list.isEmpty() ? "雲端還沒有遊戲，可以先上傳目前的 ROM" : list.size() + " 款遊戲")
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

    /** 開啟選取的雲端遊戲：快取的 sha256 跟雲端一樣就直接開，否則背景串流下載後自動開始玩。 */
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
                Path cache = GbCloudGames.cacheFile(dir, g.id, g.ext);
                if (!Files.isRegularFile(cache)) {
                    throw new IOException("本機沒有這款遊戲的快取");
                }
                return new GbCloudGames.Local(cache, false);
            }
            return GbCloudGames.ensureLocal(games, g, dir, (done, total) -> progress("正在下載 " + g.name, done, total));
        }, local -> {
            libraryBusy = false;
            libraryStatus(local.downloaded ? "已下載 " + g.name : "本機已是最新版，直接開啟 " + g.name);
            log.accept("GB 模擬器：從雲端遊戲庫開啟 " + g.id + (local.downloaded ? "（已下載）" : "（快取命中）"));
            updateLibraryButtons();
            openRom(local.file, true);
        }, err -> {
            libraryBusy = false;
            libraryStatus("開啟失敗：" + message(err));
            updateLibraryButtons();
        });
    }

    /** 把目前的 ROM／ZIP 串流上傳到雲端遊戲庫（背景）。 */
    void uploadCurrentRom() {
        Path rom = source;
        if (rom == null || libraryBusy || disposed || !games.available()) {
            if (rom == null) {
                libraryStatus("請先開啟一片遊戲");
            }
            return;
        }
        String cached = GbCloudGames.cachedId(dataDir, rom);
        String id = cached != null ? cached : GameRemote.suggestId(rom.getFileName().toString());
        String file = rom.getFileName().toString();
        int dot = file.lastIndexOf('.');
        String name = cached != null && selectedGame() != null && cached.equals(selectedGame().id)
                ? selectedGame().name : (dot > 0 ? file.substring(0, dot) : file);
        String ext = dot > 0 ? file.substring(dot + 1).toLowerCase(Locale.ROOT) : "gb";
        libraryBusy = true;
        lastPercent = -1;
        libraryStatus("正在上傳 " + name + "…");
        updateLibraryButtons();
        Path dir = dataDir;
        background.run(() -> {
            if (!Files.isRegularFile(rom)) {
                throw new IOException("找不到 " + file);
            }
            GameRemote.Game up = games.upload(id, name, rom, (done, total) -> progress("正在上傳 " + name, done, total));
            if (cached == null) {
                Path cache = GbCloudGames.cacheFile(dir, up.id, up.ext.isEmpty() ? ext : up.ext);
                Files.createDirectories(cache.getParent());
                Files.copy(rom, cache, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            GbCloudGames.remember(dir, up.ext.isEmpty()
                    ? new GameRemote.Game(up.id, up.name, ext, up.sizeBytes, up.sha256, up.updatedAt) : up);
            return up;
        }, up -> {
            libraryBusy = false;
            log.accept("GB 模擬器：已上傳到雲端遊戲庫 " + up.id);
            fillGames(withGame(up), up.id);
            libraryStatus("已上傳 " + up.name + "（" + GbCloudGames.size(up.sizeBytes) + "）");
            updateLibraryButtons();
        }, err -> {
            libraryBusy = false;
            libraryStatus("上傳失敗：" + message(err));
            updateLibraryButtons();
        });
    }

    private List<GameRemote.Game> withGame(GameRemote.Game g) {
        List<GameRemote.Game> list = new ArrayList<>();
        for (int i = 0; i < gameBox.getItemCount(); i++) {
            GameRemote.Game x = gameBox.getItemAt(i);
            if (!x.id.equals(g.id)) {
                list.add(x);
            }
        }
        list.add(g);
        list.sort(Comparator.comparing((GameRemote.Game x) -> x.name.toLowerCase(Locale.ROOT)));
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
            GbCloudGames.forget(dir, g.id);
            return removed;
        }, removed -> {
            libraryBusy = false;
            gameBox.removeItem(g);
            libraryStatus(removed ? "已從雲端刪除 " + g.name : "雲端已經沒有 " + g.name);
            log.accept("GB 模擬器：已從雲端遊戲庫刪除 " + g.id);
            updateLibraryButtons();
        }, err -> {
            libraryBusy = false;
            libraryStatus("刪除失敗：" + message(err));
            updateLibraryButtons();
        });
    }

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
        cloudUploadButton.setEnabled(idle && libraryOnline && source != null);
        cloudDeleteButton.setEnabled(idle && libraryOnline && g != null);
    }

    private void libraryStatus(String text) {
        libraryStatus.setText(text == null || text.isEmpty() ? " " : text);
    }

    // ---- 共用 ----

    private void status(String text) {
        statusLabel.setText(text == null || text.isEmpty() ? " " : text);
    }

    private static String message(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null && c.getMessage() == null) {
            c = c.getCause();
        }
        return c.getMessage() != null ? c.getMessage() : c.getClass().getSimpleName();
    }

    // ---- 測試用 ----

    GbScreen screen() {
        return screen;
    }

    GbKeys keys() {
        return keys;
    }

    GbSound sound() {
        return sound;
    }

    GbEngine engine() {
        return engine;
    }

    SramBattery battery() {
        return battery;
    }

    String romKey() {
        return romKey;
    }

    String statusText() {
        return statusLabel.getText();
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

    boolean isHostPaused() {
        return hostPaused;
    }

    boolean isUserPaused() {
        return userPaused;
    }

    boolean syncing() {
        return syncing;
    }
}
