package com.example.plugin.calculator;

import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.ClassicBevel;
import com.example.ui.UiFonts;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 「計算機」分頁（#1792）：標準／程式進位兩種模式，Win95 灰底立體風格，完全離線。
 * 不跳窗、不出聲、不搶焦點；歷史紀錄只留在記憶體。
 */
public final class CalculatorPanel extends JPanel {

    public enum Mode { STANDARD, PROGRAMMER }

    static final String STANDARD_LABEL = "標準";
    static final String PROGRAMMER_LABEL = "程式";
    static final String COPY_LABEL = "複製結果";
    static final String GROUP_LABEL = "千分位";
    static final String HISTORY_OPEN = "歷史紀錄 ▾";
    static final String HISTORY_CLOSED = "歷史紀錄 ▸";
    static final String HISTORY_COPY = "複製所選";
    static final String HISTORY_CLEAR = "清除歷史";
    static final String COPIED = "已複製";
    static final String NOTHING_TO_COPY = "沒有可複製的結果";
    private static final int TOAST_MS = 1800;
    private static final Color ERROR_INK = new Color(160, 0, 0);

    private static final String[][] STANDARD_KEYS = {
            {"MC", "MR", "M+", "M-"},
            {"√", "x²", "1/x", "⌫"},
            {"(", ")", "CE", "C"},
            {"7", "8", "9", "÷"},
            {"4", "5", "6", "×"},
            {"1", "2", "3", "−"},
            {"±", "0", ".", "+"},
    };
    private static final String[][] PROGRAMMER_KEYS = {
            {"AND", "OR", "XOR", "NOT", "<<", ">>"},
            {"A", "B", "7", "8", "9", "÷"},
            {"C", "D", "4", "5", "6", "×"},
            {"E", "F", "1", "2", "3", "−"},
            {"±", "AC", "0", "⌫", "=", "+"},
    };
    private static final int[] BASES = {10, 16, 2, 8};
    private static final String[] BASE_NAMES = {"DEC", "HEX", "BIN", "OCT"};

    private final Consumer<String> clipboardWriter;
    private final CalcSession session = new CalcSession();
    private final ProgrammerCalc programmer = new ProgrammerCalc();
    private Mode mode = Mode.STANDARD;
    private boolean group = true;
    private String toast = "";
    private final Timer toastTimer;

    private final CandyButton standardTab = button(STANDARD_LABEL, 13);
    private final CandyButton programmerTab = button(PROGRAMMER_LABEL, 13);
    private final CandyButton historyToggle = button(HISTORY_CLOSED, 12);
    private final CandyButton copyButton = button(COPY_LABEL, 12);
    private final CandyButton groupButton = button(GROUP_LABEL, 12);
    private final JLabel expressionLabel = new JLabel(" ", SwingConstants.RIGHT);
    private final DisplayLabel resultLabel = new DisplayLabel();
    private final JLabel memoryLabel = new JLabel(" ");
    private final JLabel statusLabel = new JLabel(" ");
    private final JPanel historyPanel = new JPanel(new BorderLayout(0, 4));
    private final DefaultListModel<CalcSession.Entry> historyModel = new DefaultListModel<>();
    private final JList<CalcSession.Entry> historyList = new JList<>(historyModel);
    private final JPanel basePanel = new JPanel();
    private final BaseRow[] baseRows = new BaseRow[4];
    private final CardLayout keyCards = new CardLayout();
    private final JPanel keyHost = new JPanel(keyCards);
    private final Map<String, CandyButton> programmerButtons = new HashMap<>();
    private boolean historyVisible;

    public CalculatorPanel(Consumer<String> clipboardWriter) {
        super(new BorderLayout(0, 6));
        this.clipboardWriter = clipboardWriter == null ? s -> { } : clipboardWriter;
        setBackground(CandyTheme.PANEL);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        toastTimer = new Timer(TOAST_MS, e -> {
            toast = "";
            refresh();
        });
        toastTimer.setRepeats(false);

        add(buildHeader(), BorderLayout.NORTH);
        JPanel center = new JPanel(new BorderLayout(0, 6));
        center.setOpaque(false);
        center.add(buildTop(), BorderLayout.NORTH);
        keyHost.setOpaque(false);
        keyHost.add(buildStandardKeys(), Mode.STANDARD.name());
        keyHost.add(buildProgrammerKeys(), Mode.PROGRAMMER.name());
        center.add(keyHost, BorderLayout.CENTER);
        add(center, BorderLayout.CENTER);

        installKeyBindings();
        setMode(Mode.STANDARD);
    }

    // ---- 對外（測試與外掛用）----

    public Mode mode() {
        return mode;
    }

    public void setMode(Mode m) {
        mode = m == null ? Mode.STANDARD : m;
        standardTab.setSunken(mode == Mode.STANDARD);
        programmerTab.setSunken(mode == Mode.PROGRAMMER);
        keyCards.show(keyHost, mode.name());
        refresh();
    }

    /** 按一個鍵（畫面按鈕與鍵盤都走這裡）；鍵名見 {@link CalcSession#press}、{@link ProgrammerCalc#press}。 */
    public void press(String key) {
        toast = "";
        if (mode == Mode.STANDARD) {
            session.press(key);
        } else {
            programmer.press(key);
        }
        refresh();
    }

    public String expressionText() {
        return mode == Mode.STANDARD ? session.expressionLine() : programmer.expressionLine();
    }

    public String resultText() {
        return mode == Mode.STANDARD ? session.resultLine() : programmer.resultLine(programmer.base() != 10 || group);
    }

    public String statusText() {
        String s = mode == Mode.STANDARD ? session.statusLine() : programmer.statusLine();
        return !s.isEmpty() ? s : toast;
    }

    /** 程式模式第 base 進位那一列顯示的文字（已分組）。 */
    public String baseText(int base) {
        return ProgrammerCalc.format(programmer.value(), base, base != 10 || group);
    }

    public int programmerBase() {
        return programmer.base();
    }

    public void setProgrammerBase(int base) {
        programmer.setBase(base);
        refresh();
    }

    public boolean memoryActive() {
        return session.hasMemory();
    }

    public boolean historyVisible() {
        return historyVisible;
    }

    public void setHistoryVisible(boolean visible) {
        historyVisible = visible;
        refresh();
    }

    public int historyCount() {
        return historyModel.size();
    }

    public boolean groupEnabled() {
        return group;
    }

    public void setGroupEnabled(boolean on) {
        group = on;
        session.setGroup(on);
        refresh();
    }

    /** 點歷史紀錄第 index 筆：選取並把結果帶回來。 */
    public void selectHistory(int index) {
        if (index < 0 || index >= historyModel.size()) {
            return;
        }
        historyList.setSelectedIndex(index);
        session.loadHistory(index);
        refreshDisplay();
    }

    public void copySelectedHistory() {
        int i = historyList.getSelectedIndex();
        String t = session.historyResultText(i);
        if (t == null) {
            showToast("請先選一筆紀錄");
            return;
        }
        clipboardWriter.accept(t);
        showToast(COPIED);
    }

    public void clearHistory() {
        session.clearHistory();
        refresh();
    }

    public void copyResult() {
        String t = mode == Mode.STANDARD ? session.copyText() : programmer.copyText();
        if (t == null) {
            showToast(NOTHING_TO_COPY);
            return;
        }
        clipboardWriter.accept(t);
        showToast(COPIED);
    }

    public static Consumer<String> systemClipboard() {
        return text -> {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            } catch (RuntimeException ignored) {
                // 剪貼簿被別的程式占用時不要吵人
            }
        };
    }

    // ---- 版面 ----

    private static CandyButton button(String text, int fontSize) {
        CandyButton b = new CandyButton(text, CandyButton.Variant.PRIMARY, CandyButton.Size.COMPACT);
        b.setFont(UiFonts.chineseBold(fontSize));
        b.setFocusable(false);
        return b;
    }

    private JPanel buildHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        left.setOpaque(false);
        left.add(standardTab);
        left.add(programmerTab);
        header.add(left, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        right.setOpaque(false);
        right.add(historyToggle);
        header.add(right, BorderLayout.EAST);
        standardTab.addActionListener(e -> setMode(Mode.STANDARD));
        programmerTab.addActionListener(e -> setMode(Mode.PROGRAMMER));
        historyToggle.setWidthTextHint(HISTORY_OPEN);
        historyToggle.addActionListener(e -> setHistoryVisible(!historyVisible));
        return header;
    }

    private JPanel buildTop() {
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));

        JPanel display = new JPanel(new BorderLayout(0, 0));
        display.setBackground(Color.WHITE);
        display.setBorder(BorderFactory.createCompoundBorder(
                ClassicBevel.sunkenBorder(2), BorderFactory.createEmptyBorder(4, 6, 4, 6)));
        expressionLabel.setFont(UiFonts.chinesePlain(13));
        expressionLabel.setForeground(CandyTheme.MUTED);
        expressionLabel.setName("calc-expression");
        resultLabel.setName("calc-result");
        display.add(expressionLabel, BorderLayout.NORTH);
        display.add(resultLabel, BorderLayout.CENTER);
        display.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(display);
        top.add(Box.createVerticalStrut(4));

        JPanel status = new JPanel(new BorderLayout(6, 0));
        status.setOpaque(false);
        memoryLabel.setFont(UiFonts.chineseBold(12));
        memoryLabel.setForeground(CandyTheme.INK);
        memoryLabel.setPreferredSize(new Dimension(22, 20));
        statusLabel.setFont(UiFonts.chinesePlain(12));
        statusLabel.setForeground(CandyTheme.MUTED);
        statusLabel.setName("calc-status");
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        tools.setOpaque(false);
        tools.add(groupButton);
        tools.add(copyButton);
        status.add(memoryLabel, BorderLayout.WEST);
        status.add(statusLabel, BorderLayout.CENTER);
        status.add(tools, BorderLayout.EAST);
        status.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(status);
        copyButton.addActionListener(e -> copyResult());
        groupButton.setWidthTextHint(GROUP_LABEL);
        groupButton.addActionListener(e -> setGroupEnabled(!group));

        buildHistory();
        historyPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(Box.createVerticalStrut(4));
        top.add(historyPanel);

        buildBaseRows();
        basePanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(basePanel);
        return top;
    }

    private void buildHistory() {
        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyList.setFocusable(false);
        historyList.setFixedCellHeight(22);
        historyList.setCellRenderer(new HistoryRenderer());
        historyList.setName("calc-history");
        historyList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int i = historyList.locationToIndex(e.getPoint());
                if (i < 0 || !historyList.getCellBounds(i, i).contains(e.getPoint())) {
                    return;
                }
                selectHistory(i);
                if (e.getClickCount() >= 2) {
                    copySelectedHistory();
                }
            }
        });
        JScrollPane scroll = new JScrollPane(historyList);
        scroll.setBorder(ClassicBevel.sunkenBorder(1));
        scroll.getViewport().setBackground(Color.WHITE);
        scroll.setPreferredSize(new Dimension(100, 112));
        scroll.setFocusable(false);
        historyPanel.setOpaque(false);
        historyPanel.add(scroll, BorderLayout.CENTER);

        JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        foot.setOpaque(false);
        JLabel hint = new JLabel("點一筆帶回結果，連點兩下複製");
        hint.setFont(UiFonts.chinesePlain(12));
        hint.setForeground(CandyTheme.MUTED);
        CandyButton copy = button(HISTORY_COPY, 12);
        CandyButton clear = button(HISTORY_CLEAR, 12);
        copy.addActionListener(e -> copySelectedHistory());
        clear.addActionListener(e -> clearHistory());
        JPanel footWrap = new JPanel(new BorderLayout());
        footWrap.setOpaque(false);
        footWrap.add(hint, BorderLayout.WEST);
        foot.add(copy);
        foot.add(clear);
        footWrap.add(foot, BorderLayout.EAST);
        historyPanel.add(footWrap, BorderLayout.SOUTH);
    }

    private void buildBaseRows() {
        basePanel.setOpaque(false);
        basePanel.setLayout(new BoxLayout(basePanel, BoxLayout.Y_AXIS));
        for (int i = 0; i < BASES.length; i++) {
            baseRows[i] = new BaseRow(BASES[i], BASE_NAMES[i]);
            baseRows[i].setAlignmentX(Component.LEFT_ALIGNMENT);
            if (i > 0) {
                basePanel.add(Box.createVerticalStrut(2));
            }
            basePanel.add(baseRows[i]);
        }
    }

    private JPanel buildStandardKeys() {
        JPanel keys = new JPanel(new GridBagLayout());
        keys.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.weightx = 1;
        c.weighty = 1;
        c.insets = new Insets(2, 2, 2, 2);
        for (int r = 0; r < STANDARD_KEYS.length; r++) {
            for (int col = 0; col < STANDARD_KEYS[r].length; col++) {
                c.gridx = col;
                c.gridy = r;
                c.gridwidth = 1;
                keys.add(keyButton(STANDARD_KEYS[r][col], null), c);
            }
        }
        c.gridy = STANDARD_KEYS.length;
        c.gridx = 0;
        c.gridwidth = 1;
        keys.add(keyButton("%", null), c);
        c.gridx = 1;
        c.gridwidth = 3;
        keys.add(keyButton("=", null), c);
        return keys;
    }

    private JPanel buildProgrammerKeys() {
        JPanel keys = new JPanel(new GridLayout(PROGRAMMER_KEYS.length, 6, 4, 4));
        keys.setOpaque(false);
        keys.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        for (String[] row : PROGRAMMER_KEYS) {
            for (String k : row) {
                keys.add(keyButton(k, programmerButtons));
            }
        }
        return keys;
    }

    private CandyButton keyButton(String key, Map<String, CandyButton> sink) {
        CandyButton b = button(key, key.length() > 2 ? 12 : 15);
        b.setName((sink == null ? "key-" : "pkey-") + key);
        b.addActionListener(e -> press(key));
        b.setMinimumSize(new Dimension(10, 10));
        if (sink != null) {
            sink.put(key, b);
        }
        return b;
    }

    // ---- 重畫 ----

    private void refresh() {
        boolean std = mode == Mode.STANDARD;
        historyToggle.setVisible(std);
        historyToggle.setText(historyVisible ? HISTORY_OPEN : HISTORY_CLOSED);
        historyPanel.setVisible(std && historyVisible);
        basePanel.setVisible(!std);
        groupButton.setSunken(group);
        session.setGroup(group);
        if (historyModel.size() != session.history().size() || historyChanged()) {
            int sel = historyList.getSelectedIndex();
            historyModel.clear();
            for (CalcSession.Entry e : session.history()) {
                historyModel.addElement(e);
            }
            if (sel >= 0 && sel < historyModel.size() && session.isDone()) {
                historyList.setSelectedIndex(sel);
            } else {
                historyList.clearSelection();
            }
        }
        if (!std) {
            for (int i = 0; i < BASES.length; i++) {
                baseRows[i].update();
            }
            for (Map.Entry<String, CandyButton> e : programmerButtons.entrySet()) {
                String k = e.getKey();
                if (k.length() == 1 && Character.digit(k.charAt(0), 16) >= 0) {
                    e.getValue().setEnabled(ProgrammerCalc.digitAllowed(Character.digit(k.charAt(0), 16), programmer.base()));
                }
            }
        }
        if (!session.isDone() && historyList.getSelectedIndex() >= 0) {
            historyList.clearSelection();
        }
        refreshDisplay();
        revalidate();
        repaint();
    }

    private boolean historyChanged() {
        if (historyModel.size() == 0) {
            return false;
        }
        return historyModel.get(0) != session.history().get(0);
    }

    private void refreshDisplay() {
        expressionLabel.setText(expressionText().isEmpty() ? " " : expressionText());
        String result = resultText();
        resultLabel.setText(result);
        boolean err = mode == Mode.STANDARD ? session.error() != null : programmer.error() != null;
        resultLabel.setForeground(err ? ERROR_INK : CandyTheme.INK);
        memoryLabel.setText(mode == Mode.STANDARD && session.hasMemory() ? "M" : " ");
        String status = statusText();
        statusLabel.setText(status.isEmpty() ? " " : status);
        statusLabel.setForeground(err ? ERROR_INK : CandyTheme.MUTED);
        if (historyVisible && mode == Mode.STANDARD) {
            historyList.repaint();
        }
    }

    private void showToast(String text) {
        toast = text;
        toastTimer.restart();
        refreshDisplay();
    }

    // ---- 鍵盤 ----

    private void installKeyBindings() {
        javax.swing.InputMap in = getInputMap(WHEN_IN_FOCUSED_WINDOW);
        javax.swing.ActionMap act = getActionMap();
        String typedChars = "0123456789.+-*/()=%abcdefABCDEF&|^~<>,";
        for (char ch : typedChars.toCharArray()) {
            String name = "typed-" + (int) ch;
            in.put(KeyStroke.getKeyStroke(Character.valueOf(ch)), name);
            act.put(name, new AbstractAction() {
                private static final long serialVersionUID = 1L;

                @Override
                public void actionPerformed(ActionEvent e) {
                    typed(ch);
                }
            });
        }
        bind(in, act, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "enter", () -> press("="));
        bind(in, act, KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "back", () -> press("⌫"));
        bind(in, act, KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "delete",
                () -> press(mode == Mode.STANDARD ? "CE" : "AC"));
        bind(in, act, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "escape",
                () -> press(mode == Mode.STANDARD ? "C" : "AC"));
        int mask = System.getProperty("os.name", "").toLowerCase().contains("mac")
                ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
        bind(in, act, KeyStroke.getKeyStroke(KeyEvent.VK_C, mask), "copy", this::copyResult);
    }

    private static void bind(javax.swing.InputMap in, javax.swing.ActionMap act, KeyStroke ks, String name, Runnable r) {
        in.put(ks, name);
        act.put(name, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    /** 鍵盤打字（KEY_TYPED 字元）對應到按鍵。 */
    public void typed(char ch) {
        if (mode == Mode.STANDARD) {
            if (ch >= '0' && ch <= '9' || "+-*/().%".indexOf(ch) >= 0) {
                press(String.valueOf(ch));
            } else if (ch == '=') {
                press("=");
            } else if (ch == ',') {
                // 小算盤的小數點有些鍵盤是逗號
                press(".");
            }
            return;
        }
        switch (ch) {
            case '&':
                press("AND");
                return;
            case '|':
                press("OR");
                return;
            case '^':
                press("XOR");
                return;
            case '~':
                press("NOT");
                return;
            case '<':
                press("<<");
                return;
            case '>':
                press(">>");
                return;
            case '=':
                press("=");
                return;
            case '+':
            case '-':
            case '*':
            case '/':
                press(String.valueOf(ch));
                return;
            default:
                if (Character.digit(ch, 16) >= 0) {
                    press(String.valueOf(Character.toUpperCase(ch)));
                }
        }
    }

    // ---- 元件 ----

    /** 大字結果：靠右、字太長時自動縮小。 */
    static final class DisplayLabel extends JComponent {
        private static final long serialVersionUID = 1L;
        private String text = "0";

        DisplayLabel() {
            setForeground(CandyTheme.INK);
            setOpaque(false);
            setPreferredSize(new Dimension(100, 46));
        }

        void setText(String t) {
            text = t == null ? "" : t;
            repaint();
        }

        String text() {
            return text;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                int avail = Math.max(10, getWidth() - 4);
                int size = 30;
                Font f = UiFonts.latinBold(size);
                FontMetrics fm = g.getFontMetrics(f);
                while (size > 11 && fm.stringWidth(text) > avail) {
                    size--;
                    f = UiFonts.latinBold(size);
                    fm = g.getFontMetrics(f);
                }
                g.setFont(f);
                g.setColor(getForeground());
                int x = getWidth() - 2 - fm.stringWidth(text);
                int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
                g.drawString(text, Math.max(0, x), y);
            } finally {
                g.dispose();
            }
        }
    }

    /** 歷史紀錄的一列；選取列用深藍底白字（對比 ≥ 4.5）。 */
    private final class HistoryRenderer extends JLabel implements javax.swing.ListCellRenderer<CalcSession.Entry> {
        private static final long serialVersionUID = 1L;

        HistoryRenderer() {
            setOpaque(true);
            setFont(UiFonts.chinesePlain(13));
            setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends CalcSession.Entry> list, CalcSession.Entry value,
                                                      int index, boolean selected, boolean focus) {
            setText(value == null ? "" : value.expression + " = " + NumFmt.display(value.value, group));
            setBackground(selected ? CandyTheme.ROW_SELECT : (index % 2 == 0 ? CandyTheme.ROW : CandyTheme.ROW_ALT));
            setForeground(selected ? CandyTheme.PINK_INK : CandyTheme.INK);
            return this;
        }
    }

    /** 程式模式的一個進位列；目前進位用深藍底白字，點一下就切換。 */
    private final class BaseRow extends JPanel {
        private static final long serialVersionUID = 1L;
        private final int base;
        private final JLabel name = new JLabel();
        private final JLabel value = new JLabel("", SwingConstants.RIGHT);

        BaseRow(int base, String label) {
            super(new BorderLayout(8, 0));
            this.base = base;
            setName("base-" + label);
            setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
            name.setText(label);
            name.setFont(UiFonts.latinBold(12));
            name.setPreferredSize(new Dimension(36, 18));
            value.setFont(new Font(Font.MONOSPACED, Font.PLAIN, base == 2 ? 11 : 13));
            add(name, BorderLayout.WEST);
            add(value, BorderLayout.CENTER);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter click = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    setProgrammerBase(BaseRow.this.base);
                }
            };
            addMouseListener(click);
            name.addMouseListener(click);
            value.addMouseListener(click);
        }

        void update() {
            boolean sel = programmer.base() == base;
            Color bg = sel ? CandyTheme.ROW_SELECT : Color.WHITE;
            Color fg = sel ? CandyTheme.PINK_INK : CandyTheme.INK;
            setBackground(bg);
            name.setForeground(fg);
            value.setForeground(fg);
            boolean grp = base != 10 || group;
            String text = ProgrammerCalc.format(programmer.value(), base, grp);
            value.setText(base == 2 ? twoLines(text) : text);
        }

        /** 64 位元二進位一行放不下：超過 8 組（32 位元）就拆成兩行。 */
        private String twoLines(String bits) {
            String[] g = bits.split(" ");
            if (g.length <= 8) {
                return bits;
            }
            int cut = g.length - 8;
            return "<html><div align=right>" + String.join(" ", java.util.Arrays.copyOfRange(g, 0, cut))
                    + "<br>" + String.join(" ", java.util.Arrays.copyOfRange(g, cut, g.length)) + "</div></html>";
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }
}
