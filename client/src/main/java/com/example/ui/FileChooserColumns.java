package com.example.ui;

import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.TableColumnModelEvent;
import javax.swing.event.TableColumnModelListener;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.ContainerEvent;
import java.awt.event.ContainerListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.prefs.Preferences;

/**
 * 選檔面板「詳細資料」檢視的欄寬與視窗大小（全專案共用）。
 *
 * <p>Swing 預設的詳細資料表格欄寬固定（名稱 150、大小 75、修改日期 130），
 * 視窗拉寬後右邊會留下一大塊空白，名稱與修改日期卻被截斷；手動拉過的欄寬與視窗大小
 * 下次開啟也會忘記。這裡在 {@code client} 核心統一處理，主程式與所有外掛的
 * {@link JFileChooser} 都會套用：
 *
 * <ul>
 *   <li>{@link UiFonts#fileChooser()} 建立時直接套用；外掛若直接 {@code new JFileChooser()}，
 *       由全域 AWT 事件（元件加入、視窗開啟）掃描到後套用，做法與 {@link MacSwingContrast} 相同。</li>
 *   <li>詳細資料表格的欄寬依比例填滿整個可視寬度：名稱約一半，修改日期其次，大小與類型較窄。</li>
 *   <li>使用者拖曳表頭調整欄寬、或調整視窗大小後記住；下次開啟時還原。
 *       記住的欄寬總和小於可視寬度時，把多出來的寬度補給名稱欄，不會再出現右邊空白。</li>
 *   <li>切換資料夾時 Swing 會重建欄位模型並回到預設欄寬，這裡會重新套用。</li>
 * </ul>
 *
 * <p>設定存在 {@link Preferences}（本機使用者設定），測試可用 {@link #setStoreForTest(Store)} 換成暫存。
 */
public final class FileChooserColumns {

    static final String CHOOSER_MARK = "syshelper.fileChooserColumns";
    private static final String CONTAINER_MARK = "syshelper.fileChooserColumns.container";

    /** 記住的視窗大小下限，避免存到不合理的小尺寸。 */
    static final int MIN_DIALOG_WIDTH = 400;
    static final int MIN_DIALOG_HEIGHT = 260;
    /** 使用者把欄位拉到很窄時仍保留的最小寬度。 */
    static final int MIN_COLUMN_WIDTH = 24;

    /** 本機設定存取；測試可替換。 */
    public interface Store {
        String get(String key);

        void put(String key, String value);
    }

    static final class PreferencesStore implements Store {
        private Preferences prefs;

        private Preferences prefs() {
            if (prefs == null) {
                prefs = Preferences.userNodeForPackage(FileChooserColumns.class).node("fileChooser");
            }
            return prefs;
        }

        @Override
        public String get(String key) {
            try {
                return prefs().get(key, null);
            } catch (RuntimeException ex) {
                return null;
            }
        }

        @Override
        public void put(String key, String value) {
            try {
                prefs().put(key, value);
            } catch (RuntimeException ex) {
                // 設定寫不進去不影響選檔。
            }
        }
    }

    private static Store store = new PreferencesStore();
    private static boolean installed;

    private static final Set<JFileChooser> ENHANCED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<JTable, TableState> TABLES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Window, DialogState> DIALOGS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private FileChooserColumns() {
    }

    /** 安裝全域監看：之後出現的任何選檔面板都會自動套用。可重複呼叫。 */
    public static synchronized void install() {
        if (installed) {
            return;
        }
        installed = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(GLOBAL_LISTENER,
                AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK
                        | AWTEvent.HIERARCHY_EVENT_MASK);
    }

    private static final AWTEventListener GLOBAL_LISTENER = event -> {
        if (event instanceof ContainerEvent) {
            ContainerEvent ce = (ContainerEvent) event;
            if (ce.getID() == ContainerEvent.COMPONENT_ADDED) {
                scan(ce.getChild());
            }
        } else if (event instanceof WindowEvent && event.getID() == WindowEvent.WINDOW_OPENED) {
            scan((Window) event.getSource());
        } else if (event instanceof HierarchyEvent) {
            HierarchyEvent he = (HierarchyEvent) event;
            if ((he.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0
                    && he.getComponent() instanceof JFileChooser) {
                scan(he.getComponent());
            }
        }
    };

    /** 找出 root 底下（含自己）的選檔面板並套用。 */
    static void scan(Component root) {
        if (root == null) {
            return;
        }
        if (root instanceof JFileChooser) {
            enhance((JFileChooser) root);
            installSquareChrome((JFileChooser) root);
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                scan(child);
            }
        }
    }

    /** 套用到單一選檔面板；同一個面板只套用一次。 */
    public static void enhance(JFileChooser chooser) {
        if (chooser == null || !ENHANCED.add(chooser)) {
            if (chooser != null) {
                attachTables(chooser);
            }
            return;
        }
        chooser.putClientProperty(CHOOSER_MARK, Boolean.TRUE);
        // 所有選檔面板（含外掛直接 new 的）統一淺色，避免表頭與空白處留著深黑主題色。
        MacSwingContrast.unifyChooserPalette(chooser);
        watchContainers(chooser);
        chooser.addPropertyChangeListener(evt -> {
            String name = evt.getPropertyName();
            if (JFileChooser.DIRECTORY_CHANGED_PROPERTY.equals(name)
                    || "ancestor".equals(name)
                    || "UI".equals(name)
                    || JFileChooser.FILE_VIEW_CHANGED_PROPERTY.equals(name)) {
                SwingUtilities.invokeLater(() -> attachTables(chooser));
            }
        });
        chooser.addAncestorListener(new AncestorListener() {
            @Override
            public void ancestorAdded(AncestorEvent event) {
                attachTables(chooser);
                watchDialog(chooser);
            }

            @Override
            public void ancestorRemoved(AncestorEvent event) {
            }

            @Override
            public void ancestorMoved(AncestorEvent event) {
            }
        });
        attachTables(chooser);
        watchDialog(chooser);
    }

    static boolean isEnhanced(JFileChooser chooser) {
        return ENHANCED.contains(chooser);
    }

    // ---- 找出詳細資料表格 ----

    private static final ContainerListener CONTAINER_LISTENER = new ContainerListener() {
        @Override
        public void componentAdded(ContainerEvent e) {
            Component child = e.getChild();
            if (child instanceof Container) {
                watchContainers((Container) child);
            }
            JFileChooser chooser = enclosingChooser(e.getContainer());
            if (chooser != null) {
                attachTables(chooser);
            }
        }

        @Override
        public void componentRemoved(ContainerEvent e) {
        }
    };

    private static void watchContainers(Container root) {
        if (root instanceof javax.swing.JComponent) {
            javax.swing.JComponent jc = (javax.swing.JComponent) root;
            if (!Boolean.TRUE.equals(jc.getClientProperty(CONTAINER_MARK))) {
                jc.putClientProperty(CONTAINER_MARK, Boolean.TRUE);
                root.addContainerListener(CONTAINER_LISTENER);
            }
        } else {
            root.addContainerListener(CONTAINER_LISTENER);
        }
        for (Component child : root.getComponents()) {
            if (child instanceof Container && !(child instanceof Window)) {
                watchContainers((Container) child);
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

    static List<JTable> findTables(Component root) {
        List<JTable> out = new ArrayList<>();
        collectTables(root, out);
        return out;
    }

    private static void collectTables(Component root, List<JTable> out) {
        if (root instanceof JTable) {
            out.add((JTable) root);
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                collectTables(child, out);
            }
        }
    }

    /** 詳細資料表格目前若存在（已切到詳細資料檢視）就接上。 */
    static void attachTables(JFileChooser chooser) {
        MacSwingContrast.unifyChooserPalette(chooser);
        for (JTable table : findTables(chooser)) {
            attachTable(table);
        }
    }

    static void attachTable(JTable table) {
        TableState state;
        synchronized (TABLES) {
            state = TABLES.get(table);
            if (state == null) {
                state = new TableState(table);
                TABLES.put(table, state);
                state.install();
            }
        }
        state.hookColumnModel();
        state.hookHeader();
        state.layout(false);
    }

    // ---- 欄寬計算 ----

    enum Role { NAME, SIZE, TYPE, DATE, ATTR, OTHER }

    static Role roleOf(Object header, int index) {
        String h = header == null ? "" : header.toString().trim().toLowerCase(Locale.ROOT);
        if (h.contains("名稱") || h.equals("name") || h.contains("檔名")
                || h.contains("文件名") || h.contains("名前")) {
            return Role.NAME;
        }
        if (h.contains("大小") || h.equals("size") || h.contains("サイズ")) {
            return Role.SIZE;
        }
        if (h.contains("類型") || h.contains("类型") || h.contains("種類") || h.equals("type")
                || h.contains("kind")) {
            return Role.TYPE;
        }
        if (h.contains("日期") || h.contains("時間") || h.contains("修改") || h.contains("date")
                || h.contains("modified") || h.contains("更新")) {
            return Role.DATE;
        }
        if (h.contains("屬性") || h.contains("属性") || h.contains("attr")) {
            return Role.ATTR;
        }
        if (h.isEmpty() && index == 0) {
            return Role.NAME;
        }
        return Role.OTHER;
    }

    static double weightOf(Role role) {
        switch (role) {
            case NAME:
                return 50;
            case DATE:
                return 24;
            case SIZE:
                return 13;
            case TYPE:
                return 13;
            case ATTR:
                return 10;
            default:
                return 12;
        }
    }

    /**
     * 依欄位角色分配比例，總和剛好等於 {@code viewportWidth}。
     * 找不到名稱欄時以第一欄當名稱欄。
     */
    static int[] defaultWidths(Object[] headers, int viewportWidth) {
        int n = headers == null ? 0 : headers.length;
        if (n == 0 || viewportWidth <= 0) {
            return new int[Math.max(n, 0)];
        }
        Role[] roles = new Role[n];
        boolean hasName = false;
        for (int i = 0; i < n; i++) {
            roles[i] = roleOf(headers[i], i);
            hasName |= roles[i] == Role.NAME;
        }
        if (!hasName) {
            roles[0] = Role.NAME;
        }
        double[] weights = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) {
            weights[i] = weightOf(roles[i]);
            total += weights[i];
        }
        int[] out = new int[n];
        int used = 0;
        int nameIndex = 0;
        for (int i = 0; i < n; i++) {
            out[i] = (int) Math.floor(viewportWidth * weights[i] / total);
            used += out[i];
            if (roles[i] == Role.NAME) {
                nameIndex = i;
            }
        }
        out[nameIndex] += viewportWidth - used;
        return out;
    }

    /**
     * 還原使用者記住的欄寬：總和小於可視寬度時，把差額補給名稱欄（沒有名稱欄就補給第一欄）；
     * 總和大於或等於可視寬度時照原樣還原（可橫向捲動）。
     */
    static int[] restoreWidths(int[] saved, Object[] headers, int viewportWidth) {
        int[] out = saved.clone();
        long sum = 0;
        for (int w : out) {
            sum += w;
        }
        if (viewportWidth > 0 && sum > 0 && sum < viewportWidth && out.length > 0) {
            // 依記住的比例放大到剛好填滿，使用者拉出來的相對欄寬維持不變。
            int used = 0;
            int widest = 0;
            for (int i = 0; i < out.length; i++) {
                out[i] = (int) Math.floor((double) viewportWidth * saved[i] / sum);
                used += out[i];
                if (out[i] > out[widest]) {
                    widest = i;
                }
            }
            out[widest] += viewportWidth - used;
        }
        return out;
    }

    static int sumWidths(JTable table) {
        int sum = 0;
        TableColumnModel cm = table.getColumnModel();
        for (int i = 0; i < cm.getColumnCount(); i++) {
            sum += cm.getColumn(i).getWidth();
        }
        return sum;
    }

    static int viewportWidth(JTable table) {
        Container parent = table.getParent();
        if (parent instanceof javax.swing.JViewport) {
            int w = parent.getWidth();
            if (w > 0) {
                return w;
            }
            Dimension extent = ((javax.swing.JViewport) parent).getExtentSize();
            if (extent != null && extent.width > 0) {
                return extent.width;
            }
            return 0;
        }
        return parent == null ? 0 : parent.getWidth();
    }

    static Object[] headers(JTable table) {
        TableColumnModel cm = table.getColumnModel();
        Object[] out = new Object[cm.getColumnCount()];
        for (int i = 0; i < out.length; i++) {
            out[i] = cm.getColumn(i).getHeaderValue();
        }
        return out;
    }

    // ---- 儲存 ----

    static String columnsKey(int count) {
        return "columns." + count;
    }

    static int[] loadColumns(int count) {
        String raw = store.get(columnsKey(count));
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = raw.split(",");
        if (parts.length != count) {
            return null;
        }
        int[] out = new int[count];
        try {
            for (int i = 0; i < count; i++) {
                out[i] = Integer.parseInt(parts[i].trim());
                if (out[i] < MIN_COLUMN_WIDTH) {
                    return null;
                }
            }
        } catch (NumberFormatException ex) {
            return null;
        }
        return out;
    }

    static void saveColumns(int[] widths) {
        if (widths == null || widths.length == 0) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < widths.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(Math.max(MIN_COLUMN_WIDTH, widths[i]));
        }
        store.put(columnsKey(widths.length), sb.toString());
    }

    static Dimension loadDialogSize() {
        String w = store.get("dialog.width");
        String h = store.get("dialog.height");
        if (w == null || h == null) {
            return null;
        }
        try {
            int width = Integer.parseInt(w.trim());
            int height = Integer.parseInt(h.trim());
            if (width < MIN_DIALOG_WIDTH || height < MIN_DIALOG_HEIGHT) {
                return null;
            }
            return new Dimension(width, height);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    static void saveDialogSize(int width, int height) {
        if (width < MIN_DIALOG_WIDTH || height < MIN_DIALOG_HEIGHT) {
            return;
        }
        store.put("dialog.width", Integer.toString(width));
        store.put("dialog.height", Integer.toString(height));
    }

    /** 把記住的大小限制在螢幕可用範圍內。 */
    static Dimension clampToScreen(Dimension size, Rectangle screen) {
        if (size == null) {
            return null;
        }
        int w = size.width;
        int h = size.height;
        if (screen != null && screen.width > 0 && screen.height > 0) {
            w = Math.min(w, screen.width);
            h = Math.min(h, screen.height);
        }
        return new Dimension(Math.max(w, MIN_DIALOG_WIDTH), Math.max(h, MIN_DIALOG_HEIGHT));
    }

    static Rectangle screenBounds(Window window) {
        try {
            GraphicsConfiguration gc = window == null ? null : window.getGraphicsConfiguration();
            if (gc == null) {
                if (GraphicsEnvironment.isHeadless()) {
                    return null;
                }
                gc = GraphicsEnvironment.getLocalGraphicsEnvironment()
                        .getDefaultScreenDevice().getDefaultConfiguration();
            }
            Rectangle b = gc.getBounds();
            Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            return new Rectangle(b.x + in.left, b.y + in.top,
                    b.width - in.left - in.right, b.height - in.top - in.bottom);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public static void setStoreForTest(Store s) {
        store = s == null ? new PreferencesStore() : s;
    }

    // ---- 表格狀態 ----

    static final class TableState {
        final JTable table;
        boolean applying;
        boolean userResizing;
        TableColumnModel hookedModel;
        JTableHeader hookedHeader;
        boolean viewportHooked;
        boolean relayoutPending;
        /** 最近一次由我們套用或由使用者拖曳決定的欄寬。 */
        int[] lastApplied;
        TableColumnModel lastAppliedModel;
        int lastViewport = -1;
        /** 使用者拖曳後，在視窗寬度改變之前維持使用者拉出的寬度（即使右邊留白）。 */
        boolean holdUserWidths;

        TableState(JTable table) {
            this.table = table;
        }

        void install() {
            table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
            table.addPropertyChangeListener("columnModel", evt -> {
                hookColumnModel();
                scheduleLayout();
            });
            table.addPropertyChangeListener("tableHeader", evt -> hookHeader());
            table.addPropertyChangeListener("model", evt -> scheduleLayout());
            table.getModel().addTableModelListener(modelListener);
            table.addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    scheduleLayout();
                }
            });
            table.addHierarchyListener(e -> {
                if ((e.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0) {
                    hookViewport();
                    scheduleLayout();
                }
            });
            hookViewport();
        }

        private final TableModelListener modelListener = new TableModelListener() {
            @Override
            public void tableChanged(TableModelEvent e) {
                scheduleLayout();
            }
        };

        private final TableColumnModelListener columnListener = new TableColumnModelListener() {
            @Override
            public void columnAdded(TableColumnModelEvent e) {
                scheduleLayout();
            }

            @Override
            public void columnRemoved(TableColumnModelEvent e) {
                scheduleLayout();
            }

            @Override
            public void columnMoved(TableColumnModelEvent e) {
            }

            @Override
            public void columnMarginChanged(ChangeEvent e) {
                if (applying || userResizing) {
                    return;
                }
                // 使用者放開滑鼠後才結束拖曳狀態；若這時欄寬和上次套用的不同，視為使用者調整並記住。
                if (headerResizeHappened()) {
                    return;
                }
                // 其他來源（外觀重建、Swing 自己調整）改了欄寬，稍後檢查是否需要重新套用。
                scheduleLayout();
            }

            @Override
            public void columnSelectionChanged(ListSelectionEvent e) {
            }
        };

        void hookColumnModel() {
            TableColumnModel cm = table.getColumnModel();
            if (cm != hookedModel) {
                if (hookedModel != null) {
                    hookedModel.removeColumnModelListener(columnListener);
                }
                hookedModel = cm;
                cm.addColumnModelListener(columnListener);
            }
        }

        boolean headerResizeHappened() {
            JTableHeader header = table.getTableHeader();
            if (header != null && header.getResizingColumn() != null) {
                userResizing = true;
                return true;
            }
            if (!sameAsLastApplied()) {
                // 欄寬在非拖曳狀態下被改掉，而且不是我們改的：可能是使用者剛放開表頭。
                // 只有在滑鼠位於表頭上時才當作使用者調整，避免把 Swing 重設誤存。
                if (pointerOverHeader()) {
                    userAdjusted();
                    return true;
                }
            }
            return false;
        }

        boolean pointerOverHeader() {
            JTableHeader header = table.getTableHeader();
            if (header == null || !header.isShowing()) {
                return false;
            }
            try {
                java.awt.PointerInfo pi = java.awt.MouseInfo.getPointerInfo();
                if (pi == null) {
                    return false;
                }
                Point p = pi.getLocation();
                SwingUtilities.convertPointFromScreen(p, header);
                return header.contains(p);
            } catch (RuntimeException ex) {
                return false;
            }
        }

        int[] currentWidths() {
            TableColumnModel cm = table.getColumnModel();
            int[] widths = new int[cm.getColumnCount()];
            for (int i = 0; i < widths.length; i++) {
                widths[i] = cm.getColumn(i).getWidth();
            }
            return widths;
        }

        boolean sameAsLastApplied() {
            if (lastApplied == null || lastAppliedModel != table.getColumnModel()) {
                return false;
            }
            int[] cur = currentWidths();
            if (cur.length != lastApplied.length) {
                return false;
            }
            for (int i = 0; i < cur.length; i++) {
                if (Math.abs(cur[i] - lastApplied[i]) > 1) {
                    return false;
                }
            }
            return true;
        }

        /** 使用者調整了欄寬：記住目前寬度，並在視窗寬度改變前不要覆蓋。 */
        void userAdjusted() {
            int[] cur = currentWidths();
            if (cur.length == 0) {
                return;
            }
            saveColumns(cur);
            lastApplied = cur;
            lastAppliedModel = table.getColumnModel();
            lastViewport = viewportWidth(table);
            holdUserWidths = true;
        }

        void hookHeader() {
            JTableHeader header = table.getTableHeader();
            if (header == null || header == hookedHeader) {
                return;
            }
            hookedHeader = header;
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    userResizing = header.getResizingColumn() != null;
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (header.getResizingColumn() != null) {
                        userResizing = true;
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (userResizing || header.getResizingColumn() != null) {
                        userResizing = false;
                        userAdjusted();
                    }
                }
            };
            header.addMouseListener(mouse);
            header.addMouseMotionListener(mouse);
        }

        void hookViewport() {
            if (viewportHooked) {
                return;
            }
            Container parent = table.getParent();
            if (parent instanceof javax.swing.JViewport) {
                viewportHooked = true;
                parent.addComponentListener(new ComponentAdapter() {
                    @Override
                    public void componentResized(ComponentEvent e) {
                        scheduleLayout();
                    }
                });
            }
        }

        void scheduleLayout() {
            if (relayoutPending) {
                return;
            }
            relayoutPending = true;
            SwingUtilities.invokeLater(() -> {
                relayoutPending = false;
                layout(false);
            });
        }


        /**
         * 套用欄寬。
         *
         * @param force 強制重新套用（測試用）
         */
        void layout(boolean force) {
            if (userResizing) {
                return;
            }
            int vp = viewportWidth(table);
            TableColumnModel cm = table.getColumnModel();
            int n = cm.getColumnCount();
            if (vp <= 0 || n == 0) {
                return;
            }
            if (table.getAutoResizeMode() != JTable.AUTO_RESIZE_OFF) {
                table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
            }
            boolean sameModel = lastAppliedModel == cm;
            // 換資料夾時 Swing 會重建欄位模型；視窗寬度沒變就沿用使用者剛拉的寬度。
            boolean sameShape = lastApplied != null && lastApplied.length == n;
            if (holdUserWidths && sameShape && vp == lastViewport && !force) {
                if (sameAsLastApplied()) {
                    return;
                }
                // 使用者拖曳後又被 Swing 重設（例如換資料夾）：回到使用者拉的寬度。
                applyWidths(lastApplied);
                return;
            }
            if (holdUserWidths && vp != lastViewport) {
                holdUserWidths = false;
            }
            Object[] heads = headers(table);
            int[] saved = loadColumns(n);
            int[] target = saved != null ? restoreWidths(saved, heads, vp) : defaultWidths(heads, vp);
            if (!force && sameModel && sameAsLastApplied() && vp == lastViewport) {
                return;
            }
            applyWidths(target);
            lastViewport = vp;
        }

        void applyWidths(int[] target) {
            TableColumnModel cm = table.getColumnModel();
            int n = Math.min(cm.getColumnCount(), target.length);
            applying = true;
            try {
                for (int i = 0; i < n; i++) {
                    TableColumn col = cm.getColumn(i);
                    col.setPreferredWidth(target[i]);
                    col.setWidth(target[i]);
                }
            } finally {
                applying = false;
            }
            lastApplied = currentWidths();
            lastAppliedModel = cm;
            table.revalidate();
            table.repaint();
            JTableHeader header = table.getTableHeader();
            if (header != null) {
                header.revalidate();
                header.repaint();
            }
        }
    }

    /** 測試用：立刻重新套用某個表格的欄寬。 */
    static void relayoutNow(JTable table) {
        TableState s = TABLES.get(table);
        if (s != null) {
            s.layout(true);
        }
    }

    // ---- 視窗大小 ----

    static final class DialogState {
        boolean restored;
        boolean programmatic;
        boolean userResized;
    }

    private static final String CHROME_MARK = "syshelper.chooserSquareChrome";

    /**
     * 選檔面板對話框改用與主視窗相同的方形自訂標題列。對話框由 JFileChooser 內部建立，
     * 在面板被加進對話框、視窗尚未可顯示時換掉系統標題列；已經顯示過的不動。
     */
    static void installSquareChrome(JFileChooser chooser) {
        Window w = SwingUtilities.getWindowAncestor(chooser);
        if (!(w instanceof JDialog)) {
            return;
        }
        JDialog dialog = (JDialog) w;
        if (dialog.isDisplayable() || dialog.isUndecorated()
                || Boolean.TRUE.equals(dialog.getRootPane().getClientProperty(CHROME_MARK))) {
            return;
        }
        if (chooserDialog(chooser) == null) {
            return;
        }
        try {
            String title = dialog.getTitle();
            if (title == null || title.isBlank()) {
                title = chooser.getDialogTitle();
            }
            WindowChrome.installDialog(dialog, title);
            dialog.getRootPane().putClientProperty(CHROME_MARK, Boolean.TRUE);
        } catch (RuntimeException ex) {
            // 無法換標題列時保留系統標題列，不影響選檔
        }
    }

    /** 選檔面板所在的對話框；只處理內容就是選檔面板本身的對話框，不動主視窗。 */
    static Window chooserDialog(JFileChooser chooser) {
        Window w = SwingUtilities.getWindowAncestor(chooser);
        if (!(w instanceof Dialog)) {
            return null;
        }
        Container content = w instanceof JDialog ? ((JDialog) w).getContentPane()
                : ((Dialog) w).getComponentCount() > 0 ? (Container) w : null;
        if (content == null) {
            return null;
        }
        if (content == chooser) {
            return w;
        }
        for (Component c : content.getComponents()) {
            if (c == chooser) {
                return w;
            }
        }
        return null;
    }

    static void watchDialog(JFileChooser chooser) {
        Window w = chooserDialog(chooser);
        if (w == null) {
            return;
        }
        DialogState state;
        synchronized (DIALOGS) {
            state = DIALOGS.get(w);
            if (state == null) {
                state = new DialogState();
                DIALOGS.put(w, state);
                final DialogState st = state;
                w.addComponentListener(new ComponentAdapter() {
                    @Override
                    public void componentResized(ComponentEvent e) {
                        if (!st.programmatic && w.isShowing()) {
                            st.userResized = true;
                            saveDialogSize(w.getWidth(), w.getHeight());
                        }
                    }
                });
                w.addWindowListener(new java.awt.event.WindowAdapter() {
                    @Override
                    public void windowClosing(WindowEvent e) {
                        saveIfResized(w, st);
                    }

                    @Override
                    public void windowClosed(WindowEvent e) {
                        saveIfResized(w, st);
                    }
                });
            }
        }
        restoreDialogSize(w, state);
    }

    private static void saveIfResized(Window w, DialogState st) {
        if (st.userResized) {
            saveDialogSize(w.getWidth(), w.getHeight());
        }
    }

    static void restoreDialogSize(Window w, DialogState st) {
        if (st.restored) {
            return;
        }
        st.restored = true;
        Dimension saved = loadDialogSize();
        if (saved == null) {
            return;
        }
        Dimension size = clampToScreen(saved, screenBounds(w));
        if (size.width == w.getWidth() && size.height == w.getHeight()) {
            return;
        }
        st.programmatic = true;
        try {
            w.setSize(size);
        } finally {
            st.programmatic = false;
        }
    }
}
