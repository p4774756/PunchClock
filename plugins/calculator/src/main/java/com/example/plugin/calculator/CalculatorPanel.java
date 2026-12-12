package com.example.plugin.calculator;

import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.ClassicBevel;
import com.example.ui.UiFonts;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.function.Consumer;

/**
 * 「計算機」分頁：純四則運算（+ − × ÷）的經典計算機，Win95 灰底立體風格，完全離線。
 * 不跳窗、不出聲、不搶焦點。
 */
public final class CalculatorPanel extends JPanel {

    static final String COPY_LABEL = "複製";
    static final String GROUP_LABEL = "千分位";
    static final String COPIED = "已複製";
    static final String NOTHING_TO_COPY = "沒有可複製的結果";
    private static final int TOAST_MS = 1800;
    private static final Color ERROR_INK = new Color(160, 0, 0);
    /** 計算機本體最大寬高，視窗放大時置中、不會拉成一片。 */
    static final int BODY_WIDTH = 320;
    static final int BODY_HEIGHT = 380;

    static final String[][] KEYS = {
            {"C", "CE", "⌫", "÷"},
            {"7", "8", "9", "×"},
            {"4", "5", "6", "−"},
            {"1", "2", "3", "+"},
            {"±", "0", ".", "="},
    };

    private final Consumer<String> clipboardWriter;
    private final CalcSession session = new CalcSession();
    private boolean group = true;
    private String toast = "";
    private final Timer toastTimer;

    private final CandyButton copyButton = button(COPY_LABEL, 12);
    private final CandyButton groupButton = button(GROUP_LABEL, 12);
    private final JLabel expressionLabel = new JLabel(" ", SwingConstants.RIGHT);
    private final DisplayLabel resultLabel = new DisplayLabel();
    private final JLabel statusLabel = new JLabel(" ");
    private JPanel body;

    /** 計算機本體固定大小、置中；視窗太小時才跟著縮小。 */
    @Override
    public void doLayout() {
        if (body == null) {
            return;
        }
        Insets in = getInsets();
        int availW = Math.max(0, getWidth() - in.left - in.right);
        int availH = Math.max(0, getHeight() - in.top - in.bottom);
        int w = Math.min(BODY_WIDTH, availW);
        int h = Math.min(BODY_HEIGHT, availH);
        body.setBounds(in.left + (availW - w) / 2, in.top + (availH - h) / 2, w, h);
    }

    @Override
    public Dimension getPreferredSize() {
        Insets in = getInsets();
        return new Dimension(BODY_WIDTH + in.left + in.right, BODY_HEIGHT + in.top + in.bottom);
    }

    public CalculatorPanel(Consumer<String> clipboardWriter) {
        super(null);
        this.clipboardWriter = clipboardWriter == null ? s -> { } : clipboardWriter;
        setBackground(CandyTheme.PANEL);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        toastTimer = new Timer(TOAST_MS, e -> {
            toast = "";
            refresh();
        });
        toastTimer.setRepeats(false);

        JPanel body = new JPanel(new BorderLayout(0, 8));
        body.setOpaque(false);
        body.setName("calc-body");
        body.add(buildTop(), BorderLayout.NORTH);
        body.add(buildKeys(), BorderLayout.CENTER);
        this.body = body;
        add(body);

        installKeyBindings();
        refresh();
    }

    // ---- 對外（測試與外掛用）----

    /** 按一個鍵（畫面按鈕與鍵盤都走這裡）；鍵名見 {@link CalcSession#press}。 */
    public void press(String key) {
        toast = "";
        session.press(key);
        refresh();
    }

    public String expressionText() {
        return session.expressionLine();
    }

    public String resultText() {
        return session.resultLine();
    }

    public String statusText() {
        String s = session.statusLine();
        return !s.isEmpty() ? s : toast;
    }

    public boolean groupEnabled() {
        return group;
    }

    public void setGroupEnabled(boolean on) {
        group = on;
        session.setGroup(on);
        refresh();
    }

    public void copyResult() {
        String t = session.copyText();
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

    private JPanel buildTop() {
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setOpaque(false);

        JPanel display = new JPanel(new BorderLayout(0, 0));
        display.setBackground(Color.WHITE);
        display.setBorder(BorderFactory.createCompoundBorder(
                ClassicBevel.sunkenBorder(2), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        expressionLabel.setFont(UiFonts.chinesePlain(13));
        expressionLabel.setForeground(CandyTheme.MUTED);
        expressionLabel.setName("calc-expression");
        resultLabel.setName("calc-result");
        display.add(expressionLabel, BorderLayout.NORTH);
        display.add(resultLabel, BorderLayout.CENTER);
        top.add(display, BorderLayout.CENTER);

        JPanel status = new JPanel(new BorderLayout(6, 0));
        status.setOpaque(false);
        statusLabel.setFont(UiFonts.chinesePlain(12));
        statusLabel.setForeground(CandyTheme.MUTED);
        statusLabel.setName("calc-status");
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        tools.setOpaque(false);
        tools.add(groupButton);
        tools.add(copyButton);
        status.add(statusLabel, BorderLayout.CENTER);
        status.add(tools, BorderLayout.EAST);
        top.add(status, BorderLayout.SOUTH);
        copyButton.addActionListener(e -> copyResult());
        groupButton.setWidthTextHint(GROUP_LABEL);
        groupButton.addActionListener(e -> setGroupEnabled(!group));
        return top;
    }

    private JPanel buildKeys() {
        JPanel keys = new JPanel(new GridLayout(KEYS.length, 4, 4, 4));
        keys.setOpaque(false);
        keys.setName("calc-keys");
        for (String[] row : KEYS) {
            for (String k : row) {
                keys.add(keyButton(k));
            }
        }
        return keys;
    }

    /**
     * 按鍵字型：平台中文字型缺 ⌫、÷ 等符號時（例如 Linux 截圖環境會變成空框），改用有這些符號的 SansSerif。
     * Mac／Windows 的中文字型本來就有這些符號，不受影響。
     */
    static Font symbolFont(int size) {
        Font f = UiFonts.chineseBold(size);
        for (char c : "⌫÷×−±".toCharArray()) {
            if (!f.canDisplay(c)) {
                Font alt = new Font(Font.SANS_SERIF, Font.BOLD, size);
                return alt.canDisplay(c) ? alt : f;
            }
        }
        return f;
    }

    private CandyButton keyButton(String key) {
        CandyButton b = button(key, 17);
        b.setFont(symbolFont(17));
        b.setName("key-" + key);
        b.addActionListener(e -> press(key));
        b.setMinimumSize(new Dimension(10, 10));
        return b;
    }

    // ---- 重畫 ----

    private void refresh() {
        groupButton.setSunken(group);
        session.setGroup(group);
        expressionLabel.setText(expressionText().isEmpty() ? " " : expressionText());
        resultLabel.setText(resultText());
        boolean err = session.error() != null;
        resultLabel.setForeground(err ? ERROR_INK : CandyTheme.INK);
        String status = statusText();
        statusLabel.setText(status.isEmpty() ? " " : status);
        statusLabel.setForeground(err ? ERROR_INK : CandyTheme.MUTED);
        repaint();
    }

    private void showToast(String text) {
        toast = text;
        toastTimer.restart();
        refresh();
    }

    // ---- 鍵盤 ----

    private void installKeyBindings() {
        javax.swing.InputMap in = getInputMap(WHEN_IN_FOCUSED_WINDOW);
        javax.swing.ActionMap act = getActionMap();
        for (char ch : "0123456789.+-*/=,".toCharArray()) {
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
        bind(in, act, KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "delete", () -> press("CE"));
        bind(in, act, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "escape", () -> press("C"));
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
        if (ch >= '0' && ch <= '9' || "+-*/.".indexOf(ch) >= 0) {
            press(String.valueOf(ch));
        } else if (ch == '=') {
            press("=");
        } else if (ch == ',') {
            // 小算盤的小數點有些鍵盤是逗號
            press(".");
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
            setPreferredSize(new Dimension(100, 48));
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
                int size = 34;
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
}
