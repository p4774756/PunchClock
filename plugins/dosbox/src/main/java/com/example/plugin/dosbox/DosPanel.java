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
import java.awt.GridLayout;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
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
    static final String IDLE_TEXT = "選擇程式資料夾或 ZIP，再點兩下左邊的程式執行\n也可以按「DOS 命令列」自行操作";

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

    private Path mountDir;
    private EngineLoader.Session session;
    private int generation;
    private boolean userPaused;
    private boolean hidden = true;
    private boolean disposed;

    DosPanel(Path dataDir, PluginSettings settings, Consumer<String> log, Background background) {
        super(new BorderLayout(6, 6));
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

        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setOpaque(false);
        JPanel pick = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        pick.setOpaque(false);
        pick.add(folderButton);
        pick.add(zipButton);
        pick.add(sourceLabel);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        controls.setOpaque(false);
        controls.add(soundBox);
        controls.add(pauseButton);
        controls.add(stopButton);
        top.add(pick, BorderLayout.CENTER);
        top.add(controls, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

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
        listScroll.setPreferredSize(new Dimension(190, 200));
        JLabel listTitle = new JLabel("可執行檔（.exe／.com／.bat）");
        listTitle.setFont(UiFonts.chineseBold(12));
        JPanel buttons = new JPanel(new GridLayout(1, 2, 6, 0));
        buttons.setOpaque(false);
        buttons.add(runButton);
        buttons.add(promptButton);
        JPanel left = new JPanel(new BorderLayout(0, 6));
        left.setOpaque(false);
        left.add(listTitle, BorderLayout.NORTH);
        left.add(listScroll, BorderLayout.CENTER);
        left.add(buttons, BorderLayout.SOUTH);
        add(left, BorderLayout.WEST);

        screen.setPlaceholder(IDLE_TEXT);
        screen.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        add(screen, BorderLayout.CENTER);

        JLabel hint = new JLabel(HINT);
        hint.setFont(UiFonts.chinesePlain(12));
        hint.setForeground(CandyTheme.MUTED);
        JPanel bottom = new JPanel(new BorderLayout(6, 0));
        bottom.setOpaque(false);
        bottom.add(statusLabel, BorderLayout.CENTER);
        bottom.add(hint, BorderLayout.EAST);
        add(bottom, BorderLayout.SOUTH);

        folderButton.addActionListener(e -> chooseFolder());
        zipButton.addActionListener(e -> chooseZip());
        runButton.addActionListener(e -> {
            String p = programList.getSelectedValue();
            if (p == null) {
                status("請先在左邊選一個程式");
            } else {
                launch(p);
            }
        });
        promptButton.addActionListener(e -> launch(null));
        pauseButton.addActionListener(e -> togglePause());
        stopButton.addActionListener(e -> stopSession(false));

        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                setHidden(!isShowing());
            }
        });
        updateButtons();
        restoreSource();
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
        background.run(() -> GameFiles.scanExecutables(dir), list -> {
            setMount(dir, dir.toString(), list);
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
            return new Object[] {dir, GameFiles.scanExecutables(dir)};
        }, r -> {
            @SuppressWarnings("unchecked")
            List<String> list = (List<String>) r[1];
            setMount((Path) r[0], zip.getFileName() + "（已解壓）", list);
            if (remember) {
                remember(zip);
            }
        }, err -> status("ZIP 解壓失敗：" + message(err)));
    }

    private void setMount(Path dir, String label, List<String> list) {
        mountDir = dir;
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
        final String conf;
        try {
            conf = DosConfig.build(mountDir, program, soundBox.isSelected());
        } catch (IllegalArgumentException e) {
            status(e.getMessage());
            return;
        }
        final EngineLoader.Session old = detachSession();
        final int gen = ++generation;
        final Path confFile = dataDir.resolve("dosbox.conf");
        userPaused = false;
        status(program == null ? "正在開啟 DOS 命令列…" : "正在啟動 " + program + "…");
        updateButtons();
        background.run(() -> {
            shutdown(old);
            Files.createDirectories(dataDir);
            Files.write(confFile, conf.getBytes(StandardCharsets.UTF_8));
            return EngineLoader.open();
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
                shutdown(s);
                return Boolean.TRUE;
            }, null, null);
            return;
        }
        session = s;
        screen.setEngine(s.engine);
        s.engine.setMuted(!soundBox.isSelected());
        s.engine.setPaused(hidden || userPaused);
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
        if (error != null) {
            log.accept("DOS 模擬器停止：" + error);
        }
        background.run(() -> {
            shutdown(s);
            return Boolean.TRUE;
        }, null, null);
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
                shutdown(s);
            } else {
                background.run(() -> {
                    shutdown(s);
                    return Boolean.TRUE;
                }, null, null);
            }
            status("DOS 已結束");
        }
        updateButtons();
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
            s.engine.setPaused(hidden || userPaused);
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
        runButton.setEnabled(mounted);
        promptButton.setEnabled(mounted);
        pauseButton.setEnabled(running);
        pauseButton.setText(userPaused ? "繼續" : "暫停");
        stopButton.setEnabled(running);
    }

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
