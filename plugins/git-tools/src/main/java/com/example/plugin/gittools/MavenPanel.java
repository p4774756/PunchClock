package com.example.plugin.gittools;

import com.example.plugin.ui.StateColors;

import com.example.ui.CandyButton;
import com.example.ui.CandyTextField;
import com.example.ui.CandyTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.Element;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 「建置指令」分頁（#1571）：在選中的專案（或子模組資料夾）執行 Maven。
 * 常用按鈕 clean／compile／test／package／install，自訂參數＋每個專案各自的下拉歷史（最多 20 筆）。
 * 輸出即時顯示（[ERROR] 紅、[WARNING] 橘、BUILD SUCCESS 綠，皆做對比檢查），可複製、清除，最多保留約 1 萬行。
 * 每個專案同時只能跑一個指令；「停止」只結束這次啟動的程序樹。完成時不跳窗、不發聲，只更新狀態列。
 */
final class MavenPanel extends JPanel {

    static final String[] QUICK = {"clean", "compile", "test", "package", "install"};
    static final String RUN_LABEL = "執行";
    static final String STOP_LABEL = "停止";
    static final String COPY_LABEL = "複製輸出";
    static final String CLEAR_LABEL = "清除";
    static final String DIR_LABEL = "子模組…";
    static final String ROOT_LABEL = "回專案根目錄";
    static final String SETTINGS_LABEL = "Maven 設定…";
    static final String ARGS_HINT = "例如 clean package -DskipTests -pl xxx -am";
    static final int MAX_LINES = 10000;

    static final Color ERROR_FG = new Color(0xB4, 0x00, 0x00);
    static final Color WARN_FG = new Color(0x9A, 0x56, 0x00);
    static final Color SUCCESS_FG = new Color(0x00, 0x78, 0x00);
    static final Color CMD_FG = new Color(0x30, 0x30, 0x90);

    private final GitToolsPrefs prefs;
    private final Map<Path, Session> sessions = new HashMap<>();
    private final JLabel dirLabel = new JLabel(" ");
    private final DefaultComboBoxModel<String> historyModel = new DefaultComboBoxModel<>();
    private final JComboBox<String> argsBox = new JComboBox<>(historyModel);
    private final JTextPane output = new JTextPane() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return getUI().getPreferredSize(this).width <= getParent().getSize().width;
        }
    };
    private final JLabel status = new JLabel(" ");
    private final CandyButton runButton;
    private final CandyButton stopButton;
    private final CandyButton dirButton;
    private final CandyButton rootButton;
    private final CandyButton settingsButton;
    private final CandyButton copyButton;
    private final CandyButton clearButton;
    private final List<CandyButton> quickButtons = new ArrayList<>();
    private final Timer flusher;
    private Path project;
    private boolean windows = MavenRunner.isWindows();

    /** 每個專案一份：執行目錄、輸出、正在跑的程序、狀態列文字。 */
    static final class Session {
        final Path root;
        Path workDir;
        final StyledDocument doc = new DefaultStyledDocument();
        final ConcurrentLinkedQueue<String> pending = new ConcurrentLinkedQueue<>();
        MavenRunner.Run run;
        String statusText = "尚未執行";
        Color statusColor = CandyTheme.MUTED;

        Session(Path root) {
            this.root = root;
            this.workDir = root;
        }

        boolean running() {
            return run != null;
        }
    }

    MavenPanel(GitToolsPrefs prefs) {
        super(new BorderLayout(0, 6));
        this.prefs = prefs;
        setOpaque(false);
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);

        dirLabel.setFont(main);
        dirLabel.setForeground(CandyTheme.INK);
        dirButton = button(DIR_LABEL, bold, "選專案裡的子模組資料夾，在那裡執行");
        rootButton = button(ROOT_LABEL, bold, "改回在專案根目錄執行");
        settingsButton = button(SETTINGS_LABEL, bold, "指定 mvn 路徑與 JAVA_HOME（有 mvnw 時優先用 mvnw）");
        dirButton.addActionListener(e -> chooseSubdir());
        rootButton.addActionListener(e -> {
            Session s = session();
            if (s != null && !s.running()) {
                s.workDir = s.root;
                showSession();
            }
        });
        settingsButton.addActionListener(e -> editSettings());
        JPanel dirRow = new JPanel(new BorderLayout(6, 0));
        dirRow.setOpaque(false);
        dirRow.add(dirLabel, BorderLayout.CENTER);
        JPanel dirButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        dirButtons.setOpaque(false);
        dirButtons.add(dirButton);
        dirButtons.add(rootButton);
        dirButtons.add(settingsButton);
        dirRow.add(dirButtons, BorderLayout.EAST);

        JPanel quick = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        quick.setOpaque(false);
        for (String q : QUICK) {
            CandyButton b = button(q, bold, "mvn " + q);
            b.addActionListener(e -> runArgs(q));
            quickButtons.add(b);
            quick.add(b);
        }

        argsBox.setEditable(true);
        argsBox.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        argsBox.setToolTipText("自訂目標與參數，" + ARGS_HINT + "；按 Enter 或「執行」");
        argsBox.setPrototypeDisplayValue("clean package -DskipTests -pl module-name -am");
        java.awt.Component editor = argsBox.getEditor().getEditorComponent();
        if (editor instanceof javax.swing.JTextField) {
            ((javax.swing.JTextField) editor).addActionListener(e -> runArgs(currentArgs()));
        }
        runButton = new CandyButton(RUN_LABEL, CandyButton.Variant.PRIMARY, CandyButton.Size.COMPACT);
        runButton.setFont(bold);
        runButton.setToolTipText("在執行目錄跑 mvn + 左邊的參數");
        runButton.addActionListener(e -> runArgs(currentArgs()));
        stopButton = button(STOP_LABEL, bold, "結束這次的 Maven 程序（含它啟動的子程序）");
        stopButton.addActionListener(e -> stopCurrent());
        JPanel argsRow = new JPanel(new BorderLayout(4, 0));
        argsRow.setOpaque(false);
        JLabel mvn = new JLabel("mvn");
        mvn.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
        argsRow.add(mvn, BorderLayout.WEST);
        argsRow.add(argsBox, BorderLayout.CENTER);
        JPanel runButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        runButtons.setOpaque(false);
        runButtons.add(runButton);
        runButtons.add(stopButton);
        argsRow.add(runButtons, BorderLayout.EAST);

        JPanel group = PanelFactory.createGroupPanel("Maven", bold);
        group.setLayout(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.insets = new Insets(2, 4, 2, 4);
        c.gridy = 0;
        group.add(dirRow, c);
        c.gridy = 1;
        group.add(quick, c);
        c.gridy = 2;
        group.add(argsRow, c);

        output.setEditable(false);
        output.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        output.setBackground(CandyTheme.FIELD);
        output.setForeground(CandyTheme.INK);
        output.setSelectionColor(CandyTheme.ROW_SELECT);
        output.setSelectedTextColor(CandyTheme.PINK_INK);
        JScrollPane sp = new JScrollPane(output);
        sp.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        sp.getViewport().setBackground(CandyTheme.FIELD);

        status.setFont(bold);
        copyButton = button(COPY_LABEL, bold, "把輸出全部複製到剪貼簿（有選取時只複製選取的部分）");
        clearButton = button(CLEAR_LABEL, bold, "清除這個專案的輸出");
        copyButton.addActionListener(e -> copyOutput());
        clearButton.addActionListener(e -> {
            Session s = session();
            if (s != null) {
                try {
                    s.doc.remove(0, s.doc.getLength());
                } catch (BadLocationException ignored) {
                    // 不會發生
                }
            }
        });
        JPanel statusRow = new JPanel(new BorderLayout(6, 0));
        statusRow.setOpaque(false);
        statusRow.add(status, BorderLayout.CENTER);
        JPanel outButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        outButtons.setOpaque(false);
        outButtons.add(copyButton);
        outButtons.add(clearButton);
        statusRow.add(outButtons, BorderLayout.EAST);

        add(group, BorderLayout.NORTH);
        add(sp, BorderLayout.CENTER);
        add(statusRow, BorderLayout.SOUTH);

        flusher = new Timer(100, e -> flushAll());
        flusher.setRepeats(true);
        setProject(null);
    }

    private static CandyButton button(String text, Font f, String tip) {
        CandyButton b = new CandyButton(text, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        b.setFont(f);
        b.setToolTipText(tip);
        return b;
    }

    /** 換專案（null＝沒有）；正在跑的其他專案繼續跑，輸出各自保留。 */
    void setProject(Path dir) {
        project = dir;
        if (dir != null) {
            sessions.computeIfAbsent(dir, Session::new);
        }
        historyModel.removeAllElements();
        if (dir != null) {
            for (String h : MavenRunner.loadHistory(prefs, dir)) {
                historyModel.addElement(h);
            }
        }
        argsBox.getEditor().setItem("");
        showSession();
    }

    private Session session() {
        return project == null ? null : sessions.get(project);
    }

    private void showSession() {
        Session s = session();
        if (s == null) {
            output.setDocument(new DefaultStyledDocument());
            dirLabel.setText("請先選一個專案");
            status.setText(" ");
            updateButtons();
            return;
        }
        if (output.getDocument() != s.doc) {
            output.setDocument(s.doc);
        }
        String rel = s.root.relativize(s.workDir).toString();
        dirLabel.setText("執行目錄：" + (rel.isEmpty() ? s.root.getFileName() + "（專案根目錄）" : s.root.getFileName() + "/" + rel.replace('\\', '/')));
        dirLabel.setToolTipText(s.workDir.toString());
        status.setText(s.statusText);
        status.setForeground(StateColors.ensureContrast(s.statusColor, CandyTheme.PANEL, StateColors.MIN_CONTRAST));
        updateButtons();
    }

    private void updateButtons() {
        Session s = session();
        boolean has = s != null;
        boolean running = has && s.running();
        for (CandyButton b : quickButtons) {
            b.setEnabled(has && !running);
        }
        runButton.setEnabled(has && !running);
        argsBox.setEnabled(has && !running);
        stopButton.setEnabled(running);
        dirButton.setEnabled(has && !running);
        rootButton.setEnabled(has && !running && !s.workDir.equals(s.root));
        settingsButton.setEnabled(true);
        copyButton.setEnabled(has);
        clearButton.setEnabled(has && !running);
    }

    String currentArgs() {
        Object v = argsBox.getEditor().getItem();
        return v == null ? "" : v.toString().trim();
    }

    /** 執行 mvn &lt;args&gt;；同一個專案已在跑時不做事。 */
    void runArgs(String argLine) {
        Session s = session();
        if (s == null || s.running()) {
            return;
        }
        List<String> args;
        try {
            args = MavenRunner.splitArgs(argLine);
        } catch (IllegalArgumentException ex) {
            setStatus(s, "參數有誤：" + ex.getMessage(), ERROR_FG);
            return;
        }
        if (args.isEmpty()) {
            setStatus(s, "請輸入要執行的目標，例如 clean package", ERROR_FG);
            return;
        }
        if (windows) {
            String err = MavenRunner.checkWindowsArgs(args);
            if (err != null) {
                setStatus(s, err, ERROR_FG);
                return;
            }
        }
        List<String> h = MavenRunner.addHistory(prefs, s.root, String.join(" ", quoteForHistory(args)));
        historyModel.removeAllElements();
        for (String x : h) {
            historyModel.addElement(x);
        }
        argsBox.getEditor().setItem(argLine.trim());
        List<String> cmd = MavenRunner.command(s.workDir, s.root, prefs.get(MavenRunner.MVN_PATH_KEY, ""), args, windows);
        appendStyled(s, "$ " + MavenRunner.display(cmd) + "　（" + s.workDir + "）", CMD_FG, true);
        setStatus(s, "執行中…", CandyTheme.INK);
        final Session fs = s;
        try {
            s.run = MavenRunner.start(cmd, s.workDir, prefs.get(MavenRunner.JAVA_HOME_KEY, ""),
                    fs.pending::add,
                    code -> SwingUtilities.invokeLater(() -> finished(fs, code)));
        } catch (Exception ex) {
            s.run = null;
            appendStyled(s, "無法啟動：" + ex.getMessage(), ERROR_FG, true);
            appendStyled(s, "請確認已安裝 Maven，或在「" + SETTINGS_LABEL + "」指定 mvn 路徑", ERROR_FG, false);
            setStatus(s, "失敗：無法啟動 mvn", ERROR_FG);
            updateButtons();
            return;
        }
        flusher.start();
        updateButtons();
    }

    private static List<String> quoteForHistory(List<String> args) {
        List<String> out = new ArrayList<>();
        for (String a : args) {
            out.add(a.isEmpty() || a.contains(" ") || a.contains("'") ? "\"" + a.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" : a);
        }
        return out;
    }

    private void finished(Session s, int code) {
        flush(s);
        MavenRunner.Run run = s.run;
        s.run = null;
        double sec = run == null ? 0 : run.seconds();
        String t = String.format("%.1f 秒", sec);
        if (run != null && run.stopped) {
            setStatus(s, "已停止（exit " + code + "，花費 " + t + "）", WARN_FG);
            appendStyled(s, "已停止", WARN_FG, true);
        } else if (code == 0) {
            setStatus(s, "成功（exit 0，花費 " + t + "）", SUCCESS_FG);
        } else {
            setStatus(s, "失敗（exit " + code + "，花費 " + t + "）", ERROR_FG);
        }
        boolean any = false;
        for (Session x : sessions.values()) {
            any |= x.running();
        }
        if (!any) {
            flusher.stop();
        }
        updateButtons();
    }

    private void setStatus(Session s, String text, Color color) {
        s.statusText = text;
        s.statusColor = color;
        if (s == session()) {
            status.setText(text);
            status.setForeground(StateColors.ensureContrast(color, CandyTheme.PANEL, StateColors.MIN_CONTRAST));
        }
    }

    void stopCurrent() {
        Session s = session();
        if (s == null || s.run == null) {
            return;
        }
        MavenRunner.Run run = s.run;
        setStatus(s, "停止中…", WARN_FG);
        stopButton.setEnabled(false);
        Thread t = new Thread(run::stop, "git-tools-mvn-stop");
        t.setDaemon(true);
        t.start();
    }

    private void flushAll() {
        for (Session s : sessions.values()) {
            flush(s);
        }
    }

    private void flush(Session s) {
        String line;
        int n = 0;
        while ((line = s.pending.poll()) != null) {
            appendLine(s, line);
            n++;
        }
        if (n > 0 && s == session()) {
            output.setCaretPosition(s.doc.getLength());
        }
    }

    /** 依內容上色：[ERROR] 紅、[WARNING] 橘、BUILD SUCCESS 綠、BUILD FAILURE 紅粗體。 */
    static Color colorOf(String line) {
        String t = line.trim();
        if (t.startsWith("[ERROR]") || t.startsWith("[FATAL]") || t.contains("BUILD FAILURE")) {
            return ERROR_FG;
        }
        if (t.startsWith("[WARNING]") || t.startsWith("[WARN]")) {
            return WARN_FG;
        }
        if (t.contains("BUILD SUCCESS")) {
            return SUCCESS_FG;
        }
        return null;
    }

    private void appendLine(Session s, String line) {
        Color c = colorOf(line);
        boolean bold = line.contains("BUILD SUCCESS") || line.contains("BUILD FAILURE");
        appendStyled(s, line, c, bold);
    }

    private void appendStyled(Session s, String text, Color color, boolean bold) {
        SimpleAttributeSet a = new SimpleAttributeSet();
        if (color != null) {
            StyleConstants.setForeground(a, StateColors.ensureContrast(color, CandyTheme.FIELD, StateColors.MIN_CONTRAST));
        }
        StyleConstants.setBold(a, bold);
        try {
            s.doc.insertString(s.doc.getLength(), text + "\n", a);
            trim(s.doc);
        } catch (BadLocationException ignored) {
            // 不會發生
        }
        if (s == session()) {
            output.setCaretPosition(s.doc.getLength());
        }
    }

    /** 超過約 1 萬行時從最前面刪掉。 */
    static void trim(StyledDocument doc) throws BadLocationException {
        Element root = doc.getDefaultRootElement();
        int extra = root.getElementCount() - MAX_LINES;
        if (extra > 0) {
            int end = root.getElement(extra - 1).getEndOffset();
            doc.remove(0, Math.min(end, doc.getLength()));
        }
    }

    private void copyOutput() {
        String sel = output.getSelectedText();
        String text = sel != null && !sel.isEmpty() ? sel : output.getText();
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(text), null);
        } catch (Exception ex) {
            // 沒有剪貼簿（例如無頭環境）就不做事
        }
    }

    private void chooseSubdir() {
        Session s = session();
        if (s == null || s.running()) {
            return;
        }
        JFileChooser chooser = UiFonts.fileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("選擇要執行的子模組資料夾");
        chooser.setCurrentDirectory(s.root.toFile());
        if (UiFonts.showOpenDialog(chooser, this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path p = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        String err = setWorkDir(p);
        if (err != null) {
            setStatus(s, err, ERROR_FG);
        }
    }

    /** 指定執行目錄；必須在專案裡面。回傳錯誤訊息或 null。 */
    String setWorkDir(Path p) {
        Session s = session();
        if (s == null) {
            return "請先選一個專案";
        }
        Path n = p.toAbsolutePath().normalize();
        if (!n.startsWith(s.root.toAbsolutePath().normalize()) || !Files.isDirectory(n)) {
            return "只能選這個專案裡面的資料夾";
        }
        s.workDir = n;
        showSession();
        return null;
    }

    private void editSettings() {
        CandyTextField mvnPath = new CandyTextField(prefs.get(MavenRunner.MVN_PATH_KEY, ""), 26);
        CandyTextField javaHome = new CandyTextField(prefs.get(MavenRunner.JAVA_HOME_KEY, ""), 26);
        JPanel form = settingsForm(mvnPath, javaHome);
        int r = JOptionPane.showConfirmDialog(this, form, "Maven 設定", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE);
        if (r == JOptionPane.OK_OPTION) {
            prefs.put(MavenRunner.MVN_PATH_KEY, mvnPath.getText().trim());
            prefs.put(MavenRunner.JAVA_HOME_KEY, javaHome.getText().trim());
        }
    }

    static JPanel settingsForm(CandyTextField mvnPath, CandyTextField javaHome) {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 3, 3, 3);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        JLabel hint = new JLabel("<html>專案裡有 mvnw（Windows 為 mvnw.cmd）時優先使用。<br>留空＝用系統 PATH 上的 mvn 與目前的 JAVA_HOME。</html>");
        hint.setFont(UiFonts.chinesePlain(12));
        hint.setForeground(CandyTheme.MUTED);
        p.add(hint, c);
        c.gridwidth = 1;
        c.gridy = 1;
        JLabel l1 = new JLabel("mvn 路徑");
        l1.setFont(UiFonts.chineseBold(13));
        p.add(l1, c);
        c.gridx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        p.add(mvnPath, c);
        c.gridx = 0;
        c.gridy = 2;
        c.fill = GridBagConstraints.NONE;
        c.weightx = 0;
        JLabel l2 = new JLabel("JAVA_HOME");
        l2.setFont(UiFonts.chineseBold(13));
        p.add(l2, c);
        c.gridx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        p.add(javaHome, c);
        return p;
    }

    /** 結束所有正在跑的建置（外掛停止時）。 */
    void stopAll() {
        flusher.stop();
        for (Session s : sessions.values()) {
            MavenRunner.Run r = s.run;
            if (r != null) {
                Thread t = new Thread(r::stop, "git-tools-mvn-stop");
                t.setDaemon(true);
                t.start();
            }
        }
    }

    // ---- 測試用 ----

    void setWindowsForTest(boolean w) {
        windows = w;
    }

    boolean runningForTest() {
        Session s = session();
        return s != null && s.running();
    }

    String statusForTest() {
        return status.getText();
    }

    String outputForTest() {
        return output.getText();
    }

    JTextPane outputPaneForTest() {
        return output;
    }

    JComboBox<String> argsForTest() {
        return argsBox;
    }

    CandyButton stopButtonForTest() {
        return stopButton;
    }

    CandyButton runButtonForTest() {
        return runButton;
    }

    List<CandyButton> quickButtonsForTest() {
        return quickButtons;
    }

    void setArgsForTest(String a) {
        argsBox.getEditor().setItem(a);
    }

    void flushForTest() {
        flushAll();
    }
}
