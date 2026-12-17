package com.example.plugin.pdftagger;

import com.example.plugin.PluginContext;
import com.example.plugin.PluginSettings;
import com.example.plugin.PluginTheme;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/**
 * 「PDF 標籤」分頁（#1276）：選資料夾 → 開啟編輯器（本機 127.0.0.1 伺服器 + 預設瀏覽器）。
 * 不跳視窗、不搶焦點；只有使用者按「選擇資料夾…」時才出現系統的資料夾選擇框。
 */
public final class PdfTaggerPanel extends JPanel {

    static final String NO_FOLDER = "尚未選擇資料夾";
    static final String IDLE = "編輯器未開啟";
    static final String PRIVACY = "PDF 只在這台電腦讀寫，不會上傳到任何伺服器。";
    static final String OPENING = "開啟中…";
    /** 設定 key：上次選的資料夾。外掛 API v5 起存在外掛自己的設定檔（#1581）。 */
    static final String PREF_KEY = "lastFolder";
    /** 舊版放設定的 java.util.prefs 節點；第一次啟動複製過來，舊值保留。 */
    static final String LEGACY_PREFS_NODE = "com/example/punchclock/pdftagger";

    /** 開瀏覽器的方式，測試時可換掉。 */
    interface Browser {
        void open(URI uri) throws IOException;
    }

    private final Browser browser;
    private final Consumer<String> log;
    private final Supplier<String> loadFolder;
    private final Consumer<String> saveFolder;
    private final JLabel folderLabel;
    private final JLabel statusLabel;
    private final CandyButton chooseButton;
    private final CandyButton openButton;
    private final CandyButton stopButton;
    private final JLabel note;
    /** 外掛 API v5 的背景工作與主題；測試用建構子為 {@code null}（同步執行、用預設色）。 */
    private final PluginContext context;
    private Path folder;
    private PdfTaggerServer server;
    private boolean opening;

    /** 正式使用：設定存在外掛資料夾，開啟編輯器走背景工作，顏色跟著目前主題。 */
    public PdfTaggerPanel(PluginContext context) {
        this(PdfTaggerPanel::browse, context::log, settingsOf(context), context);
    }

    PdfTaggerPanel(Browser browser, Consumer<String> log, Supplier<String> loadFolder, Consumer<String> saveFolder) {
        this(browser, log, loadFolder, saveFolder, null);
    }

    private PdfTaggerPanel(Browser browser, Consumer<String> log, PluginSettings settings, PluginContext context) {
        this(browser, log, () -> settings.getString(PREF_KEY, ""), v -> {
            try {
                settings.putString(PREF_KEY, v);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, context);
    }

    /** 外掛自己的設定；第一次啟動把舊版 java.util.prefs 的值複製過來（舊值不刪）。 */
    static PluginSettings settingsOf(PluginContext context) {
        PluginSettings settings = context.settings();
        settings.adoptOnce("prefs", PdfTaggerPanel::legacyPrefs);
        return settings;
    }

    static Map<String, String> legacyPrefs() {
        Map<String, String> out = new LinkedHashMap<>();
        try {
            Preferences root = Preferences.userRoot();
            if (!root.nodeExists(LEGACY_PREFS_NODE)) {
                return out;
            }
            String v = root.node(LEGACY_PREFS_NODE).get(PREF_KEY, null);
            if (v != null && !v.isBlank()) {
                out.put(PREF_KEY, v);
            }
        } catch (java.util.prefs.BackingStoreException | RuntimeException e) {
            throw new IllegalStateException("讀不到舊設定", e);
        }
        return out;
    }

    PdfTaggerPanel(Browser browser, Consumer<String> log, Supplier<String> loadFolder, Consumer<String> saveFolder,
                   PluginContext context) {
        super(new BorderLayout());
        this.context = context;
        this.browser = Objects.requireNonNull(browser, "browser");
        this.log = log == null ? s -> { } : log;
        this.loadFolder = loadFolder;
        this.saveFolder = saveFolder;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 4));
        Font mainFont = UiFonts.chinesePlain(13);
        Font boldFont = UiFonts.chineseBold(13);

        folderLabel = new JLabel(NO_FOLDER);
        folderLabel.setFont(mainFont);
        folderLabel.setForeground(CandyTheme.INK);
        chooseButton = new CandyButton("選擇資料夾…", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        chooseButton.setFont(boldFont);
        chooseButton.setToolTipText("選一個放 PDF 的資料夾，編輯器左側會列出裡面的 PDF");
        chooseButton.addActionListener(e -> chooseFolder());

        openButton = new CandyButton("開啟編輯器", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        openButton.setFont(boldFont);
        openButton.setToolTipText("用預設瀏覽器開啟 PDF 標籤編輯器（只在這台電腦）");
        openButton.addActionListener(e -> openEditor());
        stopButton = new CandyButton("停止", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        stopButton.setFont(boldFont);
        stopButton.setToolTipText("關閉本機編輯器，瀏覽器分頁會失效");
        stopButton.addActionListener(e -> stopServer());
        statusLabel = new JLabel(IDLE);
        statusLabel.setFont(UiFonts.chinesePlain(12));
        statusLabel.setForeground(CandyTheme.MUTED);

        JPanel folderCard = PanelFactory.createGroupPanel("資料夾", boldFont);
        folderCard.setLayout(new BorderLayout(6, 4));
        folderCard.add(folderLabel, BorderLayout.CENTER);
        folderCard.add(chooseButton, BorderLayout.EAST);

        JPanel editorCard = PanelFactory.createGroupPanel("編輯器", boldFont);
        editorCard.setLayout(new BorderLayout(6, 4));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        buttons.setOpaque(false);
        buttons.add(openButton);
        buttons.add(stopButton);
        editorCard.add(buttons, BorderLayout.NORTH);
        editorCard.add(statusLabel, BorderLayout.SOUTH);

        JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        folderCard.setAlignmentX(LEFT_ALIGNMENT);
        editorCard.setAlignmentX(LEFT_ALIGNMENT);
        stack.add(folderCard);
        stack.add(Box.createVerticalStrut(6));
        stack.add(editorCard);
        stack.add(Box.createVerticalStrut(6));
        note = new JLabel("<html>" + PRIVACY + "<br>文字與勾選用 #data.屬性名，簽名用 #SIGN_01。</html>");
        note.setFont(UiFonts.chinesePlain(11));
        note.setForeground(CandyTheme.MUTED);
        note.setAlignmentX(LEFT_ALIGNMENT);
        stack.add(note);
        add(stack, BorderLayout.NORTH);

        String saved = loadFolder == null ? "" : safe(loadFolder);
        if (!saved.isEmpty() && Files.isDirectory(Path.of(saved))) {
            setFolder(Path.of(saved), false);
        }
        refresh();
        applyTheme(context == null ? null : context.theme());
        if (context != null) {
            context.addThemeListener(this::applyTheme);
        }
    }

    /** 文字色跟著目前主題（外掛 API v5）；沒有 context 時維持原本的配色。 */
    void applyTheme(PluginTheme theme) {
        if (theme == null) {
            folderLabel.setForeground(CandyTheme.INK);
            statusLabel.setForeground(CandyTheme.MUTED);
            note.setForeground(CandyTheme.MUTED);
        } else {
            folderLabel.setForeground(theme.foreground());
            statusLabel.setForeground(theme.secondaryForeground());
            note.setForeground(theme.secondaryForeground());
        }
        repaint();
    }

    private static String safe(Supplier<String> s) {
        try {
            String v = s.get();
            return v == null ? "" : v.trim();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private void chooseFolder() {
        JFileChooser chooser = createFolderChooser();
        if (UiFonts.showOpenDialog(chooser, this) == JFileChooser.APPROVE_OPTION) {
            File f = chooser.getSelectedFile();
            if (f != null) {
                setFolder(f.toPath(), true);
            }
        }
    }

    /**
     * #1934 走共用的 {@link UiFonts#fileChooser()}，避免直接建立 JFileChooser 吃到主程式深色主題文字色，
     * 在 Windows／macOS 變成白底白字。已選過資料夾時從該資料夾開始。
     */
    JFileChooser createFolderChooser() {
        JFileChooser chooser = UiFonts.fileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("選擇放 PDF 的資料夾");
        if (folder != null) {
            chooser.setCurrentDirectory(folder.toFile());
        }
        return chooser;
    }

    /** 換資料夾：正在跑的編輯器會先停掉（舊分頁失效），避免讀寫到上一個資料夾。 */
    void setFolder(Path next, boolean remember) {
        Path n = next.toAbsolutePath().normalize();
        if (server != null && !server.folder().equals(n)) {
            stopServer();
        }
        folder = n;
        folderLabel.setText(n.toString());
        folderLabel.setToolTipText(n.toString());
        if (remember && saveFolder != null) {
            try {
                saveFolder.accept(n.toString());
            } catch (RuntimeException ignored) {
                // 記不住也不影響使用
            }
        }
        refresh();
    }

    /** 開啟（或再開一次）編輯器。綁 port 與叫瀏覽器在背景做，不卡住畫面；做完回到畫面更新狀態。 */
    void openEditor() {
        if (folder == null || opening) {
            return;
        }
        final Path target = folder;
        final PdfTaggerServer existing = server;
        opening = true;
        refresh();
        run(() -> {
            PdfTaggerServer s = existing;
            boolean created = false;
            if (s == null) {
                s = new PdfTaggerServer(target);
                s.start();
                created = true;
            }
            IOException browseError = null;
            try {
                browser.open(s.launchUri());
            } catch (IOException e) {
                browseError = e;
            }
            return new Opened(s, created, browseError);
        }, opened -> {
            opening = false;
            if (!target.equals(folder)) {
                // 開啟途中換了資料夾：剛開的伺服器不要了
                if (opened.created) {
                    opened.server.close();
                }
                refresh();
                return;
            }
            server = opened.server;
            if (opened.created) {
                log.accept("PDF 標籤：本機編輯器已開啟（127.0.0.1:" + server.port() + "）");
            }
            refresh();
            if (opened.browseError != null) {
                statusLabel.setText("開不起來：" + opened.browseError.getMessage());
                log.accept("PDF 標籤：開啟失敗 " + opened.browseError.getMessage());
            }
        }, err -> {
            opening = false;
            refresh();
            statusLabel.setText("開不起來：" + err.getMessage());
            log.accept("PDF 標籤：開啟失敗 " + err.getMessage());
        });
    }

    private static final class Opened {
        final PdfTaggerServer server;
        final boolean created;
        final IOException browseError;

        Opened(PdfTaggerServer server, boolean created, IOException browseError) {
            this.server = server;
            this.created = created;
            this.browseError = browseError;
        }
    }

    /** 有外掛 API v5 就走核心的背景工作；測試（沒有 context）時同步執行。 */
    private <T> void run(Callable<T> work, Consumer<T> onDone, Consumer<Throwable> onError) {
        if (context != null) {
            context.runInBackground(work, onDone::accept, onError::accept);
            return;
        }
        T result;
        try {
            result = work.call();
        } catch (Exception e) {
            onError.accept(e);
            return;
        }
        onDone.accept(result);
    }

    java.awt.Color statusColorForTest() {
        return statusLabel.getForeground();
    }

    java.awt.Color folderColorForTest() {
        return folderLabel.getForeground();
    }

    boolean isOpening() {
        return opening;
    }

    public void stopServer() {
        if (server != null) {
            server.close();
            server = null;
            log.accept("PDF 標籤：本機編輯器已停止");
        }
        refresh();
    }

    PdfTaggerServer server() {
        return server;
    }

    String statusText() {
        return statusLabel.getText();
    }

    String folderText() {
        return folderLabel.getText();
    }

    boolean openEnabled() {
        return openButton.isEnabled();
    }

    boolean stopEnabled() {
        return stopButton.isEnabled();
    }

    private void refresh() {
        openButton.setEnabled(folder != null && !opening);
        openButton.setText(server == null ? "開啟編輯器" : "在瀏覽器再開一次");
        stopButton.setEnabled(server != null && !opening);
        statusLabel.setText(opening ? OPENING : server == null ? IDLE
                : "執行中 · 127.0.0.1:" + server.port() + "（只限這台電腦）");
    }

    private static void browse(URI uri) throws IOException {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(uri);
        } else {
            throw new IOException("這台電腦無法自動開瀏覽器，請手動開啟 " + uri);
        }
    }
}
