package com.example.plugin.doom;

import com.example.plugin.PluginSettings;
import com.example.ui.CandyButton;
import com.example.ui.CandyCheckBox;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Image;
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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Doom 分頁（#1644）。上方：開始／結束、選 WAD、下載 Freedoom、音效（預設關）；中間遊戲畫面；下方鍵位說明。
 *
 * <p>辦公室低調：不自動開始、不彈窗、不出聲；只有使用者點畫面或按「開始」時才把鍵盤焦點拿到畫面上
 * （同一個視窗裡）。分頁看不到或視窗失焦就暫停；看不到超過 {@link #IDLE_STOP_MS} 就整局結束、釋放資源。
 */
final class DoomPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    static final String KEY_WAD = "wad";
    /** 分頁藏起來超過這麼久就結束這局，釋放引擎記憶體。 */
    static final int IDLE_STOP_MS = 3 * 60 * 1000;

    static final String HINT_IDLE = "選好 WAD 後按「開始」\n（預設靜音，切走分頁會自動暫停）";
    static final String HINT_PAUSED = "已暫停\n點一下畫面繼續";
    static final String HINT_LOADING = "載入中…";

    private final Path dataDir;
    private final PluginSettings settings;
    private final Consumer<String> log;

    final GameView view = new GameView();
    final CandyButton startButton = new CandyButton("開始", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
    final CandyButton stopButton = new CandyButton("結束", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton chooseButton = new CandyButton("選擇 WAD…", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton downloadButton = new CandyButton("下載 Freedoom", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton cancelButton = new CandyButton("取消下載", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyCheckBox soundBox = new CandyCheckBox("音效（下次開始時套用）", false);
    final JLabel wadLabel = new JLabel();
    final JLabel statusLabel = new JLabel(" ");
    final JProgressBar progress = new JProgressBar(0, 1000);
    final JLabel legend = new JLabel(KeyMapper.LEGEND);

    private Path wad;
    private EngineSession session;
    private FreedoomDownloader downloader;
    private final Set<Integer> held = new HashSet<>();
    private final Timer idleStop = new Timer(IDLE_STOP_MS, e -> {
        if (!isShowing()) {
            stopGame();
        }
    });
    private Window window;
    private final WindowFocusListener windowFocus = new WindowAdapter() {
        @Override
        public void windowLostFocus(WindowEvent e) {
            pause();
        }
    };

    DoomPanel(Path dataDir, PluginSettings settings, Consumer<String> log) {
        super(new BorderLayout(0, 6));
        this.dataDir = dataDir;
        this.settings = settings;
        this.log = log == null ? s -> { } : log;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        idleStop.setRepeats(false);

        for (Component c : new Component[] {startButton, stopButton, chooseButton, downloadButton, cancelButton,
                soundBox}) {
            c.setFont(UiFonts.chinesePlain(12));
        }
        wadLabel.setFont(UiFonts.chinesePlain(12));
        statusLabel.setFont(UiFonts.chinesePlain(12));
        legend.setFont(UiFonts.chinesePlain(12));
        soundBox.setToolTipText("預設靜音；勾選後下一次按「開始」才會開啟音效");
        soundBox.setOpaque(false);
        progress.setVisible(false);
        progress.setStringPainted(true);
        cancelButton.setVisible(false);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttons.setOpaque(false);
        buttons.add(startButton);
        buttons.add(stopButton);
        buttons.add(chooseButton);
        buttons.add(downloadButton);
        buttons.add(cancelButton);
        buttons.add(soundBox);
        JPanel info = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        info.setOpaque(false);
        info.add(wadLabel);
        info.add(progress);
        info.add(statusLabel);
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setOpaque(false);
        top.add(buttons, BorderLayout.NORTH);
        top.add(info, BorderLayout.SOUTH);

        add(top, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);
        add(legend, BorderLayout.SOUTH);

        startButton.addActionListener(e -> start());
        stopButton.addActionListener(e -> stopGame());
        chooseButton.addActionListener(e -> chooseWad());
        downloadButton.addActionListener(e -> downloadFreedoom());
        cancelButton.addActionListener(e -> cancelDownload());

        view.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                view.requestFocusInWindow();
                if (session != null && session.isPaused()) {
                    resume();
                }
            }
        });
        view.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                forward(e, true);
            }

            @Override
            public void keyReleased(KeyEvent e) {
                forward(e, false);
            }

            @Override
            public void keyTyped(KeyEvent e) {
                if (session != null) {
                    e.consume();
                }
            }
        });
        view.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                releaseKeys();
            }
        });
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (isShowing()) {
                    idleStop.stop();
                } else {
                    pause();
                    if (session != null) {
                        idleStop.restart();
                    }
                }
            }
            if ((e.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0) {
                bindWindow(isDisplayable() ? SwingUtilities.getWindowAncestor(this) : null);
            }
        });

        wad = initialWad();
        refresh();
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

    private Path initialWad() {
        String saved = settings == null ? "" : settings.getString(KEY_WAD, "");
        if (!saved.isBlank()) {
            try {
                Path p = Paths.get(saved);
                if (WadFiles.kind(p) == WadFiles.Kind.IWAD) {
                    return p;
                }
            } catch (RuntimeException ignored) {
                // 路徑壞了就當沒選
            }
        }
        Path free = WadFiles.freedoom(dataDir);
        return WadFiles.kind(free) == WadFiles.Kind.IWAD ? free : null;
    }

    Path wad() {
        return wad;
    }

    EngineSession session() {
        return session;
    }

    boolean running() {
        return session != null && session.isAlive();
    }

    /** 換 WAD（驗證是 IWAD）並記住。回傳錯誤訊息；成功回傳空字串。 */
    String useWad(Path file) {
        WadFiles.Kind kind = WadFiles.kind(file);
        if (kind == WadFiles.Kind.PWAD) {
            return "這是追加關卡（PWAD），請選主程式 WAD（IWAD），例如 freedoom1.wad";
        }
        if (kind != WadFiles.Kind.IWAD) {
            return "不是有效的 WAD 檔";
        }
        wad = file.toAbsolutePath();
        if (settings != null) {
            try {
                settings.putString(KEY_WAD, wad.toString());
            } catch (IOException e) {
                log.accept("[Doom] 記不住 WAD 位置：" + e.getMessage());
            }
        }
        refresh();
        return "";
    }

    private void chooseWad() {
        JFileChooser chooser = UiFonts.fileChooser();
        chooser.setDialogTitle("選擇 WAD 檔");
        chooser.setFileFilter(new FileNameExtensionFilter("WAD 檔（*.wad）", "wad"));
        if (wad != null && wad.getParent() != null) {
            chooser.setCurrentDirectory(wad.getParent().toFile());
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return;
        }
        String err = useWad(chooser.getSelectedFile().toPath());
        status(err);
    }

    private void downloadFreedoom() {
        if (downloader != null) {
            return;
        }
        FreedoomDownloader d = newDownloader();
        downloader = d;
        progress.setValue(0);
        progress.setString("準備下載…");
        status("");
        refresh();
        Path target = WadFiles.freedoom(dataDir);
        Thread t = new Thread(() -> {
            String message;
            Path done = null;
            try {
                done = d.download(target, (got, total) -> SwingUtilities.invokeLater(() -> showProgress(got, total)));
                message = "Freedoom 已下載完成";
            } catch (FreedoomDownloader.Cancelled e) {
                message = "已取消下載";
            } catch (InterruptedException e) {
                message = "已取消下載";
            } catch (IOException | RuntimeException e) {
                message = "下載失敗：" + (e.getMessage() == null ? e.toString() : e.getMessage());
            }
            Path ok = done;
            String msg = message;
            SwingUtilities.invokeLater(() -> {
                downloader = null;
                if (ok != null) {
                    useWad(ok);
                }
                status(msg);
                refresh();
            });
        }, "syshelper-doom-download");
        t.setDaemon(true);
        t.start();
    }

    /** 測試可換成指向本機伺服器的下載器。 */
    FreedoomDownloader newDownloader() {
        return new FreedoomDownloader();
    }

    boolean downloading() {
        return downloader != null;
    }

    private void showProgress(long got, long total) {
        long size = total > 0 ? total : FreedoomDownloader.EXPECTED_SIZE;
        int permille = (int) Math.min(1000, got * 1000 / Math.max(1, size));
        progress.setValue(permille);
        progress.setString(String.format("%.1f / %.1f MB", got / 1048576.0, size / 1048576.0));
    }

    void cancelDownload() {
        FreedoomDownloader d = downloader;
        if (d != null) {
            d.cancel();
            progress.setString("取消中…");
        }
    }

    void start() {
        if (running()) {
            resume();
            return;
        }
        if (wad == null) {
            status("請先選擇 WAD 或下載 Freedoom");
            return;
        }
        if (WadFiles.kind(wad) != WadFiles.Kind.IWAD) {
            status("WAD 檔不見了或已損壞，請重新選擇");
            wad = null;
            refresh();
            return;
        }
        boolean sound = soundBox.isSelected();
        view.clearFrame();
        view.setOverlay(HINT_LOADING);
        try {
            session = EngineSession.start(wad, WadFiles.engineDir(dataDir), sound, new EngineSession.Listener() {
                @Override
                public void frame(Image image) {
                    view.accept(image);
                }

                @Override
                public void ended(int exitCode, Throwable error) {
                    SwingUtilities.invokeLater(() -> onEnded(exitCode, error));
                }
            });
        } catch (IOException e) {
            session = null;
            view.setOverlay(HINT_IDLE);
            status(e.getMessage());
            log.accept("[Doom] " + e.getMessage());
            refresh();
            return;
        }
        log.accept("[Doom] 開始：" + wad.getFileName() + (sound ? "（音效開啟）" : "（靜音）"));
        status(sound ? "音效已開啟" : "靜音中");
        view.setOverlay("");
        view.requestFocusInWindow();
        refresh();
    }

    private void onEnded(int exitCode, Throwable error) {
        releaseKeysLocal();
        session = null;
        idleStop.stop();
        view.clearFrame();
        view.setOverlay(HINT_IDLE);
        if (error != null) {
            status("遊戲意外結束：" + error.getClass().getSimpleName());
            log.accept("[Doom] 引擎錯誤：" + error);
        } else if (exitCode != 0) {
            status("遊戲結束（這個 WAD 可能讀不了）");
        } else {
            status("遊戲已結束，資源已釋放");
        }
        refresh();
    }

    void pause() {
        EngineSession s = session;
        if (s != null && s.isAlive() && !s.isPaused()) {
            releaseKeys();
            s.setPaused(true);
            view.setOverlay(HINT_PAUSED);
            refresh();
        }
    }

    void resume() {
        EngineSession s = session;
        if (s != null && s.isAlive() && s.isPaused()) {
            s.setPaused(false);
            view.setOverlay("");
            view.requestFocusInWindow();
            refresh();
        }
    }

    void stopGame() {
        EngineSession s = session;
        if (s != null) {
            releaseKeys();
            s.stop();
        }
    }

    /** App 關閉或外掛停止：結束這局、取消下載，最多等兩秒。 */
    void shutdown() {
        cancelDownload();
        idleStop.stop();
        bindWindow(null);
        EngineSession s = session;
        if (s != null) {
            s.stop();
            try {
                s.await(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void forward(KeyEvent e, boolean down) {
        EngineSession s = session;
        if (s == null || !s.isAlive()) {
            return;
        }
        e.consume();
        if (s.isPaused()) {
            return;
        }
        int code = e.getKeyCode();
        if (down) {
            if (!held.add(code)) {
                return; // 按住不放的自動重複不重送
            }
        } else {
            held.remove(code);
        }
        for (int mapped : KeyMapper.map(code)) {
            s.key(synthetic(e, mapped, down), down);
        }
    }

    private KeyEvent synthetic(KeyEvent e, int keyCode, boolean down) {
        int location = keyCode == e.getKeyCode() ? e.getKeyLocation() : KeyEvent.KEY_LOCATION_UNKNOWN;
        return syntheticEvent(view, down, e.getWhen(), keyCode, location);
    }

    /**
     * 組給 Mocha Doom 的按鍵事件（#1659）。引擎的 {@code Signals.getScanCode} 會嚴格比對 keyLocation，
     * 預設的 UNKNOWN(0) 一律查不到鍵碼而被丟掉，所以一定要用 7 參數建構子補上位置：
     * 原事件就是這個鍵且有位置時沿用（左右 Shift／Ctrl／Alt、數字鍵盤），否則修飾鍵用 LEFT、其餘用 STANDARD。
     */
    static KeyEvent syntheticEvent(java.awt.Component source, boolean down, long when, int keyCode,
                                   int sourceLocation) {
        int location = sourceLocation != KeyEvent.KEY_LOCATION_UNKNOWN ? sourceLocation : defaultLocation(keyCode);
        return new KeyEvent(source, down ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED, when, 0,
                keyCode, KeyEvent.CHAR_UNDEFINED, location);
    }

    static int defaultLocation(int keyCode) {
        switch (keyCode) {
            case KeyEvent.VK_CONTROL:
            case KeyEvent.VK_SHIFT:
            case KeyEvent.VK_ALT:
                return KeyEvent.KEY_LOCATION_LEFT;
            default:
                return KeyEvent.KEY_LOCATION_STANDARD;
        }
    }

    /** 放開所有按住的鍵，避免切走後角色一直往前走。 */
    private void releaseKeys() {
        EngineSession s = session;
        if (s != null && s.isAlive()) {
            for (int code : held) {
                for (int mapped : KeyMapper.map(code)) {
                    s.key(syntheticEvent(view, false, System.currentTimeMillis(), mapped,
                            KeyEvent.KEY_LOCATION_UNKNOWN), false);
                }
            }
        }
        held.clear();
    }

    private void releaseKeysLocal() {
        held.clear();
    }

    Set<Integer> heldKeys() {
        return held;
    }

    private void status(String text) {
        statusLabel.setText(text == null || text.isEmpty() ? " " : text);
    }

    private void refresh() {
        boolean run = running();
        boolean dl = downloader != null;
        wadLabel.setText(wad == null ? "WAD：尚未選擇" : "WAD：" + wad.getFileName());
        wadLabel.setToolTipText(wad == null ? null : wad.toString());
        startButton.setText(run && session.isPaused() ? "繼續" : "開始");
        startButton.setEnabled(!dl && wad != null && (!run || session.isPaused()));
        stopButton.setEnabled(run);
        chooseButton.setEnabled(!run && !dl);
        downloadButton.setEnabled(!run && !dl);
        downloadButton.setText(Files.isRegularFile(WadFiles.freedoom(dataDir)) ? "重新下載 Freedoom" : "下載 Freedoom");
        cancelButton.setVisible(dl);
        progress.setVisible(dl);
        soundBox.setEnabled(!run);
        if (!run && view.currentFrame() == null) {
            view.setOverlay(HINT_IDLE);
        }
        revalidate();
        repaint();
    }
}
