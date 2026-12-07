package com.example.plugin.formatter;

import com.example.ui.CandyButton;
import com.example.ui.CandyCheckBox;
import com.example.ui.CandyComboBox;
import com.example.ui.CandyTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.util.Objects;
import java.util.prefs.Preferences;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 「JSON / SQL 格式化」分頁（#1288）：完全離線，內容不會離開這台電腦。
 * 左邊貼原文、右邊看結果；上面切換 JSON／SQL；Win95 灰底立體風格與等寬字體。
 */
public final class FormatterPanel extends javax.swing.JPanel {

    public enum Mode { JSON, SQL }

    static final String JSON_LABEL = "JSON";
    static final String SQL_LABEL = "SQL";
    static final String PASTE_LABEL = "貼上並格式化";
    static final String FORMAT_LABEL = "格式化";
    static final String MINIFY_LABEL = "壓縮";
    static final String ESCAPE_LABEL = "跳脫";
    static final String UNESCAPE_LABEL = "去跳脫";
    static final String COPY_LABEL = "複製結果";
    static final String CLEAR_LABEL = "清空";
    static final String READY = "貼上內容後按「格式化」";
    static final String PREFS_NODE = "com/example/punchclock/formatter";
    static final String SHOW_LABEL = "顯示隱藏字元：";
    static final String NEWLINE_LABEL = "↵ 換行";
    static final String TAB_LABEL = "→ Tab";
    static final String SPACE_LABEL = "· 空白";
    static final String SPECIAL_LABEL = "▯ 特殊空白";
    private static final int TOAST_MS = 2200;

    private final Consumer<String> clipboardWriter;
    private final Supplier<String> clipboardReader;
    private final CandyButton jsonTab;
    private final CandyButton sqlTab;
    private final CandyButton pasteButton;
    private final CandyButton formatButton;
    private final CandyButton minifyButton;
    private final CandyButton escapeButton;
    private final CandyButton unescapeButton;
    private final CandyButton copyButton;
    private final CandyButton clearButton;
    private final JComboBox<Integer> indentCombo;
    private final CandyCheckBox upperBox;
    private final InvisibleTextArea input = new InvisibleTextArea();
    private final InvisibleTextArea output = new InvisibleTextArea();
    private final Preferences prefs;
    private final ToggleChip newlineChip;
    private final ToggleChip tabChip;
    private final ToggleChip spaceChip;
    private final ToggleChip specialChip;
    private final JLabel status = new JLabel(READY);
    private final Timer statusTimer;
    private Mode mode = Mode.JSON;

    public FormatterPanel() {
        this(FormatterPanel::systemClipboardWrite, FormatterPanel::systemClipboardRead);
    }

    FormatterPanel(Consumer<String> clipboardWriter, Supplier<String> clipboardReader) {
        this(clipboardWriter, clipboardReader, Preferences.userRoot().node(PREFS_NODE));
    }

    FormatterPanel(Consumer<String> clipboardWriter, Supplier<String> clipboardReader, Preferences prefs) {
        super(new BorderLayout(0, 6));
        this.prefs = Objects.requireNonNull(prefs, "prefs");
        this.clipboardWriter = Objects.requireNonNull(clipboardWriter, "clipboardWriter");
        this.clipboardReader = Objects.requireNonNull(clipboardReader, "clipboardReader");
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 4));

        jsonTab = new CandyButton(JSON_LABEL, CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        sqlTab = new CandyButton(SQL_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        jsonTab.setFont(bold);
        sqlTab.setFont(bold);
        jsonTab.setToolTipText("JSON：美化、壓縮、跳脫與語法檢查");
        sqlTab.setToolTipText("SQL：換行縮排、關鍵字大小寫、壓成單行");
        jsonTab.addActionListener(e -> setMode(Mode.JSON));
        sqlTab.addActionListener(e -> setMode(Mode.SQL));

        indentCombo = new JComboBox<>(new DefaultComboBoxModel<>(new Integer[] {2, 4}));
        indentCombo.setSelectedItem(2);
        indentCombo.setFont(main);
        indentCombo.setBackground(CandyTheme.FIELD);
        indentCombo.setForeground(CandyTheme.INK);
        CandyComboBox.install(indentCombo);
        indentCombo.setToolTipText("縮排空白數");
        upperBox = new CandyCheckBox("關鍵字轉大寫", true);
        upperBox.setFont(main);
        upperBox.setToolTipText("取消勾選則保持關鍵字原本的大小寫");

        pasteButton = button(PASTE_LABEL, CandyButton.Variant.PRIMARY, bold, "讀取剪貼簿內容並立刻格式化");
        formatButton = button(FORMAT_LABEL, CandyButton.Variant.PRIMARY, bold, "依目前模式排版");
        minifyButton = button(MINIFY_LABEL, CandyButton.Variant.SECONDARY, bold, "壓成單行");
        escapeButton = button(ESCAPE_LABEL, CandyButton.Variant.SECONDARY, bold, "把內容轉成可放進 JSON 字串的跳脫文字");
        unescapeButton = button(UNESCAPE_LABEL, CandyButton.Variant.SECONDARY, bold, "還原 log 裡的 \\\" \\n 等跳脫字元");
        copyButton = button(COPY_LABEL, CandyButton.Variant.SECONDARY, bold, "把右邊結果複製到剪貼簿");
        clearButton = button(CLEAR_LABEL, CandyButton.Variant.DANGER, bold, "清空左右兩邊");
        copyButton.setEnabled(false);

        pasteButton.addActionListener(e -> pasteAndFormat());
        formatButton.addActionListener(e -> format());
        minifyButton.addActionListener(e -> minify());
        escapeButton.addActionListener(e -> escape());
        unescapeButton.addActionListener(e -> unescape());
        copyButton.addActionListener(e -> copyResult());
        clearButton.addActionListener(e -> clearAll());

        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 13);
        for (JTextArea a : new JTextArea[] {input, output}) {
            a.setFont(mono);
            a.setForeground(CandyTheme.INK);
            a.setBackground(CandyTheme.FIELD);
            a.setTabSize(4);
            a.setLineWrap(true);
            a.setMargin(new java.awt.Insets(4, 6, 4, 6));
        }
        output.setEditable(false);

        status.setFont(UiFonts.chinesePlain(12));
        status.setForeground(CandyTheme.MUTED);
        statusTimer = new Timer(TOAST_MS, e -> showStatus(READY, false));
        statusTimer.setRepeats(false);

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        top.setOpaque(false);
        top.add(jsonTab);
        top.add(sqlTab);
        top.add(Box.createHorizontalStrut(10));
        JLabel indentLabel = new JLabel("縮排");
        indentLabel.setFont(main);
        top.add(indentLabel);
        top.add(indentCombo);
        top.add(upperBox);

        newlineChip = chip(NEWLINE_LABEL, "換行：行尾顯示 ↵；Windows 的 \\r\\n 標成 CR↵，單獨的 \\r 標成 CR", bold);
        tabChip = chip(TAB_LABEL, "Tab 字元顯示成 →", bold);
        spaceChip = chip(SPACE_LABEL, "一般空白顯示淡淡的 ·，行尾多餘的空白另外標橘色", bold);
        specialChip = chip(SPECIAL_LABEL, "全形空白（藍）、NBSP（紅橘）、零寬字元（紫色細條）與其他特殊空白（青綠）用色塊標出", bold);
        newlineChip.setSelected(prefs.getBoolean("showNewline", false));
        tabChip.setSelected(prefs.getBoolean("showTab", false));
        spaceChip.setSelected(prefs.getBoolean("showSpace", false));
        specialChip.setSelected(prefs.getBoolean("showSpecial", false));
        applyInvisibleOptions(false);
        for (ToggleChip c : new ToggleChip[] {newlineChip, tabChip, spaceChip, specialChip}) {
            c.addActionListener(e -> applyInvisibleOptions(true));
        }
        JPanel invisibleRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        invisibleRow.setOpaque(false);
        JLabel showLabel = new JLabel(SHOW_LABEL);
        showLabel.setFont(main);
        invisibleRow.add(showLabel);
        invisibleRow.add(newlineChip);
        invisibleRow.add(tabChip);
        invisibleRow.add(spaceChip);
        invisibleRow.add(specialChip);

        JPanel north = new JPanel();
        north.setOpaque(false);
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        top.setAlignmentX(LEFT_ALIGNMENT);
        invisibleRow.setAlignmentX(LEFT_ALIGNMENT);
        north.add(top);
        north.add(Box.createVerticalStrut(4));
        north.add(invisibleRow);

        JPanel editors = new JPanel(new GridLayout(1, 2, 6, 0));
        editors.setOpaque(false);
        editors.add(editorCard("原文（貼在這裡）", bold, input));
        editors.add(editorCard("結果", bold, output));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttons.setOpaque(false);
        buttons.add(pasteButton);
        buttons.add(formatButton);
        buttons.add(minifyButton);
        buttons.add(escapeButton);
        buttons.add(unescapeButton);
        buttons.add(copyButton);
        buttons.add(clearButton);

        JPanel bottom = new JPanel();
        bottom.setOpaque(false);
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        buttons.setAlignmentX(LEFT_ALIGNMENT);
        status.setAlignmentX(LEFT_ALIGNMENT);
        status.setBorder(BorderFactory.createEmptyBorder(4, 6, 0, 0));
        bottom.add(buttons);
        bottom.add(status);

        add(north, BorderLayout.NORTH);
        add(editors, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(460, 380));
        applyModeUi();
    }

    private static ToggleChip chip(String text, String tip, Font font) {
        ToggleChip c = new ToggleChip(text);
        c.setFont(font);
        c.setToolTipText(tip);
        return c;
    }

    /** 四個開關合成顯示選項，只影響畫面；存到 Preferences 以便下次還在。 */
    private void applyInvisibleOptions(boolean persist) {
        InvisibleChars.Options o = new InvisibleChars.Options(newlineChip.isSelected(), tabChip.isSelected(),
                spaceChip.isSelected(), specialChip.isSelected());
        input.setOptions(o);
        output.setOptions(o);
        if (persist) {
            prefs.putBoolean("showNewline", o.newline);
            prefs.putBoolean("showTab", o.tab);
            prefs.putBoolean("showSpace", o.space);
            prefs.putBoolean("showSpecial", o.special);
        }
    }

    InvisibleChars.Options invisibleOptions() {
        return input.options();
    }

    ToggleChip chipForTest(String label) {
        for (ToggleChip c : new ToggleChip[] {newlineChip, tabChip, spaceChip, specialChip}) {
            if (c.getText().equals(label)) {
                return c;
            }
        }
        return null;
    }

    String inputText() {
        return input.getText();
    }

    JTextArea inputAreaForTest() {
        return input;
    }

    JTextArea outputAreaForTest() {
        return output;
    }

    /** 灰底立體風格的開關鈕：開啟時凹下去並加粗。 */
    static final class ToggleChip extends JToggleButton {
        ToggleChip(String text) {
            super(text);
            setFocusable(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setMargin(new java.awt.Insets(2, 8, 2, 8));
        }

        @Override
        public Dimension getPreferredSize() {
            java.awt.FontMetrics fm = getFontMetrics(getFont());
            return new Dimension(fm.stringWidth(getText()) + 22, fm.getHeight() + 10);
        }

        @Override
        protected void paintComponent(java.awt.Graphics graphics) {
            java.awt.Graphics2D g = (java.awt.Graphics2D) graphics.create();
            try {
                int w = getWidth() - 2;
                int h = getHeight() - 2;
                boolean on = isSelected() || (getModel().isPressed() && getModel().isArmed());
                if (on) {
                    com.example.ui.ClassicBevel.fillSunken(g, 1, 1, w, h, new java.awt.Color(0xE4, 0xE4, 0xD0));
                } else {
                    com.example.ui.ClassicBevel.fillRaised(g, 1, 1, w, h, com.example.ui.ClassicBevel.FACE);
                }
                g.setFont(on ? getFont().deriveFont(Font.BOLD) : getFont());
                java.awt.FontMetrics fm = g.getFontMetrics();
                g.setColor(isEnabled() ? CandyTheme.INK : CandyTheme.MUTED);
                int tx = 1 + (w - fm.stringWidth(getText())) / 2 + (on ? 1 : 0);
                int ty = 1 + (h - fm.getHeight()) / 2 + fm.getAscent() + (on ? 1 : 0);
                g.drawString(getText(), tx, ty);
            } finally {
                g.dispose();
            }
        }
    }

    private static CandyButton button(String text, CandyButton.Variant v, Font font, String tip) {
        CandyButton b = new CandyButton(text, v, CandyButton.Size.COMPACT);
        b.setFont(font);
        b.setToolTipText(tip);
        return b;
    }

    private JPanel editorCard(String title, Font bold, JTextArea area) {
        JPanel card = PanelFactory.createGroupPanel(title, bold);
        card.setLayout(new BorderLayout());
        JScrollPane scroll = new JScrollPane(area);
        scroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        card.add(scroll, BorderLayout.CENTER);
        return card;
    }

    // ---- 操作（package-private 供測試） ----

    void setMode(Mode next) {
        if (next == null || next == mode) {
            return;
        }
        mode = next;
        applyModeUi();
        showStatus(READY, false);
    }

    Mode mode() {
        return mode;
    }

    private void applyModeUi() {
        boolean json = mode == Mode.JSON;
        escapeButton.setVisible(json);
        unescapeButton.setVisible(json);
        upperBox.setVisible(!json);
        indentCombo.setSelectedItem(json ? 2 : 4);
        jsonTab.setText(json ? "● " + JSON_LABEL : JSON_LABEL);
        sqlTab.setText(json ? SQL_LABEL : "● " + SQL_LABEL);
        jsonTab.setFont(UiFonts.chineseBold(json ? 14 : 13));
        sqlTab.setFont(UiFonts.chineseBold(json ? 13 : 14));
        revalidate();
        repaint();
    }

    void setInput(String text) {
        input.setText(text == null ? "" : text);
    }

    String outputText() {
        return output.getText();
    }

    String statusText() {
        return status.getText();
    }

    private int indent() {
        Object v = indentCombo.getSelectedItem();
        return v instanceof Integer ? (Integer) v : 2;
    }

    void pasteAndFormat() {
        String clip = clipboardReader.get();
        if (clip == null || clip.trim().isEmpty()) {
            showStatus("剪貼簿沒有文字內容", true);
            return;
        }
        input.setText(clip);
        format();
    }

    void format() {
        String src = input.getText();
        if (src.trim().isEmpty()) {
            fail("請先在左邊貼上內容");
            return;
        }
        if (mode == Mode.JSON) {
            try {
                ok(JsonTools.pretty(src, indent()), "JSON 格式正確，已排版");
            } catch (JsonTools.SyntaxError e) {
                fail("JSON 有誤，" + e.describe());
            }
        } else {
            String r = SqlTools.format(src, new SqlTools.Options().indent(indent()).upperKeywords(upperBox.isSelected()));
            ok(r, "SQL 已排版");
        }
    }

    void minify() {
        String src = input.getText();
        if (src.trim().isEmpty()) {
            fail("請先在左邊貼上內容");
            return;
        }
        if (mode == Mode.JSON) {
            try {
                ok(JsonTools.minify(src), "已壓成單行");
            } catch (JsonTools.SyntaxError e) {
                fail("JSON 有誤，" + e.describe());
            }
        } else {
            ok(SqlTools.minify(src), "已壓成單行（-- 註解改成 /* */ 以免吃掉後面的 SQL）");
        }
    }

    void escape() {
        String src = input.getText();
        if (src.isEmpty()) {
            fail("請先在左邊貼上內容");
            return;
        }
        ok(JsonTools.escape(src), "已跳脫（可直接放進 JSON 字串）");
    }

    void unescape() {
        String src = input.getText();
        if (src.trim().isEmpty()) {
            fail("請先在左邊貼上內容");
            return;
        }
        try {
            ok(JsonTools.unescape(src), "已去跳脫");
        } catch (JsonTools.SyntaxError e) {
            fail("跳脫字元有誤，" + e.describe());
        }
    }

    void copyResult() {
        String r = output.getText();
        if (r.isEmpty()) {
            showStatus("還沒有結果可複製", true);
            return;
        }
        clipboardWriter.accept(r);
        showStatus("已複製結果（" + r.length() + " 字）", false);
    }

    void clearAll() {
        input.setText("");
        output.setText("");
        copyButton.setEnabled(false);
        showStatus(READY, false);
    }

    private void ok(String result, String message) {
        output.setText(result);
        output.setCaretPosition(0);
        copyButton.setEnabled(!result.isEmpty());
        showStatus(message, false);
    }

    private void fail(String message) {
        output.setText("");
        copyButton.setEnabled(false);
        showStatus(message, true);
    }

    private void showStatus(String text, boolean error) {
        status.setText(text);
        status.setForeground(error ? new java.awt.Color(0xB0, 0x20, 0x20) : CandyTheme.MUTED);
        statusTimer.stop();
        if (!READY.equals(text) && !error) {
            statusTimer.restart();
        }
    }

    private static void systemClipboardWrite(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    private static String systemClipboardRead() {
        try {
            return (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
        } catch (Exception e) {
            return "";
        }
    }
}
