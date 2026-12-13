package com.example.ui;

import com.example.model.CheckInHistoryEntry;
import com.example.plugin.ui.StateColor;
import com.example.plugin.ui.StateColors;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.ListModel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

/**
 * 執行記錄表（#1421）：主表只畫時間、名稱、狀態、來源四欄，寬度跟著視窗分配，不出現橫捲軸，
 * 也不自己捲動（十筆全部攤開，由外層頁面捲動）。選一列後，下方用全寬顯示該筆的完整內容，
 * 一行一項（時間、名稱、狀態、來源、結果、技術細節），可選取複製；滑鼠移到列上仍有提示。
 */
public final class CandyHistoryColumns {

    /** 主表四欄。 */
    public static final String[] TITLES = {"時間", "名稱", "狀態", "來源"};
    /** 詳細資料的項目，順序同 {@link CheckInHistoryEntry#toDisplayLine()}。 */
    public static final String[] DETAIL_LABELS = {"時間", "名稱", "狀態", "來源", "結果", "技術細節"};

    static final int FIELDS = DETAIL_LABELS.length;
    static final int ROW_HEIGHT = 28;
    private static final int PAD = 8;
    private static final int GAP = 6;
    /** 時間、名稱、狀態、來源；名稱吃剩下的寬度，窄到放不下時才四欄一起縮。 */
    private static final int[] MIN_WIDTHS = {92, 44, 44, 44};
    private static final int PREFERRED_NAME = 90;

    /** 成功／失敗的狀態色：沿用外掛 API 的共用語意色（#1557），選取列上會自動調到看得清楚。 */
    static final Color STATUS_OK = StateColors.base(StateColor.SUCCESS);
    static final Color STATUS_FAIL = StateColors.base(StateColor.FAIL);
    static final Color ROW_ODD = UiTheme.pick(CandyTheme.ROW_ALT, new Color(0xF0, 0xF0, 0xF0));
    static final Color ROW_HOVER = UiTheme.pick(new Color(0x1A, 0x22, 0x30), new Color(0xD6, 0xE0, 0xF5));
    static final Color GRID = UiTheme.pick(CandyTheme.GRID, new Color(0xD8, 0xD8, 0xD8));
    private static final Color BASE = UiTheme.pick(CandyTheme.ROW, Color.WHITE);

    private static final Pattern SPLIT = Pattern.compile(Pattern.quote(CheckInHistoryEntry.DISPLAY_SEPARATOR));
    private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private CandyHistoryColumns() {
    }

    /** 把一整行拆成六個項目；少於六欄（舊資料）時缺的補空字串。 */
    public static String[] split(String line) {
        String[] columns = new String[FIELDS];
        java.util.Arrays.fill(columns, "");
        if (line == null || line.isEmpty()) {
            return columns;
        }
        String[] raw = SPLIT.split(line, FIELDS);
        if (raw.length < 5) {
            columns[4] = line;
            return columns;
        }
        System.arraycopy(raw, 0, columns, 0, raw.length);
        return columns;
    }

    /** {@code yyyy-MM-dd HH:mm:ss} 縮成 {@code MM-dd HH:mm}；格式不符就原樣回傳。 */
    public static String shortTime(String full) {
        if (full == null) {
            return "";
        }
        try {
            return LocalDateTime.parse(full.trim(), FULL).format(SHORT);
        } catch (Exception e) {
            return full;
        }
    }

    /** 四欄寬度，不含欄間距；總和加上邊距與欄間距不會超過 total。 */
    public static int[] widths(int total) {
        int inner = Math.max(0, total - PAD * 2 - GAP * 3);
        int[] widths = new int[4];
        if (inner <= 0) {
            return widths;
        }
        int fixed = MIN_WIDTHS[0] + MIN_WIDTHS[2] + MIN_WIDTHS[3];
        int name = inner - fixed;
        if (name >= 40) {
            widths[0] = MIN_WIDTHS[0];
            widths[1] = name;
            widths[2] = MIN_WIDTHS[2];
            widths[3] = MIN_WIDTHS[3];
            return widths;
        }
        int[] weight = {MIN_WIDTHS[0], 40, MIN_WIDTHS[2], MIN_WIDTHS[3]};
        int sum = weight[0] + weight[1] + weight[2] + weight[3];
        int used = 0;
        for (int i = 0; i < 3; i++) {
            widths[i] = inner * weight[i] / sum;
            used += widths[i];
        }
        widths[3] = inner - used;
        return widths;
    }

    /** 提示用（滑鼠移到列上）：每項一行，技術細節截短。 */
    public static String tip(String line) {
        String[] columns = split(line);
        StringBuilder html = new StringBuilder("<html>");
        for (int i = 0; i < FIELDS; i++) {
            String value = columns[i];
            if (i == 5) {
                if (value.isEmpty()) {
                    continue;
                }
                if (value.length() > 300) {
                    value = value.substring(0, 300) + "…";
                }
            }
            if (i > 0) {
                html.append("<br>");
            }
            html.append(DETAIL_LABELS[i]).append("：").append(escape(value));
        }
        html.append("</html>");
        return html.toString();
    }

    /** 詳細資料全文，一行一項；技術細節有內容才顯示，且放在最後。 */
    public static String plainDetail(String line) {
        String[] columns = split(line);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < FIELDS; i++) {
            if (i == 5 && columns[i].isEmpty()) {
                continue;
            }
            if (text.length() > 0) {
                text.append("\n");
            }
            text.append(DETAIL_LABELS[i]).append("：");
            if (i == 5) {
                text.append("\n");
            }
            text.append(columns[i] == null ? "" : columns[i]);
        }
        return text.toString();
    }

    /** 右鍵「複製結果」要放進剪貼簿的字：結果，有技術細節時接在後面。 */
    public static String resultForCopy(String line) {
        String[] columns = split(line);
        StringBuilder text = new StringBuilder(columns[4]);
        if (!columns[5].isEmpty()) {
            if (text.length() > 0) {
                text.append("\n");
            }
            text.append(columns[5]);
        }
        return text.toString();
    }

    private static String escape(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    /** 清單：每列一筆，整份攤開、不自己捲動。 */
    public static final class View extends JList<String> {
        private final DetailArea detail = new DetailArea();
        private final JPopupMenu menu = new JPopupMenu();
        private int hover = -1;

        public View(ListModel<String> model) {
            super(model);
            setOpaque(true);
            setBackground(BASE);
            setForeground(CandyTheme.INK);
            setSelectionBackground(CandyTheme.ROW_SELECT);
            setSelectionForeground(Color.WHITE);
            setFixedCellHeight(ROW_HEIGHT);
            setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
            setCellRenderer(new Cell());
            setVisibleRowCount(10);

            JMenuItem copy = new JMenuItem("複製結果");
            copy.setFont(UiFonts.chinesePlain(12));
            copy.addActionListener(e -> copySelectedResult());
            menu.add(copy);
            detail.setComponentPopupMenu(menu);

            addMouseMotionListener(new MouseMotionAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    markHover(e);
                }
            });
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseExited(MouseEvent e) {
                    if (hover != -1) {
                        hover = -1;
                        repaint();
                    }
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    selectUnder(e);
                    maybePopup(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    maybePopup(e);
                }
            });
            addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting()) {
                    showDetail();
                }
            });
            model.addListDataListener(new ListDataListener() {
                @Override
                public void intervalAdded(ListDataEvent e) {
                    showDetail();
                }

                @Override
                public void intervalRemoved(ListDataEvent e) {
                    showDetail();
                }

                @Override
                public void contentsChanged(ListDataEvent e) {
                    showDetail();
                }
            });
        }

        /** 下方的詳細資料區（沒選列時看不到）。 */
        public JTextArea detailPane() {
            return detail;
        }

        /** 目前選的那一列的整行文字，沒選回傳空字串。 */
        public String selectedLine() {
            int index = getSelectedIndex();
            if (index < 0 || index >= getModel().getSize()) {
                return "";
            }
            Object value = getModel().getElementAt(index);
            return value == null ? "" : value.toString();
        }

        public void copySelectedResult() {
            String text = resultForCopy(selectedLine());
            if (text.isEmpty()) {
                return;
            }
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            } catch (Exception ignored) {
                // 剪貼簿被占用時安靜略過，不跳視窗
            }
        }

        JPopupMenu rowMenu() {
            return menu;
        }

        private void showDetail() {
            String line = selectedLine();
            if (line.isEmpty()) {
                detail.setVisible(false);
                return;
            }
            detail.setFont(getFont());
            detail.setText(plainDetail(line));
            detail.setCaretPosition(0);
            detail.setVisible(true);
        }

        private int rowAt(MouseEvent e) {
            int index = locationToIndex(e.getPoint());
            if (index < 0) {
                return -1;
            }
            Rectangle bounds = getCellBounds(index, index);
            return bounds != null && bounds.contains(e.getPoint()) ? index : -1;
        }

        private void selectUnder(MouseEvent e) {
            // 左鍵由 JList 本身處理；右鍵也要先選到那一列，「複製結果」才複製對的那筆
            if (!e.isPopupTrigger()) {
                return;
            }
            int index = rowAt(e);
            if (index >= 0) {
                setSelectedIndex(index);
            }
        }

        private void maybePopup(MouseEvent e) {
            if (e.isPopupTrigger() && rowAt(e) >= 0) {
                menu.show(e.getComponent(), e.getX(), e.getY());
            }
        }

        private void markHover(MouseEvent e) {
            int next = rowAt(e);
            if (next != hover) {
                hover = next;
                repaint();
            }
        }

        @Override
        public Dimension getPreferredSize() {
            int rows = getModel().getSize();
            return new Dimension(200, rows * ROW_HEIGHT);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public String getToolTipText(MouseEvent event) {
            int index = rowAt(event);
            if (index < 0) {
                return getToolTipText();
            }
            Object value = getModel().getElementAt(index);
            return tip(value == null ? "" : value.toString());
        }
    }

    /** 詳細資料：可選取、可複製、自動折行，寬度用整個表格寬。 */
    private static final class DetailArea extends JTextArea {
        private JComponent holder;
        private int laidOutWidth = -1;

        DetailArea() {
            super();
            setEditable(false);
            setLineWrap(true);
            setWrapStyleWord(true);
            setOpaque(true);
            setBackground(BASE);
            setForeground(CandyTheme.INK);
            setBorder(ClassicBevel.sunkenBorder(4));
            setVisible(false);
            addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    if (getWidth() != laidOutWidth) {
                        laidOutWidth = getWidth();
                        SwingUtilities.invokeLater(() -> {
                            invalidate();
                            Container parent = getParent();
                            if (parent != null) {
                                // revalidate 本身會把需要的區域標成待重畫，不必再整塊 repaint（#1394）
                                parent.revalidate();
                            }
                        });
                    }
                }
            });
        }

        void holder(JComponent holder) {
            this.holder = holder;
            holder.setVisible(isVisible());
        }

        @Override
        public void setVisible(boolean visible) {
            super.setVisible(visible);
            if (holder != null) {
                holder.setVisible(visible);
                holder.revalidate();
                holder.repaint();
            }
        }

        @Override
        public Dimension getPreferredSize() {
            Container parent = getParent();
            int width = parent == null ? 0 : parent.getWidth();
            if (width > 20) {
                Insets in = parent.getInsets();
                super.setSize(Math.max(20, width - in.left - in.right), Short.MAX_VALUE);
            }
            return super.getPreferredSize();
        }
    }

    /**
     * 組好整個記錄區：上面是表頭加列，下面是詳細資料。
     * 不放進 JScrollPane，高度由列數決定，整頁一起捲。
     */
    public static JPanel wrapWithDetail(View list, Font headerFont) {
        JPanel table = new JPanel(new BorderLayout());
        table.setOpaque(true);
        table.setBackground(BASE);
        table.setBorder(ClassicBevel.sunkenBorder(0));
        Header header = new Header();
        header.setFont(headerFont);
        table.add(header, BorderLayout.NORTH);
        table.add(list, BorderLayout.CENTER);

        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.setBorder(new EmptyBorder(6, 0, 0, 0));
        holder.add(list.detail, BorderLayout.CENTER);
        list.detail.holder(holder);

        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(table, BorderLayout.CENTER);
        panel.add(holder, BorderLayout.SOUTH);

        // 沒有紀錄時只留下方的空狀態說明，不畫只有表頭的空表格
        ListDataListener empty = new ListDataListener() {
            @Override
            public void intervalAdded(ListDataEvent e) {
                sync();
            }

            @Override
            public void intervalRemoved(ListDataEvent e) {
                sync();
            }

            @Override
            public void contentsChanged(ListDataEvent e) {
                sync();
            }

            private void sync() {
                table.setVisible(list.getModel().getSize() > 0);
                panel.revalidate();
            }
        };
        list.getModel().addListDataListener(empty);
        table.setVisible(list.getModel().getSize() > 0);
        return panel;
    }

    private static final class Cell extends JComponent implements javax.swing.ListCellRenderer<String> {
        private String[] columns = new String[FIELDS];
        private boolean selected;
        private boolean hover;
        private int index;

        @Override
        public Component getListCellRendererComponent(
                JList<? extends String> list, String value, int index, boolean isSelected, boolean cellHasFocus) {
            columns = split(value);
            selected = isSelected;
            this.index = index;
            hover = list instanceof View && ((View) list).hover == index;
            setFont(list.getFont());
            setOpaque(false);
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, ROW_HEIGHT);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = CandyDraw.quality((Graphics2D) graphics);
            Color fill = index % 2 == 1 ? ROW_ODD : BASE;
            if (selected) {
                fill = CandyTheme.ROW_SELECT;
            } else if (hover) {
                fill = ROW_HOVER;
            }
            g.setColor(fill);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(GRID);
            g.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
            Font plain = getFont();
            Font strong = plain.deriveFont(Font.BOLD);
            g.setFont(plain);
            FontMetrics metrics = g.getFontMetrics();
            int[] widths = widths(getWidth());
            int x = PAD;
            int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            String[] cells = {shortTime(columns[0]), columns[1], columns[2], columns[3]};
            for (int i = 0; i < cells.length; i++) {
                g.setColor(textColor(i, fill));
                // 狀態用粗體，成功／失敗在白底上更好認
                g.setFont(i == 2 ? strong : plain);
                g.drawString(CandyTheme.fit(cells[i], g.getFontMetrics(), widths[i]), x, y);
                x += widths[i] + GAP;
            }
            g.dispose();
        }

        /** 文字色：狀態欄用共用語意色，依實際底色（含選取的深藍底）調到對比 ≥ 4.5；其他欄白底黑字、選取時白字。 */
        private Color textColor(int column, Color fill) {
            StateColor state = column == 2 ? stateOf(columns[2]) : null;
            if (state != null) {
                return StateColors.resolve(state, fill);
            }
            return StateColors.ensureContrast(selected ? Color.WHITE : CandyTheme.INK, fill, StateColors.MIN_CONTRAST);
        }

        private StateColor stateOf(String status) {
            return statusState(status);
        }
    }

    /** 狀態欄文字對應的語意色；成功、失敗以外回 null。 */
    static StateColor statusState(String status) {
        if (status == null) {
            return null;
        }
        if (status.contains("成功")) {
            return StateColor.SUCCESS;
        }
        if (status.contains("失敗")) {
            return StateColor.FAIL;
        }
        return null;
    }

    /** 狀態欄在指定底色上的文字色（選取的深藍底、滑過、交錯底都會調到對比 ≥ 4.5）。 */
    static Color statusTextColor(String status, Color fill) {
        StateColor state = statusState(status);
        return state == null ? StateColors.ensureContrast(CandyTheme.INK, fill, StateColors.MIN_CONTRAST)
                : StateColors.resolve(state, fill);
    }

    private static final class Header extends JComponent {
        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 24);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = CandyDraw.quality((Graphics2D) graphics);
            g.setColor(CandyTheme.HEADER);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(CandyTheme.EDGE);
            g.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
            g.setFont(getFont() != null ? getFont().deriveFont(Font.BOLD, 12f) : UiFonts.chineseBold(12));
            g.setColor(CandyTheme.INK);
            FontMetrics metrics = g.getFontMetrics();
            int[] widths = widths(getWidth());
            int x = PAD;
            int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            for (int i = 0; i < TITLES.length; i++) {
                g.drawString(CandyTheme.fit(TITLES[i], metrics, widths[i]), x, y);
                x += widths[i] + GAP;
            }
            g.dispose();
        }
    }
}
