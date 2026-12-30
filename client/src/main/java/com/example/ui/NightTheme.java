package com.example.ui;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.Scrollable;
import javax.swing.UIManager;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.text.JTextComponent;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** 與主視窗同一套 Win95 灰底配色。只改顏色與可讀性。 */
public final class NightTheme {

    public static final Color INK = CandyTheme.INK;
    public static final Color MUTED = CandyTheme.MUTED;
    public static final Color PINK = CandyTheme.PINK;
    /** BBS 深黑的強調色（經典灰底下為可讀的深色）。 */
    public static final Color ACCENT_TITLE = UiTheme.pick(UiTheme.BBS_YELLOW, Color.BLACK);
    public static final Color ACCENT_INFO = UiTheme.accentInfo();
    public static final Color PINK_INK = CandyTheme.PINK_INK;
    public static final Color PANEL = CandyTheme.PANEL;
    public static final Color FIELD = CandyTheme.FIELD;
    public static final Color HEADER = CandyTheme.HEADER;
    public static final Color EDGE = CandyTheme.EDGE;
    public static final Color SELECT = CandyTheme.ROW_SELECT;

    private NightTheme() {
    }

    /**
     * 給外掛 API v5 的目前主題（#1581）：直接用本類別的顏色常數，不另外定義一套。
     * 預設 BBS 深黑（{@code dark()} 為 {@code true}），也可切回經典灰底（#1809）。
     */
    public static com.example.plugin.PluginTheme pluginTheme() {
        return new com.example.plugin.PluginTheme(PANEL, INK, FIELD, SELECT, PINK_INK, MUTED);
    }

    /**
     * 選單（右鍵、彈出）的外觀（#1899）。Windows 的 Look and Feel 會用系統淺色畫選單項目，
     * 跟主題的白字撞在一起（反白項目淺藍底白字、其他項目淺字淺底）。
     * 這裡把選單元件換成 Basic UI，並把一般、滑過、停用三種狀態的前景與背景都寫進 UIManager。
     */
    static void installMenuLook() {
        String basic = "javax.swing.plaf.basic.";
        UIManager.put("PopupMenuUI", basic + "BasicPopupMenuUI");
        UIManager.put("PopupMenuSeparatorUI", basic + "BasicPopupMenuSeparatorUI");
        UIManager.put("MenuUI", basic + "BasicMenuUI");
        UIManager.put("MenuItemUI", basic + "BasicMenuItemUI");
        UIManager.put("CheckBoxMenuItemUI", basic + "BasicCheckBoxMenuItemUI");
        UIManager.put("RadioButtonMenuItemUI", basic + "BasicRadioButtonMenuItemUI");
        UIManager.put("PopupMenu.foreground", INK);
        UIManager.put("Separator.background", FIELD);
        for (String key : new String[] {"MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem", "Menu"}) {
            UIManager.put(key + ".background", FIELD);
            UIManager.put(key + ".foreground", INK);
            UIManager.put(key + ".selectionBackground", SELECT);
            UIManager.put(key + ".selectionForeground", PINK_INK);
            UIManager.put(key + ".disabledForeground", MUTED);
            UIManager.put(key + ".acceleratorForeground", INK);
            UIManager.put(key + ".acceleratorSelectionForeground", PINK_INK);
        }
    }

    /** 新建元件時採用的顏色。不要動字型。 */
    public static void installLook() {
        // 選檔面板：外觀缺的 FileChooser.* 字串補上繁中，整個程式期間保留（換資料夾後表頭才不會變回原始 key）。
        UiFonts.installMissingFileChooserTexts();
        installPillButtonWatcher();
        UIManager.put("Panel.background", PANEL);
        UIManager.put("Label.foreground", INK);
        UIManager.put("CheckBox.foreground", INK);
        UIManager.put("RadioButton.foreground", INK);
        UIManager.put("Button.background", PINK);
        // Aqua JOptionPane 非預設按鈕用原生白底，白字會看不見。CandyButton 自繪前景不受影響。
        // #1809 BBS 深黑也維持黑字：原生按鈕（Aqua 等）是白底，NightTheme／CandyButton 自繪的按鈕另外設前景。
        UIManager.put("Button.foreground", Color.BLACK);
        UIManager.put("TextField.background", FIELD);
        UIManager.put("TextField.foreground", INK);
        UIManager.put("TextField.caretForeground", INK);
        UIManager.put("TextField.inactiveForeground", MUTED);
        UIManager.put("PasswordField.background", FIELD);
        UIManager.put("PasswordField.foreground", INK);
        UIManager.put("PasswordField.caretForeground", INK);
        UIManager.put("TextArea.background", FIELD);
        UIManager.put("TextArea.foreground", INK);
        UIManager.put("TextArea.caretForeground", INK);
        UIManager.put("ComboBox.background", FIELD);
        UIManager.put("ComboBox.foreground", INK);
        UIManager.put("ComboBox.selectionBackground", SELECT);
        UIManager.put("ComboBox.selectionForeground", PINK_INK);
        UIManager.put("List.background", FIELD);
        UIManager.put("List.foreground", INK);
        UIManager.put("List.selectionBackground", SELECT);
        UIManager.put("List.selectionForeground", PINK_INK);
        UIManager.put("Table.background", FIELD);
        UIManager.put("Table.foreground", INK);
        UIManager.put("Table.selectionBackground", SELECT);
        UIManager.put("Table.selectionForeground", PINK_INK);
        UIManager.put("Table.gridColor", CandyTheme.GRID);
        UIManager.put("TableHeader.background", HEADER);
        UIManager.put("TableHeader.foreground", INK);
        UIManager.put("ScrollPane.background", PANEL);
        UIManager.put("Viewport.background", PANEL);
        UIManager.put("ScrollBarUI", NightScrollBarUI.class.getName());
        UIManager.put("ScrollBar.background", ClassicBevel.FACE);
        UIManager.put("ScrollBar.thumb", ClassicBevel.FACE);
        UIManager.put("ScrollBar.track", ClassicBevel.FACE);
        UIManager.put("TabbedPane.background", HEADER);
        UIManager.put("TabbedPane.foreground", INK);
        UIManager.put("TabbedPane.selected", FIELD);
        UIManager.put("TabbedPane.contentAreaColor", PANEL);
        UIManager.put("TabbedPane.tabAreaBackground", HEADER);
        UIManager.put("TabbedPane.highlight", EDGE);
        UIManager.put("TabbedPane.light", EDGE);
        UIManager.put("TabbedPane.shadow", PANEL);
        UIManager.put("TabbedPane.darkShadow", PANEL);
        UIManager.put("TabbedPane.focus", PINK);
        UIManager.put("Separator.foreground", EDGE);
        UIManager.put("OptionPane.background", PANEL);
        UIManager.put("OptionPane.messageForeground", INK);
        UIManager.put("ToolTip.background", UiTheme.pick(UiTheme.BBS_SURFACE, new Color(255, 255, 225)));
        UIManager.put("ToolTip.foreground", INK);
        UIManager.put("ToolTip.border", BorderFactory.createLineBorder(UiTheme.pick(UiTheme.BBS_CYAN, Color.BLACK)));
        UIManager.put("PopupMenu.background", FIELD);
        UIManager.put("PopupMenu.border", BorderFactory.createLineBorder(EDGE));
        UIManager.put("MenuItem.background", FIELD);
        UIManager.put("MenuItem.foreground", INK);
        UIManager.put("MenuItem.selectionBackground", SELECT);
        UIManager.put("MenuItem.selectionForeground", PINK_INK);
        UIManager.put("CheckBoxMenuItem.background", FIELD);
        UIManager.put("CheckBoxMenuItem.foreground", INK);
        UIManager.put("CheckBoxMenuItem.selectionBackground", SELECT);
        UIManager.put("CheckBoxMenuItem.selectionForeground", PINK_INK);
        UIManager.put("Menu.background", FIELD);
        UIManager.put("Menu.foreground", INK);
        UIManager.put("Menu.selectionBackground", SELECT);
        UIManager.put("Menu.selectionForeground", PINK_INK);
        installMenuLook();
        UIManager.put("Spinner.background", FIELD);
        UIManager.put("Spinner.foreground", INK);
        UIManager.put("FormattedTextField.background", FIELD);
        UIManager.put("FormattedTextField.foreground", INK);
        UIManager.put("FormattedTextField.caretForeground", INK);
        UIManager.put("EditorPane.background", FIELD);
        UIManager.put("EditorPane.foreground", INK);
        UIManager.put("TextPane.background", FIELD);
        UIManager.put("TextPane.foreground", INK);
        // 原生切換按鈕（Aqua 等）是淺色底，預設用黑字；主題化的切換按鈕自行繪製。
        UIManager.put("ToggleButton.foreground", Color.BLACK);
        UIManager.put("RadioButton.background", PANEL);
        UIManager.put("CheckBox.background", PANEL);
    }

    public static void apply(Component root) {
        style(root);
    }

    /**
     * 包一層捲動。寬度一律跟上視窗，避免差幾個像素就出現橫向捲軸。
     * 高度夠時撐滿；放不下時才往下捲，避免欄位被裁掉。
     */
    public static JComponent page(JComponent body) {
        return page(body, false);
    }

    /**
     * @param candyBars 主分頁用糖果捲軸。傳 false 時維持原本的捲軸。
     */
    public static JComponent page(JComponent body, boolean candyBars) {
        apply(body);
        PageBody fill = new PageBody(body);
        JScrollPane scroll = new JScrollPane(fill);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(true);
        scroll.setBackground(PANEL);
        scroll.getViewport().setOpaque(true);
        scroll.getViewport().setBackground(PANEL);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        if (candyBars) {
            scroll.putClientProperty(CandyScrollBar.MARK, Boolean.TRUE);
        }
        installBars(scroll);
        UiScrollSpeed.tune(scroll);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        return scroll;
    }

    private static void style(Component component) {
        if (component == null) {
            return;
        }
        String type = component.getClass().getName();
        if (type.startsWith("com.github.lgooddatepicker")) {
            return;
        }
        if (component instanceof JButton && SwingUtilitiesAncestorIsCombo(component)) {
            styleFieldButton((JButton) component);
        } else if (component instanceof JButton) {
            styleButton((JButton) component);
        } else if (component instanceof JTextComponent) {
            styleText((JTextComponent) component);
        } else if (component instanceof JComboBox) {
            styleCombo((JComboBox<?>) component);
        } else if (component instanceof JTable) {
            styleTable((JTable) component);
        } else if (component instanceof javax.swing.JList) {
            styleList((javax.swing.JList<?>) component);
        } else if (component instanceof JScrollPane) {
            styleScroll((JScrollPane) component);
        } else if (component instanceof JTabbedPane) {
            JTabbedPane tabs = (JTabbedPane) component;
            tabs.setOpaque(true);
            tabs.setBackground(HEADER);
            tabs.setForeground(INK);
        } else if (component instanceof JSeparator) {
            component.setForeground(EDGE);
        } else if (component instanceof JLabel) {
            styleLabel((JLabel) component);
        } else if (component instanceof javax.swing.JToggleButton
                && !(component instanceof javax.swing.JCheckBox)
                && !(component instanceof javax.swing.JRadioButton)
                && !(component instanceof CandySwitch)
                && styleToggle((javax.swing.JToggleButton) component)) {
            // 一般切換按鈕已套用主題；勾選框、自訂開關與選檔面板維持原樣。
        } else if (component instanceof AbstractButton) {
            AbstractButton button = (AbstractButton) component;
            if (!isSemantic(button.getForeground())) {
                button.setForeground(INK);
            }
            button.setOpaque(false);
        } else if (component instanceof JSpinner) {
            component.setBackground(FIELD);
            component.setForeground(INK);
        } else if (component instanceof JPanel) {
            stylePanel((JPanel) component);
        } else if (component instanceof JComponent) {
            JComponent widget = (JComponent) component;
            if (widget.isOpaque() && isLight(widget.getBackground())) {
                widget.setBackground(PANEL);
            }
            recolorTitle(widget);
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                style(child);
            }
        }
    }

    private static boolean SwingUtilitiesAncestorIsCombo(Component component) {
        return javax.swing.SwingUtilities.getAncestorOfClass(JComboBox.class, component) != null
                || javax.swing.SwingUtilities.getAncestorOfClass(JSpinner.class, component) != null;
    }

    /** 只處理 Swing 預設外觀的切換按鈕，不覆蓋元件自己客製的 UI。 */
    private static boolean styleToggle(javax.swing.JToggleButton button) {
        if (Boolean.TRUE.equals(button.getClientProperty(CandyButton.MARK))) {
            return true;
        }
        if (javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JFileChooser.class, button) != null
                || javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JColorChooser.class, button) != null) {
            return false;
        }
        javax.swing.plaf.ButtonUI ui = button.getUI();
        if (ui != null) {
            String name = ui.getClass().getName();
            boolean stock = name.startsWith("javax.swing.") || name.startsWith("com.apple.")
                    || name.startsWith("com.sun.java.swing.") || name.startsWith("apple.laf.");
            if (!stock) {
                return false;
            }
        }
        CandyButton.installToggle(button);
        return true;
    }

    private static void styleButton(JButton button) {
        if (Boolean.TRUE.equals(button.getClientProperty(CandyButton.MARK))
                || Boolean.TRUE.equals(button.getClientProperty("night.button"))) {
            return;
        }
        button.putClientProperty("night.button", Boolean.TRUE);
        button.setUI(new PillButtonUI());
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setForeground(PINK_INK);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (!(button.getBorder() instanceof EmptyBorder)) {
            button.setBorder(new EmptyBorder(4, 12, 4, 12));
        }
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                button.putClientProperty("night.hover", Boolean.TRUE);
                button.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                button.putClientProperty("night.hover", Boolean.FALSE);
                button.repaint();
            }
        });
    }

    private static void styleFieldButton(JButton button) {
        if (Boolean.TRUE.equals(button.getClientProperty(CandyComboBox.ARROW))
                || Boolean.TRUE.equals(button.getClientProperty(CandyButton.MARK))) {
            return;
        }
        button.setContentAreaFilled(true);
        button.setOpaque(true);
        button.setBackground(FIELD);
        button.setForeground(INK);
        button.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, EDGE));
    }

    private static void styleText(JTextComponent field) {
        if (Boolean.TRUE.equals(field.getClientProperty(CandyTextField.MARK))) {
            return;
        }
        Color background = field.getBackground();
        Color foreground = field.getForeground();
        if (background != null && luminance(background) < 80 && isSemantic(foreground)) {
            field.setCaretColor(INK);
            field.setSelectionColor(SELECT);
            field.setSelectedTextColor(PINK_INK);
            return;
        }
        field.setOpaque(true);
        field.setBackground(FIELD);
        field.setForeground(INK);
        field.setCaretColor(INK);
        field.setDisabledTextColor(MUTED);
        field.setSelectionColor(SELECT);
        field.setSelectedTextColor(PINK_INK);
        field.setBorder(new CompoundBorder(
                BorderFactory.createLineBorder(EDGE),
                new EmptyBorder(2, 6, 2, 6)));
    }

    private static void styleCombo(JComboBox<?> combo) {
        if (Boolean.TRUE.equals(combo.getClientProperty(CandyComboBox.MARK))) {
            return;
        }
        combo.setOpaque(true);
        combo.setBackground(FIELD);
        combo.setForeground(INK);
        combo.setBorder(new CompoundBorder(
                BorderFactory.createLineBorder(EDGE),
                new EmptyBorder(0, 6, 0, 4)));
        boolean alreadyBasic = combo.getUI() != null
                && combo.getUI().getClass().getName().startsWith("com.example.");
        if (!alreadyBasic) {
            combo.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
                @Override
                protected JButton createArrowButton() {
                    JButton button = new JButton("\u25BE");
                    button.setFont(UiFonts.latinPlain(11));
                    button.setFocusable(false);
                    button.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, EDGE));
                    button.setContentAreaFilled(true);
                    button.setBackground(FIELD);
                    button.setForeground(INK);
                    button.setMargin(new java.awt.Insets(0, 0, 0, 0));
                    return button;
                }
            });
        }
        // 全域下拉樣式（#1285）：選中項白字壓深藍底、文字左右留 8px、每列高度足夠、展開高度完整。
        if (!(combo.getRenderer() instanceof ThemedComboRenderer) && isStockListRenderer(combo.getRenderer())) {
            combo.setRenderer(new ThemedComboRenderer());
        }
        combo.setMaximumRowCount(Math.max(combo.getMaximumRowCount(), 8));
        Component editor = combo.getEditor().getEditorComponent();
        if (editor instanceof JTextComponent) {
            JTextComponent text = (JTextComponent) editor;
            text.setOpaque(true);
            text.setBackground(FIELD);
            text.setForeground(INK);
            text.setCaretColor(INK);
            text.setSelectionColor(SELECT);
            text.setSelectedTextColor(PINK_INK);
            text.setBorder(new EmptyBorder(2, 4, 2, 4));
        }
    }

    /**
     * 表格主題（#1567）：只動「還是 Swing 預設」的東西，外掛自己設的 renderer 與顏色一律保留。
     * <ul>
     * <li>表格底色／文字色／選取色：只有還是 L&amp;F 預設（{@link javax.swing.plaf.UIResource}）才換成主題色。</li>
     * <li>預設 renderer 與表頭 renderer：只有還是預設的（或本主題先前裝的）才換；
     *     外掛的欄位 renderer、{@code StateTableCellRenderer} 等自訂 renderer 不碰。</li>
     * <li>主題 renderer 的選取文字色會對實際選取底色調到對比 ≥ 4.5，不再硬塞黑字壓在深藍底上。</li>
     * </ul>
     */
    private static void styleTable(JTable table) {
        table.setOpaque(true);
        if (isStockColor(table.getBackground(), "Table.background")) {
            table.setBackground(CandyTheme.ROW);
        }
        if (isStockColor(table.getForeground(), "Table.foreground")) {
            table.setForeground(CandyTheme.INK);
        }
        if (isStockColor(table.getSelectionBackground(), "Table.selectionBackground")) {
            table.setSelectionBackground(CandyTheme.ROW_SELECT);
        }
        if (isStockColor(table.getSelectionForeground(), "Table.selectionForeground")) {
            table.setSelectionForeground(CandyTheme.PINK_INK);
        }
        if (isStockColor(table.getGridColor(), "Table.gridColor")) {
            table.setGridColor(CandyTheme.GRID);
        }
        // #1693：所有表格都有直向欄線（外掛為了斑馬紋常把整個格線關掉）；橫線維持外掛自己的設定。
        // 格線畫在儲存格之間的間距裡，間距寬度為 0 時會被儲存格蓋住，所以至少留 1px。
        table.setShowVerticalLines(true);
        if (table.getIntercellSpacing().width < 1) {
            table.setIntercellSpacing(new java.awt.Dimension(1, table.getIntercellSpacing().height));
        }
        table.setRowHeight(Math.max(table.getRowHeight(), 30));
        if (!(table.getDefaultRenderer(Object.class) instanceof ThemedTableRenderer)
                && isStockTableRenderer(table.getDefaultRenderer(Object.class))) {
            table.setDefaultRenderer(Object.class, new ThemedTableRenderer());
        }
        JTableHeader header = table.getTableHeader();
        if (header != null) {
            header.setOpaque(true);
            if (isStockColor(header.getBackground(), "TableHeader.background")) {
                header.setBackground(CandyTheme.HEADER);
            }
            if (isStockColor(header.getForeground(), "TableHeader.foreground")) {
                header.setForeground(CandyTheme.INK);
            }
            if (!(header.getUI() instanceof ClassicTableHeaderUI)) {
                header.setUI(new ClassicTableHeaderUI());
            }
            if (!(header.getDefaultRenderer() instanceof ThemedHeaderRenderer)
                    && isStockTableRenderer(header.getDefaultRenderer())) {
                header.setDefaultRenderer(new ThemedHeaderRenderer());
            }
        }
    }

    /** 顏色還是 L&F 預設值（UIResource 或等於 UIManager 的預設色）；外掛明確設過的顏色不是。 */
    static boolean isStockColor(Color color, String uiKey) {
        return color == null || color instanceof javax.swing.plaf.UIResource
                || color.equals(UIManager.getColor(uiKey));
    }

    /** 表格 renderer 還是 Swing 預設（含 JTable 內建的 ObjectRenderer）或本主題裝的，才可以換。 */
    static boolean isStockTableRenderer(javax.swing.table.TableCellRenderer renderer) {
        return renderer == null
                || renderer instanceof javax.swing.plaf.UIResource
                || renderer instanceof ThemedTableRenderer
                || renderer instanceof ThemedHeaderRenderer
                || renderer.getClass() == DefaultTableCellRenderer.class;
    }

    /** 下拉 renderer 還是 Swing 預設或本主題裝的，才可以換。 */
    static boolean isStockListRenderer(javax.swing.ListCellRenderer<?> renderer) {
        return renderer == null
                || renderer instanceof javax.swing.plaf.UIResource
                || renderer instanceof ThemedComboRenderer
                || renderer.getClass() == javax.swing.DefaultListCellRenderer.class
                || renderer.getClass() == javax.swing.plaf.basic.BasicComboBoxRenderer.class;
    }

    /** 一般表格的主題 renderer：用表格目前的底色與選取色，文字色對實際底色調到對比 ≥ 4.5。 */
    static final class ThemedTableRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(
                JTable source, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            Component cell = super.getTableCellRendererComponent(
                    source, value, isSelected, hasFocus, row, column);
            Color bg;
            Color fg;
            if (isSelected) {
                bg = source.getSelectionBackground();
                fg = source.getSelectionForeground();
            } else {
                bg = source.getBackground();
                if (row % 2 == 1 && CandyTheme.ROW.equals(bg)) {
                    bg = CandyTheme.ROW_ALT;
                }
                fg = source.getForeground();
            }
            cell.setBackground(bg);
            cell.setForeground(com.example.plugin.ui.StateColors.ensureContrast(
                    fg, bg, com.example.plugin.ui.StateColors.MIN_CONTRAST));
            if (cell instanceof JComponent) {
                JComponent widget = (JComponent) cell;
                widget.setOpaque(true);
                String tip = value == null ? null : String.valueOf(value);
                widget.setToolTipText(tip == null || tip.isEmpty() ? null : tip);
            }
            return cell;
        }
    }

    /** 表頭的主題 renderer。 */
    static final class ThemedHeaderRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(
                JTable source, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            JLabel label = (JLabel) super.getTableCellRendererComponent(
                    source, value, isSelected, hasFocus, row, column);
            label.setOpaque(true);
            label.setBackground(CandyTheme.HEADER);
            label.setForeground(CandyTheme.INK);
            label.setBorder(new EmptyBorder(6, 8, 6, 8));
            if (source.getTableHeader() != null && source.getTableHeader().getFont() != null) {
                label.setFont(source.getTableHeader().getFont());
            }
            return label;
        }
    }

    /**
     * 清單（#1567）：不碰 renderer；顏色只有還是 L&amp;F 預設才換成主題色，
     * 外掛明確設過的底色、文字色、選取色保留（以前會把亮色底一律改成面板灰）。
     */
    private static void styleList(javax.swing.JList<?> list) {
        if (isStockColor(list.getBackground(), "List.background")) {
            list.setOpaque(true);
            list.setBackground(PANEL);
        }
        if (isStockColor(list.getForeground(), "List.foreground")) {
            list.setForeground(INK);
        }
    }

    private static void styleScroll(JScrollPane scroll) {
        if (Boolean.TRUE.equals(scroll.getClientProperty(CandyScrollBar.MARK))) {
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            installBars(scroll);
            return;
        }
        scroll.setOpaque(true);
        scroll.setBackground(PANEL);
        scroll.getViewport().setOpaque(true);
        scroll.getViewport().setBackground(PANEL);
        installBars(scroll);
        if (scroll.getBorder() != null) {
            scroll.setBorder(BorderFactory.createLineBorder(EDGE));
        }
    }

    private static void installBars(JScrollPane scroll) {
        if (Boolean.TRUE.equals(scroll.getClientProperty(CandyScrollBar.MARK))) {
            CandyScrollBar.install(scroll);
            return;
        }
        scroll.getVerticalScrollBar().setUI(new NightScrollBarUI());
        scroll.getHorizontalScrollBar().setUI(new NightScrollBarUI());
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(CandyTheme.SCROLL_WIDTH, 0));
        scroll.getHorizontalScrollBar().setPreferredSize(new Dimension(0, CandyTheme.SCROLL_WIDTH));
        UiScrollSpeed.tune(scroll);
    }

    private static void styleLabel(JLabel label) {
        if (!isSemantic(label.getForeground())) {
            Color current = label.getForeground();
            label.setForeground(current != null && luminance(current) > 80 && luminance(current) < 190
                    ? MUTED : INK);
        }
    }

    private static void stylePanel(JPanel panel) {
        if (Boolean.TRUE.equals(panel.getClientProperty(CandyPanel.MARK))
                || javax.swing.SwingUtilities.getAncestorOfClass(CandyPanel.class, panel) != null) {
            return;
        }
        Color background = panel.getBackground();
        if (!panel.isOpaque() || background == null || background.getAlpha() < 250 || isLight(background)) {
            panel.setOpaque(true);
            panel.setBackground(PANEL);
        }
        recolorTitle(panel);
    }

    private static void recolorTitle(JComponent component) {
        if (component.getBorder() instanceof CompoundBorder) {
            CompoundBorder compound = (CompoundBorder) component.getBorder();
            if (compound.getOutsideBorder() instanceof TitledBorder) {
                ((TitledBorder) compound.getOutsideBorder()).setTitleColor(INK);
            }
        } else if (component.getBorder() instanceof TitledBorder) {
            ((TitledBorder) component.getBorder()).setTitleColor(INK);
        }
    }

    private static boolean isLight(Color color) {
        return color != null && luminance(color) > 150;
    }

    private static boolean isSemantic(Color color) {
        if (color == null) {
            return false;
        }
        int max = Math.max(color.getRed(), Math.max(color.getGreen(), color.getBlue()));
        int min = Math.min(color.getRed(), Math.min(color.getGreen(), color.getBlue()));
        return max - min > 80 && max > 150;
    }

    private static int luminance(Color color) {
        return (color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114) / 1000;
    }

    /**
     * 主程式替一般 {@link JButton} 套上的按鈕外觀：與 {@link CandyButton} 相同的方角斜角按鈕，
     * 不再畫圓角膠囊（橢圓）按鈕，讓各畫面與外掛的按鈕風格一致。
     */
    private static final class PillButtonUI extends BasicButtonUI {
        @Override
        public void update(Graphics g, JComponent c) {
            paint(g, c);
        }

        @Override
        public void paint(Graphics g, JComponent c) {
            paintSquareButton(g, (AbstractButton) c);
        }
    }

    /** 方角 Win95／BBS 斜角按鈕的畫法（NightTheme 自套與外掛膠囊按鈕改寫共用）。 */
    static void paintSquareButton(Graphics g, AbstractButton button) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean enabled = button.isEnabled();
            boolean pressed = enabled && button.getModel().isPressed() && button.getModel().isArmed();
            int w = button.getWidth();
            int h = button.getHeight();
            Color face = enabled ? ClassicBevel.FACE : CandyButton.disabledFace(UiTheme.bbs());
            if (pressed) {
                ClassicBevel.fillSunken(g2, 0, 0, w, h, face);
            } else {
                ClassicBevel.fillRaised(g2, 0, 0, Math.max(0, w - 1), Math.max(0, h - 1), face);
            }
            String text = button.getText() == null ? "" : button.getText();
            g2.setFont(button.getFont());
            FontMetrics metrics = g2.getFontMetrics();
            int shift = pressed ? 1 : 0;
            int iconW = 0;
            if (button.getIcon() != null) {
                iconW = button.getIcon().getIconWidth() + 4;
            }
            int total = metrics.stringWidth(text) + iconW;
            int x = Math.max(4, (w - total) / 2) + shift;
            int y = (h - metrics.getHeight()) / 2 + metrics.getAscent() + shift;
            if (button.getIcon() != null) {
                button.getIcon().paintIcon(button, g2, x, (h - button.getIcon().getIconHeight()) / 2 + shift);
                x += iconW;
            }
            g2.setColor(enabled ? UiTheme.pick(UiTheme.BBS_TEXT, Color.BLACK) : CandyButton.disabledInk(UiTheme.bbs()));
            g2.drawString(text, x, y);
            if (enabled && button.isFocusOwner()) {
                g2.setColor(UiTheme.pick(UiTheme.BBS_CYAN, Color.BLACK));
                g2.drawRect(2, 2, Math.max(0, w - 5), Math.max(0, h - 5));
            }
        } finally {
            g2.dispose();
        }
    }

    static final String SQUARED_MARK = "punchclock.squareButton";

    /**
     * 外掛若自帶膠囊（橢圓）按鈕 UI（類名含 PillButton，例如經典 DOS 的 DosPillButtonUI），
     * 主程式在它顯示時改套方角外觀；尺寸仍沿用原本 UI 的計算，文字不會被切掉。
     */
    static boolean squareForeignPillButton(Component component) {
        if (!(component instanceof AbstractButton) || component instanceof CandyButton) {
            return false;
        }
        AbstractButton button = (AbstractButton) component;
        javax.swing.plaf.ComponentUI ui = button.getUI();
        if (ui == null || Boolean.TRUE.equals(button.getClientProperty(SQUARED_MARK))) {
            return false;
        }
        String name = ui.getClass().getName();
        if (!name.contains("PillButton") || ui instanceof PillButtonUI) {
            return false;
        }
        // 不換掉外掛的 UI（保留它的尺寸計算，外掛測試也檢查 UI 類別），
        // 改用零內縮的邊框在 UI 畫完後蓋上方角外觀：邊框在 paintComponent 之後才畫。
        if (!(button.getBorder() instanceof SquareOverlayBorder)) {
            button.setBorder(new SquareOverlayBorder());
        }
        button.putClientProperty(SQUARED_MARK, Boolean.TRUE);
        button.setBorderPainted(true);
        return true;
    }

    static void squareForeignPillButtons(Component root) {
        if (root == null) {
            return;
        }
        squareForeignPillButton(root);
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                squareForeignPillButtons(child);
            }
        }
    }

    private static boolean pillWatcherInstalled;

    /** 監聽元件顯示／加入，將外掛自帶的膠囊按鈕改成方角。 */
    static synchronized void installPillButtonWatcher() {
        if (pillWatcherInstalled) {
            return;
        }
        pillWatcherInstalled = true;
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (!(event instanceof java.awt.event.HierarchyEvent)) {
                return;
            }
            Component c = ((java.awt.event.HierarchyEvent) event).getComponent();
            if (c instanceof AbstractButton) {
                squareForeignPillButton(c);
            } else if (c instanceof Container && ((java.awt.event.HierarchyEvent) event).getID()
                    == java.awt.event.HierarchyEvent.HIERARCHY_CHANGED) {
                squareForeignPillButtons(c);
            }
        }, AWTEvent.HIERARCHY_EVENT_MASK);
        for (java.awt.Window window : java.awt.Window.getWindows()) {
            squareForeignPillButtons(window);
        }
    }

    /** 零內縮邊框：外掛膠囊按鈕的 UI 畫完後，再蓋上與主程式一致的方角斜角按鈕。 */
    private static final class SquareOverlayBorder extends javax.swing.border.AbstractBorder {
        @Override
        public Insets getBorderInsets(Component c) {
            return new Insets(0, 0, 0, 0);
        }

        @Override
        public Insets getBorderInsets(Component c, Insets insets) {
            insets.set(0, 0, 0, 0);
            return insets;
        }

        @Override
        public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
            if (c instanceof AbstractButton) {
                Graphics2D g2 = (Graphics2D) g.create(x, y, width, height);
                try {
                    paintSquareButton(g2, (AbstractButton) c);
                } finally {
                    g2.dispose();
                }
            }
        }
    }

    private static final class PageBody extends JPanel implements Scrollable {
        private PageBody(JComponent body) {
            super(new java.awt.BorderLayout());
            setOpaque(true);
            setBackground(PANEL);
            add(body, java.awt.BorderLayout.CENTER);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return UiScrollSpeed.unitIncrement(orientation);
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(visibleRect.height - UiScrollSpeed.VERTICAL_UNIT, UiScrollSpeed.VERTICAL_UNIT);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            Container parent = getParent();
            return parent != null && parent.getWidth() > 0;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            Container parent = getParent();
            return parent != null && getPreferredSize().height <= parent.getHeight();
        }
    }

    /**
     * 捲軸：經典灰白立體（與 {@link CandyScrollBar} 同一套畫法，#1284 移除粉紫色）。
     * 給 UIManager 用，所以要 public 且要有 createUI。
     */
    public static final class NightScrollBarUI extends CandyScrollBar.BarUI {
        public static javax.swing.plaf.ComponentUI createUI(JComponent c) {
            return new NightScrollBarUI();
        }
    }

    /** 一般（非 Candy）下拉用的選項 renderer：選中白字、白底黑字、左右內距 8px。 */
    static final class ThemedComboRenderer extends javax.swing.DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(
                javax.swing.JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, false);
            setOpaque(true);
            setForeground(isSelected ? PINK_INK : INK);
            setBackground(isSelected ? SELECT : FIELD);
            setBorder(new EmptyBorder(0, CandyComboBox.ROW_PAD, 0, CandyComboBox.ROW_PAD));
            return this;
        }

        @Override
        public java.awt.Dimension getPreferredSize() {
            java.awt.Dimension size = super.getPreferredSize();
            return new java.awt.Dimension(size.width, Math.max(size.height, 22));
        }
    }
}
