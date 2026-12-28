package com.example.plugin.taiwanid;

import com.example.plugin.taiwanid.TaiwanIdGenerator.DocType;
import com.example.plugin.taiwanid.TaiwanIdGenerator.Gender;
import com.example.plugin.taiwanid.TaiwanIdGenerator.Region;
import com.example.plugin.taiwanid.TaiwanIdGenerator.Validation;
import com.example.ui.CandyButton;
import com.example.ui.CandyComboBox;
import com.example.ui.CandyTextField;
import com.example.ui.CandyTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.Consumer;

/**
 * 「身分證產生器」分頁：產生、複製與驗碼，外觀跟其他 SysHelper 分頁一樣是 Win95 灰斜角。
 */
public final class TaiwanIdPanel extends JPanel {

    static final String RANDOM_LABEL = "隨機";
    static final String COPY_LABEL = "複製";
    static final String VERIFY_HINT = "貼上或輸入即可驗證";
    private static final int TOAST_MS = 1600;

    private final Random random;
    private final Consumer<String> clipboard;
    private final JComboBox<DocType> docTypeCombo;
    private final JComboBox<RegionOption> regionCombo;
    private final JComboBox<GenderOption> genderCombo;
    private final CandyButton generateButton;
    private final CandyButton copyButton;
    private final CandyTextField resultField;
    private final JLabel resultBrief;
    private final CandyTextField verifyField;
    private final JLabel verifyResult;
    private final JLabel toastLabel;
    private final Timer toastTimer;
    private String currentId;

    public TaiwanIdPanel() {
        this(new Random(), TaiwanIdPanel::copyToSystemClipboard);
    }

    TaiwanIdPanel(Random random, Consumer<String> clipboard) {
        super(new BorderLayout());
        this.random = Objects.requireNonNull(random, "random");
        this.clipboard = Objects.requireNonNull(clipboard, "clipboard");

        Font mainFont = UiFonts.chinesePlain(13);
        Font boldFont = UiFonts.chineseBold(13);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 4));

        docTypeCombo = new JComboBox<>(DocType.values());
        docTypeCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                return super.getListCellRendererComponent(list,
                        value instanceof DocType ? ((DocType) value).label() : value, index, isSelected, cellHasFocus);
            }
        });
        docTypeCombo.setToolTipText("身分證、新式居留證（第 2 碼 8／9）、舊式居留證（第 2 碼 A–D）");
        styleCombo(docTypeCombo, mainFont);
        regionCombo = new JComboBox<>(regionOptions());
        styleCombo(regionCombo, mainFont);
        genderCombo = new JComboBox<>(genderOptions());
        styleCombo(genderCombo, mainFont);

        generateButton = new CandyButton("產生", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        generateButton.setFont(boldFont);
        generateButton.setToolTipText("依證件、縣市與性別產生一組號碼");
        copyButton = new CandyButton(COPY_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        copyButton.setFont(boldFont);
        copyButton.setToolTipText("複製產生的號碼");
        copyButton.setEnabled(false);

        resultField = new CandyTextField("", 12);
        resultField.setEditable(false);
        resultField.setFont(new Font(Font.MONOSPACED, Font.BOLD, 18));
        resultField.setForeground(CandyTheme.INK);
        resultField.setToolTipText("產生的號碼，可選取後自行複製");
        resultBrief = new JLabel(" ");
        resultBrief.setFont(mainFont);
        resultBrief.setForeground(CandyTheme.MUTED);

        verifyField = new CandyTextField("", 12);
        verifyField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 16));
        verifyField.setToolTipText("貼上或輸入身分證、新式或舊式居留證號碼，即時驗證並顯示縣市與性別");
        ((AbstractDocument) verifyField.getDocument()).setDocumentFilter(new IdFilter());
        verifyResult = new JLabel(VERIFY_HINT);
        verifyResult.setFont(mainFont);
        verifyResult.setForeground(CandyTheme.MUTED);

        toastLabel = new JLabel(" ");
        toastLabel.setFont(UiFonts.chinesePlain(12));
        toastLabel.setForeground(toastForeground(darkTheme()));
        toastTimer = new Timer(TOAST_MS, e -> toastLabel.setText(" "));
        toastTimer.setRepeats(false);

        generateButton.addActionListener(e -> generate());
        copyButton.addActionListener(e -> copyResult());
        verifyField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                verifyNow();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                verifyNow();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                verifyNow();
            }
        });

        JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.add(buildGenerateCard(boldFont, mainFont));
        stack.add(Box.createVerticalStrut(6));
        stack.add(buildResultCard(boldFont));
        stack.add(Box.createVerticalStrut(6));
        stack.add(buildVerifyCard(boldFont, mainFont));
        stack.add(Box.createVerticalStrut(6));
        JLabel disclaimer = new JLabel("僅供開發測試使用");
        disclaimer.setFont(UiFonts.chinesePlain(11));
        disclaimer.setForeground(CandyTheme.MUTED);
        disclaimer.setAlignmentX(LEFT_ALIGNMENT);
        stack.add(disclaimer);
        add(stack, BorderLayout.NORTH);
    }

    private JComponent buildGenerateCard(Font boldFont, Font mainFont) {
        JPanel card = PanelFactory.createGroupPanel("產生", boldFont);
        card.setLayout(new BorderLayout());
        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(1, 2, 1, 8);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridy = 0;
        addField(form, c, 0, "證件", mainFont, docTypeCombo);
        addField(form, c, 1, "縣市", mainFont, regionCombo);
        addField(form, c, 2, "性別", mainFont, genderCombo);
        c.gridx = 0;
        c.gridy = 3;
        c.gridwidth = 2;
        c.fill = GridBagConstraints.NONE;
        c.insets = new Insets(6, 2, 2, 2);
        form.add(generateButton, c);
        card.add(form, BorderLayout.CENTER);
        card.setAlignmentX(LEFT_ALIGNMENT);
        return card;
    }

    private JComponent buildResultCard(Font boldFont) {
        JPanel card = PanelFactory.createGroupPanel("結果", boldFont);
        card.setLayout(new BorderLayout(0, 4));
        JPanel row = new JPanel();
        row.setOpaque(false);
        row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
        int h = Math.max(resultField.getPreferredSize().height, copyButton.getPreferredSize().height);
        resultField.setPreferredSize(new Dimension(200, h));
        resultField.setMaximumSize(new Dimension(Integer.MAX_VALUE, h));
        resultField.setAlignmentY(Component.CENTER_ALIGNMENT);
        copyButton.setAlignmentY(Component.CENTER_ALIGNMENT);
        row.add(resultField);
        row.add(Box.createHorizontalStrut(6));
        row.add(copyButton);
        card.add(row, BorderLayout.NORTH);
        JPanel footer = new JPanel();
        footer.setOpaque(false);
        footer.setLayout(new BoxLayout(footer, BoxLayout.X_AXIS));
        footer.add(resultBrief);
        footer.add(Box.createHorizontalStrut(8));
        footer.add(toastLabel);
        footer.add(Box.createHorizontalGlue());
        card.add(footer, BorderLayout.SOUTH);
        card.setAlignmentX(LEFT_ALIGNMENT);
        return card;
    }

    private JComponent buildVerifyCard(Font boldFont, Font mainFont) {
        JPanel card = PanelFactory.createGroupPanel("驗碼", boldFont);
        card.setLayout(new BorderLayout(0, 6));
        verifyField.setMaximumSize(new Dimension(Integer.MAX_VALUE, verifyField.getPreferredSize().height));
        verifyField.setAlignmentX(LEFT_ALIGNMENT);
        card.add(verifyField, BorderLayout.NORTH);
        card.add(verifyResult, BorderLayout.CENTER);
        card.setAlignmentX(LEFT_ALIGNMENT);
        return card;
    }

    private static void addField(JPanel form, GridBagConstraints c, int row, String label, Font font, JComponent field) {
        c.gridy = row;
        c.gridx = 0;
        c.weightx = 0;
        c.gridwidth = 1;
        c.fill = GridBagConstraints.NONE;
        JLabel caption = new JLabel(label);
        caption.setFont(font);
        form.add(caption, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(field, c);
    }

    private static void styleCombo(JComboBox<?> combo, Font font) {
        combo.setFont(font);
        combo.setBackground(CandyTheme.FIELD);
        combo.setForeground(CandyTheme.INK);
        CandyComboBox.install(combo);
    }

    private static RegionOption[] regionOptions() {
        List<RegionOption> options = new ArrayList<>();
        options.add(new RegionOption(null));
        for (Region region : TaiwanIdGenerator.ACTIVE_REGIONS) {
            options.add(new RegionOption(region));
        }
        return options.toArray(RegionOption[]::new);
    }

    private static GenderOption[] genderOptions() {
        return new GenderOption[] {
                new GenderOption(null),
                new GenderOption(Gender.MALE),
                new GenderOption(Gender.FEMALE)
        };
    }

    void generate() {
        RegionOption region = (RegionOption) regionCombo.getSelectedItem();
        GenderOption gender = (GenderOption) genderCombo.getSelectedItem();
        DocType type = (DocType) docTypeCombo.getSelectedItem();
        showId(TaiwanIdGenerator.generate(
                type == null ? DocType.ID : type,
                region == null ? null : region.region(),
                gender == null ? null : gender.gender(),
                random));
    }

    private void showId(String id) {
        currentId = id == null || id.isBlank() ? null : id;
        resultField.setText(currentId == null ? "" : currentId);
        resultField.setCaretPosition(0);
        String brief = currentId == null ? "" : TaiwanIdGenerator.validate(currentId).brief();
        resultBrief.setText(brief.isEmpty() ? " " : "（" + brief + "）");
        copyButton.setEnabled(currentId != null);
    }

    void copyResult() {
        if (currentId == null) {
            return;
        }
        copyText(currentId);
        showToast("已複製 " + currentId);
    }

    private void copyText(String text) {
        clipboard.accept(text);
    }

    private void verifyNow() {
        String text = verifyField.getText();
        if (text == null || text.isBlank()) {
            verifyResult.setText(VERIFY_HINT);
            verifyResult.setForeground(CandyTheme.MUTED);
            return;
        }
        Validation result = TaiwanIdGenerator.validate(text);
        verifyResult.setText(result.message());
        verifyResult.setForeground(result.valid() ? new java.awt.Color(0, 96, 0) : new java.awt.Color(160, 0, 0));
    }

    private void showToast(String text) {
        toastLabel.setText(text);
        toastTimer.restart();
    }

    String currentIdForTests() {
        return currentId;
    }

    String resultTextForTests() {
        return resultField.getText();
    }

    String resultBriefForTests() {
        return resultBrief.getText().trim();
    }

    CandyTextField resultFieldForTests() {
        return resultField;
    }

    boolean copyEnabledForTests() {
        return copyButton.isEnabled();
    }

    boolean hasCountSelectorForTests() {
        return hasLabel(this, "數量");
    }

    private static boolean hasLabel(java.awt.Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JLabel && text.equals(((JLabel) child).getText())) {
                return true;
            }
            if (child instanceof java.awt.Container && hasLabel((java.awt.Container) child, text)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 「已複製 …」提示字顏色：BBS 深黑主題用亮青 #00D7D7（原本的 CandyTheme.PINK 在深黑主題是深藍 #0038A8，
     * 配深底只有約 2:1），經典灰底維持原本的深藍 (0, 0, 128)。
     */
    static Color toastForeground(boolean bbs) {
        return bbs ? new Color(0x00, 0xD7, 0xD7) : new Color(0, 0, 128);
    }

    /**
     * 目前是否為 BBS 深黑主題。不直接參照 UiTheme：身分證外掛也要能在舊版主程式（例如 v4.4.30）載入，
     * 那些版本還沒有 UiTheme。改看 CandyTheme.NIGHT：深色代表 BBS 深黑主題。
     */
    static boolean darkTheme() {
        Color night = CandyTheme.NIGHT;
        return night.getRed() + night.getGreen() + night.getBlue() < 3 * 0x40;
    }

    Color toastForegroundForTests() {
        return toastLabel.getForeground();
    }

    String toastForTests() {
        return toastLabel.getText();
    }

    String verifyMessageForTests() {
        return verifyResult.getText();
    }

    List<String> buttonLabelsForTests() {
        List<String> labels = new ArrayList<>();
        collectButtonLabels(this, labels);
        return labels;
    }

    private static void collectButtonLabels(java.awt.Container root, List<String> labels) {
        for (Component child : root.getComponents()) {
            if (child instanceof javax.swing.JButton) {
                String text = ((javax.swing.JButton) child).getText();
                if (text != null && !text.isBlank()) {
                    labels.add(text);
                }
            }
            if (child instanceof java.awt.Container) {
                collectButtonLabels((java.awt.Container) child, labels);
            }
        }
    }

    void selectRegionForTests(Character letter) {
        for (int i = 0; i < regionCombo.getItemCount(); i++) {
            RegionOption option = regionCombo.getItemAt(i);
            if (letter == null && option.region() == null) {
                regionCombo.setSelectedIndex(i);
                return;
            }
            if (letter != null && option.region() != null && option.region().letter() == letter) {
                regionCombo.setSelectedIndex(i);
                return;
            }
        }
    }

    void selectDocTypeForTests(DocType type) {
        docTypeCombo.setSelectedItem(type);
    }

    void selectGenderForTests(Gender gender) {
        for (int i = 0; i < genderCombo.getItemCount(); i++) {
            GenderOption option = genderCombo.getItemAt(i);
            if (option.gender() == gender) {
                genderCombo.setSelectedIndex(i);
                return;
            }
        }
    }

    void setVerifyTextForTests(String text) {
        verifyField.setText(text == null ? "" : text);
    }

    void clickGenerateForTests() {
        generateButton.doClick();
    }

    void clickCopyForTests() {
        copyButton.doClick();
    }

    int regionOptionCountForTests() {
        return regionCombo.getItemCount();
    }

    void layoutForTests(int width, int height) {
        setSize(width, height);
        layoutTree(this);
    }

    static void copyToSystemClipboard(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    /** 填好示範資料的面板，給離屏預覽與人工驗收截圖用。 */
    public static TaiwanIdPanel filledPreviewPanel() {
        TaiwanIdPanel panel = new TaiwanIdPanel(new Random(1L), text -> { });
        panel.selectRegionForTests('A');
        panel.selectGenderForTests(Gender.MALE);
        panel.generate();
        panel.setVerifyTextForTests("A123456789");
        return panel;
    }

    /** 離屏預覽，給人工驗收截圖用，不寫檔。 */
    public static BufferedImage renderPreview(int width, int height) {
        TaiwanIdPanel panel = filledPreviewPanel();
        panel.setSize(width, height);
        layoutTree(panel);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = image.createGraphics();
        try {
            g.setColor(CandyTheme.PANEL);
            g.fillRect(0, 0, width, height);
            panel.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static void layoutTree(JComponent component) {
        component.doLayout();
        for (java.awt.Component child : component.getComponents()) {
            if (child instanceof JComponent) {
                layoutTree((JComponent) child);
            } else {
                child.doLayout();
            }
        }
    }

    static final class RegionOption {
        private final Region region;

        RegionOption(Region region) {
            this.region = region;
        }

        Region region() {
            return region;
        }

        @Override
        public String toString() {
            return region == null ? RANDOM_LABEL : region.displayName();
        }
    }

    static final class GenderOption {
        private final Gender gender;

        GenderOption(Gender gender) {
            this.gender = gender;
        }

        Gender gender() {
            return gender;
        }

        @Override
        public String toString() {
            return gender == null ? RANDOM_LABEL : gender.label();
        }
    }

    private static final class IdFilter extends DocumentFilter {
        @Override
        public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr)
                throws BadLocationException {
            replace(fb, offset, 0, string, attr);
        }

        @Override
        public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs)
                throws BadLocationException {
            String current = fb.getDocument().getText(0, fb.getDocument().getLength());
            String incoming = text == null ? "" : text;
            String next = current.substring(0, offset) + incoming + current.substring(offset + length);
            String cleaned = sanitize(next);
            fb.replace(0, fb.getDocument().getLength(), cleaned, attrs);
        }

        private static String sanitize(String raw) {
            StringBuilder out = new StringBuilder(10);
            for (int i = 0; i < raw.length() && out.length() < 10; i++) {
                char ch = raw.charAt(i);
                if (out.length() == 0) {
                    if (Character.isLetter(ch)) {
                        out.append(Character.toUpperCase(ch));
                    }
                } else if (Character.isDigit(ch)) {
                    out.append(ch);
                } else if (out.length() == 1 && "ABCDabcd".indexOf(ch) >= 0) {
                    // 舊式居留證第 2 碼是 A–D 字母
                    out.append(Character.toUpperCase(ch));
                }
            }
            return out.toString();
        }
    }
}
