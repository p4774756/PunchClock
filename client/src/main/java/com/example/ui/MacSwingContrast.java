package com.example.ui;

import javax.swing.JComboBox;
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
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerEvent;
import java.awt.event.WindowEvent;
import java.lang.reflect.Method;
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
    static final Color CHOOSER_SELECT = new Color(51, 153, 255);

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
        RESTYLED.add(chooser);
        fixChooserCombos(chooser);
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
        try {
            Method setUI = JComponent.class.getDeclaredMethod("setUI", ComponentUI.class);
            setUI.setAccessible(true);
            setUI.invoke(chooser, new MetalFileChooserUI(chooser));
            chooser.setBackground(CHOOSER_BG);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        } finally {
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
        String uiName = combo.getUI() == null ? "" : combo.getUI().getClass().getName();
        if (uiName.contains("apple.laf") || uiName.contains("Aqua")) {
            combo.setUI(new BasicComboBoxUI());
        }
        combo.setOpaque(true);
        combo.setBackground(CHOOSER_FIELD);
        combo.setForeground(CHOOSER_INK);
        ListCellRenderer<?> renderer = combo.getRenderer();
        if (renderer instanceof JComponent) {
            ((JComponent) renderer).setForeground(CHOOSER_INK);
        }
        if (combo.getUI() != null && combo.getAccessibleContext() != null) {
            Object child = combo.getUI().getAccessibleChild(combo, 0);
            if (child instanceof JList) {
                JList<?> list = (JList<?>) child;
                list.setBackground(CHOOSER_FIELD);
                list.setForeground(CHOOSER_INK);
                list.setSelectionBackground(CHOOSER_SELECT);
                list.setSelectionForeground(Color.WHITE);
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
}
