package com.example.ui;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.plaf.metal.MetalFileChooserUI;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerEvent;
import java.awt.event.WindowEvent;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * macOS（Aqua）對比修正（#1973）。
 *
 * <p>Aqua 的下拉選單與分頁列由原生外觀畫淺色底，但文字顏色沿用主題的前景色；
 * BBS 深黑主題的前景是淺色，於是選檔面板的下拉選單與選中的分頁變成淺字配淺底，幾乎看不見。
 *
 * <ul>
 *   <li>分頁列：macOS 上把 {@code TabbedPaneUI} 換成自繪的 {@link ContrastTabbedPaneUI}，
 *       依分頁底色挑出對比足夠的文字顏色。</li>
 *   <li>選檔面板：外掛若直接 {@code new JFileChooser()}，會拿到 Aqua 原生面板。
 *       以 AWT 事件監看新出現的元件，把這類面板換成與主程式 {@link UiFonts#fileChooser()}
 *       相同的 Metal 淺色面板，並把裡面的下拉選單改成淺底深字。</li>
 * </ul>
 */
public final class MacSwingContrast {

    /** 選檔面板：淺底。 */
    static final Color CHOOSER_BG = new Color(240, 240, 240);
    static final Color CHOOSER_FIELD = Color.WHITE;
    static final Color CHOOSER_INK = Color.BLACK;
    static final Color CHOOSER_SELECT = new Color(0, 90, 190);

    /** 分頁列：選中分頁的淺色膠囊與深色字。 */
    static final Color TAB_SELECTED_BG = new Color(232, 232, 232);
    static final Color TAB_DARK_INK = new Color(20, 20, 20);
    static final Color TAB_LIGHT_INK = new Color(245, 245, 245);

    /** 對比不足的門檻（WCAG 對比比例）。 */
    static final double MIN_CONTRAST = 3.0;

    private static final String MARK = "syshelper.macContrast";

    private static boolean installed;
    private static final Set<JFileChooser> RESTYLED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<JFileChooser> PENDING =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private MacSwingContrast() {
    }

    /** 只在 macOS 安裝；其他系統不做任何事。 */
    public static synchronized void install() {
        if (installed || !UiFonts.isMac()) {
            return;
        }
        installed = true;
        UIManager.put("TabbedPaneUI", ContrastTabbedPaneUI.class.getName());
        Toolkit.getDefaultToolkit().addAWTEventListener(LISTENER,
                AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
    }

    private static final AWTEventListener LISTENER = event -> {
        if (event instanceof ContainerEvent) {
            ContainerEvent ce = (ContainerEvent) event;
            if (ce.getID() == ContainerEvent.COMPONENT_ADDED) {
                scan(ce.getChild());
            }
        } else if (event instanceof WindowEvent && event.getID() == WindowEvent.WINDOW_OPENED) {
            scan((Window) event.getSource());
        }
    };

    /** 找出 root 底下（含自己）的選檔面板並修正。 */
    static void scan(Component root) {
        if (root == null) {
            return;
        }
        if (root instanceof JFileChooser) {
            scheduleRestyle((JFileChooser) root);
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                scan(child);
            }
        }
    }

    private static void scheduleRestyle(JFileChooser chooser) {
        if (RESTYLED.contains(chooser) || !PENDING.add(chooser)) {
            return;
        }
        // 等對話框把面板放好、外掛自己的設定（篩選器、模式）都做完再換。
        SwingUtilities.invokeLater(() -> {
            PENDING.remove(chooser);
            restyleFileChooser(chooser);
        });
    }

    /**
     * 把 Aqua 原生選檔面板換成 Metal 淺色面板並修正下拉選單顏色。
     * 已經是 Metal（主程式 {@link UiFonts#fileChooser()} 建立）的只補下拉選單顏色。
     *
     * @return 是否換成了 Metal 面板
     */
    static boolean restyleFileChooser(JFileChooser chooser) {
        if (chooser == null) {
            return false;
        }
        boolean switched = false;
        ComponentUI ui = chooser.getUI();
        if (!(ui instanceof MetalFileChooserUI) && !RESTYLED.contains(chooser)) {
            switched = switchToLightMetal(chooser);
        }
        if (switched) {
            showDetailsView(chooser);
        }
        RESTYLED.add(chooser);
        unifyChooserPalette(chooser);
        fixChooserCombos(chooser);
        fixChooserButtons(chooser);
        return switched;
    }

    private static boolean switchToLightMetal(JFileChooser chooser) {
        Object[][] light = {
                {"Panel.background", CHOOSER_BG},
                {"Label.foreground", CHOOSER_INK},
                {"Button.background", new Color(225, 225, 225)},
                {"Button.foreground", CHOOSER_INK},
                {"ToggleButton.foreground", CHOOSER_INK},
                {"ComboBox.background", CHOOSER_FIELD},
                {"ComboBox.foreground", CHOOSER_INK},
                {"ComboBox.selectionBackground", CHOOSER_SELECT},
                {"ComboBox.selectionForeground", Color.WHITE},
                {"List.background", CHOOSER_FIELD},
                {"List.foreground", CHOOSER_INK},
                {"List.selectionBackground", CHOOSER_SELECT},
                {"List.selectionForeground", Color.WHITE},
                {"Table.background", CHOOSER_FIELD},
                {"Table.foreground", CHOOSER_INK},
                {"Table.selectionBackground", CHOOSER_SELECT},
                {"Table.selectionForeground", Color.WHITE},
                {"TextField.background", CHOOSER_FIELD},
                {"TextField.foreground", CHOOSER_INK},
                {"TextField.caretForeground", CHOOSER_INK},
        };
        Object[] saved = new Object[light.length];
        for (int i = 0; i < light.length; i++) {
            saved[i] = UIManager.get((String) light[i][0]);
            UIManager.put((String) light[i][0], light[i][1]);
        }
        String[][] texts = UiFonts.fileChooserTexts();
        Object[] savedTexts = new Object[texts.length];
        for (int i = 0; i < texts.length; i++) {
            savedTexts[i] = UIManager.get(texts[i][0]);
            UIManager.put(texts[i][0], texts[i][1]);
        }
        // 不能用反射呼叫 protected 的 JComponent.setUI：Java 17+ 預設不開放 javax.swing 給未命名模組，
        // setAccessible 會丟 InaccessibleObjectException，外掛直接 new 的選檔面板就一直停在 Aqua（深底）。
        // 改成暫時把 FileChooserUI 指到 Metal，再用公開的 updateUI() 換掉。
        Object savedUi = UIManager.get("FileChooserUI");
        try {
            UIManager.put("FileChooserUI", MetalFileChooserUI.class.getName());
            chooser.updateUI();
            chooser.setBackground(CHOOSER_BG);
            if (!(chooser.getUI() instanceof MetalFileChooserUI)) {
                return false;
            }
        } catch (RuntimeException ex) {
            return false;
        } finally {
            if (savedUi == null) {
                UIManager.getDefaults().remove("FileChooserUI");
            } else {
                UIManager.put("FileChooserUI", savedUi);
            }
            for (int i = 0; i < texts.length; i++) {
                UIManager.put(texts[i][0], savedTexts[i]);
            }
            for (int i = 0; i < light.length; i++) {
                UIManager.put((String) light[i][0], saved[i]);
            }
        }
        UiFonts.prepareFileChooserPopupMenus(chooser);
        Container parent = chooser.getParent();
        if (parent != null) {
            parent.revalidate();
            parent.repaint();
        }
        return true;
    }

    static final Color CHOOSER_HEADER = new Color(228, 228, 228);
    private static final String PALETTE_MARK = "syshelper.chooserLightPalette";

    /**
     * 選檔面板整體統一成淺色：詳細資料表頭與清單下方空白的 viewport 在建立時會沿用
     * BBS 深黑主題的顏色，造成黑白拼裝。這裡把每個元件明確設成淺底深字，並在之後
     * 換檢視、換資料夾時重新套用。
     */
    static void unifyChooserPalette(JFileChooser chooser) {
        if (chooser == null) {
            return;
        }
        // 選檔面板本身預設不透明為 false；放進深色方形外框後，區塊之間的空隙會露出深色底
        chooser.setOpaque(true);
        chooser.setBackground(CHOOSER_BG);
        paintLight(chooser);
        if (!Boolean.TRUE.equals(chooser.getClientProperty(PALETTE_MARK))) {
            chooser.putClientProperty(PALETTE_MARK, Boolean.TRUE);
            // 切換清單／詳細資料檢視時，FilePane 會在內層換掉捲動面板與捲軸，所以每一層都要監看
            watchChooserContainers(chooser, chooser);
            chooser.addHierarchyListener(e -> {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && chooser.isShowing()) {
                    SwingUtilities.invokeLater(() -> paintLight(chooser));
                }
            });
            // 捲軸可能在版面配置時才換成深色軌道；每次重新配置後再補一次淺色
            chooser.addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    SwingUtilities.invokeLater(() -> lightenScrollBars(chooser));
                }
            });
            chooser.addPropertyChangeListener(evt -> {
                String name = evt.getPropertyName();
                if (JFileChooser.DIRECTORY_CHANGED_PROPERTY.equals(name) || "UI".equals(name)
                        || "ancestor".equals(name)) {
                    SwingUtilities.invokeLater(() -> paintLight(chooser));
                }
            });
        }
        chooser.repaint();
    }

    private static final java.awt.event.ContainerListener[] WATCH = new java.awt.event.ContainerListener[1];

    private static void watchChooserContainers(Container container, JFileChooser chooser) {
        if (WATCH[0] == null) {
            WATCH[0] = new java.awt.event.ContainerAdapter() {
                @Override
                public void componentAdded(java.awt.event.ContainerEvent e) {
                    Component child = e.getChild();
                    JFileChooser owner = enclosingChooser(child);
                    if (child instanceof Container && owner != null) {
                        watchChooserContainers((Container) child, owner);
                    }
                    if (owner != null) {
                        SwingUtilities.invokeLater(() -> paintLight(owner));
                    }
                }
            };
        }
        for (java.awt.event.ContainerListener l : container.getContainerListeners()) {
            if (l == WATCH[0]) {
                return;
            }
        }
        container.addContainerListener(WATCH[0]);
        for (Component child : container.getComponents()) {
            if (child instanceof Container) {
                watchChooserContainers((Container) child, chooser);
            }
        }
    }

    private static JFileChooser enclosingChooser(Component c) {
        for (Component p = c; p != null; p = p.getParent()) {
            if (p instanceof JFileChooser) {
                return (JFileChooser) p;
            }
        }
        return null;
    }

    private static void lightenScrollBars(Component c) {
        if (c instanceof javax.swing.JScrollBar) {
            javax.swing.JScrollBar sb = (javax.swing.JScrollBar) c;
            if (!(sb.getUI() instanceof javax.swing.plaf.metal.MetalScrollBarUI)) {
                sb.setUI(new javax.swing.plaf.metal.MetalScrollBarUI());
            }
            if (!CHOOSER_BG.equals(sb.getBackground())) {
                sb.setBackground(CHOOSER_BG);
            }
            sb.setForeground(new Color(190, 190, 190));
        }
        if (c instanceof Container && !(c instanceof javax.swing.JComboBox)) {
            for (Component child : ((Container) c).getComponents()) {
                lightenScrollBars(child);
            }
        }
    }

    private static void paintLight(Component c) {
        if (c == null) {
            return;
        }
        if (c instanceof javax.swing.JTable) {
            javax.swing.JTable table = (javax.swing.JTable) c;
            table.setBackground(CHOOSER_FIELD);
            table.setForeground(CHOOSER_INK);
            table.setSelectionBackground(CHOOSER_SELECT);
            table.setSelectionForeground(Color.WHITE);
            table.setGridColor(new Color(220, 220, 220));
            javax.swing.table.JTableHeader header = table.getTableHeader();
            if (header != null) {
                lightHeader(header);
            }
        } else if (c instanceof javax.swing.table.JTableHeader) {
            lightHeader((javax.swing.table.JTableHeader) c);
        } else if (c instanceof JList) {
            JList<?> list = (JList<?>) c;
            list.setBackground(CHOOSER_FIELD);
            list.setForeground(CHOOSER_INK);
            list.setSelectionBackground(CHOOSER_SELECT);
            list.setSelectionForeground(Color.WHITE);
        } else if (c instanceof javax.swing.JViewport) {
            c.setBackground(CHOOSER_FIELD);
            ((javax.swing.JViewport) c).setOpaque(true);
        } else if (c instanceof javax.swing.JScrollBar) {
            // 清單檢視的水平捲軸軌道在深黑主題下是黑色
            javax.swing.JScrollBar sb = (javax.swing.JScrollBar) c;
            if (!(sb.getUI() instanceof javax.swing.plaf.metal.MetalScrollBarUI)) {
                sb.setUI(new javax.swing.plaf.metal.MetalScrollBarUI());
            }
            sb.setBackground(CHOOSER_BG);
            sb.setForeground(new Color(190, 190, 190));
        } else if (c instanceof javax.swing.JScrollPane) {
            c.setBackground(CHOOSER_FIELD);
            ((javax.swing.JScrollPane) c).getViewport().setBackground(CHOOSER_FIELD);
        } else if (c instanceof javax.swing.text.JTextComponent) {
            c.setBackground(CHOOSER_FIELD);
            c.setForeground(CHOOSER_INK);
            ((javax.swing.text.JTextComponent) c).setCaretColor(CHOOSER_INK);
        } else if (c instanceof JLabel) {
            c.setForeground(CHOOSER_INK);
        } else if (c instanceof AbstractButton && !(c instanceof javax.swing.plaf.basic.BasicArrowButton)
                && (c.getParent() instanceof javax.swing.JToolBar || c.getParent() instanceof javax.swing.JPanel)
                && (((AbstractButton) c).getText() == null || ((AbstractButton) c).getText().isBlank())) {
            // 上方工具列的資料夾／檢視按鈕：外掛面板在深黑主題下建立時會拿到寶藍底
            c.setBackground(new Color(225, 225, 225));
            c.setForeground(CHOOSER_INK);
        } else if (c instanceof javax.swing.JToolBar) {
            c.setBackground(CHOOSER_BG);
        } else if (c instanceof javax.swing.JComboBox) {
            // 下拉選單由 fixChooserCombos 處理
        } else if (c instanceof JComponent && !(c instanceof AbstractButton)
                && !(c instanceof javax.swing.JSeparator)) {
            if (c.isOpaque() || c instanceof JFileChooser || c instanceof javax.swing.JPanel) {
                c.setBackground(CHOOSER_BG);
            }
        }
        if (c instanceof javax.swing.JScrollPane) {
            javax.swing.JScrollPane sp = (javax.swing.JScrollPane) c;
            if (sp.getColumnHeader() != null) {
                paintLight(sp.getColumnHeader());
            }
        }
        if (c instanceof Container && !(c instanceof javax.swing.JComboBox)) {
            for (Component child : ((Container) c).getComponents()) {
                paintLight(child);
            }
        }
    }

    private static void lightHeader(javax.swing.table.JTableHeader header) {
        header.setOpaque(true);
        header.setBackground(CHOOSER_HEADER);
        header.setForeground(CHOOSER_INK);
        javax.swing.table.TableCellRenderer renderer = header.getDefaultRenderer();
        if (!(renderer instanceof LightHeaderRenderer)) {
            header.setDefaultRenderer(new LightHeaderRenderer(renderer));
        }
    }

    /** 表頭儲存格固定淺灰底黑字。 */
    static final class LightHeaderRenderer implements javax.swing.table.TableCellRenderer {
        private final javax.swing.table.TableCellRenderer delegate;

        LightHeaderRenderer(javax.swing.table.TableCellRenderer delegate) {
            this.delegate = delegate;
        }

        @Override
        public Component getTableCellRendererComponent(javax.swing.JTable table, Object value,
                                                       boolean isSelected, boolean hasFocus, int row, int column) {
            Component c = delegate == null ? new JLabel(value == null ? "" : value.toString())
                    : delegate.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            c.setBackground(CHOOSER_HEADER);
            c.setForeground(CHOOSER_INK);
            if (c instanceof JComponent) {
                ((JComponent) c).setOpaque(true);
            }
            return c;
        }
    }

    /** 選檔面板裡的下拉選單（資料夾、檔案格式）一律淺底深字。 */
    static void fixChooserCombos(Component root) {
        if (root instanceof JComboBox) {
            fixCombo((JComboBox<?>) root);
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                fixChooserCombos(child);
            }
        }
    }

    private static void fixCombo(JComboBox<?> combo) {
        if (Boolean.TRUE.equals(combo.getClientProperty(MARK))) {
            return;
        }
        combo.putClientProperty(MARK, Boolean.TRUE);
        // 一律換成自繪的淺色下拉：BasicComboBoxUI 畫目前選取值的底色時讀的是 UIManager 的
        // ComboBox.background（BBS 深黑主題是深色），不是元件自己的背景；Aqua 的 renderer 又不畫底，
        // 於是變成深底配黑字。
        if (!(combo.getUI() instanceof LightComboBoxUI)) {
            combo.setUI(new LightComboBoxUI());
        }
        combo.setOpaque(true);
        combo.setBackground(CHOOSER_FIELD);
        combo.setForeground(CHOOSER_INK);
        ListCellRenderer<?> renderer = combo.getRenderer();
        if (!(renderer instanceof ReadableRenderer)) {
            combo.setRenderer(new ReadableRenderer(renderer));
        }
        if (combo.getUI() != null && combo.getAccessibleContext() != null) {
            Object child = combo.getUI().getAccessibleChild(combo, 0);
            if (child instanceof JList) {
                JList<?> list = (JList<?>) child;
                list.setBackground(CHOOSER_FIELD);
                list.setForeground(CHOOSER_INK);
                list.setSelectionBackground(CHOOSER_SELECT);
                list.setSelectionForeground(Color.WHITE);
                if (list.getParent() instanceof JComponent) {
                    ((JComponent) list.getParent()).setBackground(CHOOSER_FIELD);
                }
            }
        }
    }

    // ---- 對比計算 ----

    static double luminance(Color c) {
        double[] v = new double[3];
        int[] raw = {c.getRed(), c.getGreen(), c.getBlue()};
        for (int i = 0; i < 3; i++) {
            double s = raw[i] / 255.0;
            v[i] = s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /**
     * 在 {@code background} 上要畫的文字顏色：原本的前景對比足夠就沿用，
     * 不足就改用深色或淺色中對比較高的那個。
     */
    static Color readableOn(Color foreground, Color background) {
        Color bg = background == null ? Color.WHITE : background;
        if (foreground != null && contrast(foreground, bg) >= MIN_CONTRAST) {
            return foreground;
        }
        return contrast(TAB_DARK_INK, bg) >= contrast(TAB_LIGHT_INK, bg) ? TAB_DARK_INK : TAB_LIGHT_INK;
    }

    static Color opaque(Color c, Color fallback) {
        return c == null || c.getAlpha() < 255 ? fallback : c;
    }

    /**
     * macOS 分頁列：選中分頁畫成淺色膠囊配深色字，未選中分頁依分頁列底色挑可讀的文字顏色。
     */
    public static final class ContrastTabbedPaneUI extends BasicTabbedPaneUI {

        public ContrastTabbedPaneUI() {
        }

        public static ComponentUI createUI(JComponent c) {
            return new ContrastTabbedPaneUI();
        }

        Color tabAreaColor() {
            Color area = UIManager.getColor("TabbedPane.tabAreaBackground");
            if (area == null) {
                area = tabPane.getBackground();
            }
            return opaque(area, NightTheme.PANEL);
        }

        Color selectedTabColor() {
            return TAB_SELECTED_BG;
        }

        Color unselectedTabColor() {
            return opaque(tabPane.getBackground(), tabAreaColor());
        }

        @Override
        protected void paintTabBackground(Graphics g, int tabPlacement, int tabIndex,
                                          int x, int y, int w, int h, boolean isSelected) {
            g.setColor(isSelected ? selectedTabColor() : unselectedTabColor());
            g.fillRect(x, y, w, h);
        }

        @Override
        protected void paintTabArea(Graphics g, int tabPlacement, int selectedIndex) {
            Rectangle clip = g.getClipBounds();
            if (clip != null) {
                Color old = g.getColor();
                g.setColor(tabAreaColor());
                g.fillRect(clip.x, clip.y, clip.width, clip.height);
                g.setColor(old);
            }
            super.paintTabArea(g, tabPlacement, selectedIndex);
        }

        @Override
        protected void paintText(Graphics g, int tabPlacement, Font font, FontMetrics metrics,
                                 int tabIndex, String title, Rectangle textRect, boolean isSelected) {
            if (title == null || title.isEmpty()) {
                return;
            }
            Color fg = tabPane.getForegroundAt(tabIndex);
            Color bg = isSelected ? selectedTabColor() : unselectedTabColor();
            if (!isSelected && !tabPane.isEnabledAt(tabIndex)) {
                fg = NightTheme.MUTED;
            }
            fg = readableOn(fg, bg);
            if (!tabPane.isEnabledAt(tabIndex) && !isSelected) {
                fg = NightTheme.MUTED;
            }
            g.setColor(fg);
            BasicGraphicsUtils.drawString(tabPane, (Graphics2D) g, title,
                    textRect.x, textRect.y + metrics.getAscent());
        }
    }

    /** 換成 Metal 後預設是清單檢視；與主程式選檔面板一致改成詳細資料。 */
    private static void showDetailsView(JFileChooser chooser) {
        javax.swing.Action details = chooser.getActionMap().get("viewTypeDetails");
        if (details != null && details.isEnabled()) {
            details.actionPerformed(new java.awt.event.ActionEvent(chooser,
                    java.awt.event.ActionEvent.ACTION_PERFORMED, "viewTypeDetails"));
        }
    }

    /**
     * 選檔面板的「選擇／開啟／取消」等按鈕：Aqua 原生按鈕停用時是灰底配深灰字，幾乎看不見。
     * 換成 Metal 按鈕並固定淺底黑字，停用時改畫中灰字，與淺灰底仍有足夠對比。
     */
    static void fixChooserButtons(Component root) {
        if (root instanceof JButton && !(root instanceof javax.swing.plaf.basic.BasicArrowButton)
                && !(root.getParent() instanceof javax.swing.JToolBar)) {
            JButton b = (JButton) root;
            String label = b.getText() == null ? "" : b.getText().trim();
            if (!label.isEmpty() && !(b.getUI() instanceof ReadableButtonUI)) {
                b.setUI(new ReadableButtonUI());
                b.setOpaque(true);
                b.setBackground(new Color(225, 225, 225));
                b.setForeground(CHOOSER_INK);
            }
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                fixChooserButtons(child);
            }
        }
    }

    /** 選檔面板下拉選單：目前選取值的底色固定淺色，箭頭按鈕也淺底深色箭頭。 */
    public static final class LightComboBoxUI extends BasicComboBoxUI {
        public static ComponentUI createUI(JComponent c) {
            return new LightComboBoxUI();
        }

        @Override
        public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) {
            Color old = g.getColor();
            g.setColor(CHOOSER_FIELD);
            g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            g.setColor(old);
        }

        /**
         * 目前選取值一律黑字：BasicComboBoxUI 在下拉有焦點時改用清單的選取前景（BBS 主題是白色），
         * 配上淺底就變成白底白字。
         */
        @Override
        public void paintCurrentValue(Graphics g, Rectangle bounds, boolean hasFocus) {
            ListCellRenderer<Object> renderer = comboBox.getRenderer();
            if (renderer == null) {
                return;
            }
            @SuppressWarnings("unchecked")
            JList<Object> list = (JList<Object>) listBox;
            Component c = renderer.getListCellRendererComponent(list, comboBox.getSelectedItem(), -1, false, false);
            c.setFont(comboBox.getFont());
            if (comboBox.isEnabled()) {
                c.setForeground(CHOOSER_INK);
                c.setBackground(CHOOSER_FIELD);
            } else {
                c.setForeground(ReadableButtonUI.DISABLED_INK);
                c.setBackground(CHOOSER_FIELD);
            }
            boolean shouldValidate = c instanceof java.awt.Panel || c instanceof javax.swing.JPanel;
            int x = bounds.x;
            int y = bounds.y;
            int w = bounds.width;
            int h = bounds.height;
            Insets padding = getInsets();
            if (padding != null) {
                x += padding.left;
                y += padding.top;
                w -= padding.left + padding.right;
                h -= padding.top + padding.bottom;
            }
            currentValuePane.paintComponent(g, c, comboBox, x, y, w, h, shouldValidate);
        }

        @Override
        protected JButton createArrowButton() {
            JButton b = new javax.swing.plaf.basic.BasicArrowButton(
                    javax.swing.SwingConstants.SOUTH, new Color(225, 225, 225),
                    new Color(180, 180, 180), CHOOSER_INK, new Color(200, 200, 200));
            b.setBackground(new Color(225, 225, 225));
            return b;
        }
    }

    /** 下拉選單項目：清單裡未選中淺底黑字、選中藍底白字；目前選取值黑字。 */
    static final class ReadableRenderer implements ListCellRenderer<Object> {
        private final ListCellRenderer<Object> delegate;

        @SuppressWarnings("unchecked")
        ReadableRenderer(ListCellRenderer<?> delegate) {
            this.delegate = (ListCellRenderer<Object>) delegate;
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            Component c = delegate == null ? new JLabel(value == null ? "" : value.toString())
                    : delegate.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (index >= 0 && isSelected) {
                c.setBackground(CHOOSER_SELECT);
                c.setForeground(Color.WHITE);
            } else {
                c.setBackground(CHOOSER_FIELD);
                c.setForeground(CHOOSER_INK);
            }
            return c;
        }
    }

    /** 選檔面板按鈕：停用時用中灰字，淺灰底上仍看得清楚。 */
    public static final class ReadableButtonUI extends javax.swing.plaf.metal.MetalButtonUI {
        static final Color DISABLED_INK = new Color(90, 90, 90);

        public static ComponentUI createUI(JComponent c) {
            return new ReadableButtonUI();
        }

        @Override
        protected void paintText(Graphics g, JComponent c, Rectangle textRect, String text) {
            AbstractButton b = (AbstractButton) c;
            if (b.isEnabled()) {
                super.paintText(g, c, textRect, text);
                return;
            }
            FontMetrics fm = c.getFontMetrics(c.getFont());
            g.setColor(DISABLED_INK);
            BasicGraphicsUtils.drawStringUnderlineCharAt(c, (Graphics2D) g, text,
                    b.getDisplayedMnemonicIndex(), textRect.x + getTextShiftOffset(),
                    textRect.y + fm.getAscent() + getTextShiftOffset());
        }
    }
}
