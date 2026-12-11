package com.example.ui.hud;

import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.ClassicBevel;
import com.example.ui.UiFonts;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * #1281 底部「工具」頁籤的內容：已啟用的外掛以卡片呈現，點一下直接切進該外掛畫面。
 * 外掛變多也不會撐寬底部導覽列。
 * #1434 卡片用固定尺寸靠左排列、自動換行；只有視窗窄到放不下一張時才縮寬，高度與字級不變。
 */
final class ToolsLauncherPanel extends JPanel {

    /** #1434 固定卡片寬高；視窗變寬時多排幾張，不把卡片拉大或縮小。 */
    static final int CARD_W = 260;
    static final int CARD_H = 64;
    static final int CARD_GAP = 8;
    static final String HINT = "點一下開啟；外掛上方「← 工具」可回來";

    private final CardGrid grid = new CardGrid();
    private final JLabel empty = new JLabel("目前沒有啟用的外掛（可到「設定 → 外掛」開啟）");
    /** #1298 右上角「管理外掛…」：直接跳到「設定 → 外掛」；只切分頁，不彈窗。 */
    static final String MANAGE_PLUGINS_LABEL = "管理外掛…";
    private final CandyButton manageButton =
            new CandyButton(MANAGE_PLUGINS_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
    private Runnable onManagePlugins;
    /** #1676 卡片右上角的未讀小圓點（例如好友傳檔未讀）：外掛 id → 未讀數。 */
    private final java.util.Map<String, Integer> unread = new java.util.HashMap<>();

    ToolsLauncherPanel() {
        super(new BorderLayout(0, 8));
        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        setBorder(new EmptyBorder(10, 10, 10, 10));
        JLabel title = new JLabel("工具");
        title.setFont(UiFonts.chineseBold(14));
        title.setForeground(CandyTheme.INK);
        JLabel hint = new JLabel(HINT);
        hint.setFont(UiFonts.chinesePlain(11));
        hint.setForeground(CandyTheme.MUTED);
        JPanel head = new JPanel(new BorderLayout(0, 1));
        head.setOpaque(false);
        head.add(hint, BorderLayout.SOUTH);
        manageButton.setFont(UiFonts.chinesePlain(11));
        manageButton.setName("toolsManagePlugins");
        manageButton.setToolTipText("前往「設定 → 外掛」開啟或隱藏各個工具");
        manageButton.setFocusable(false);
        manageButton.addActionListener(e -> {
            if (onManagePlugins != null) {
                onManagePlugins.run();
            }
        });
        JPanel manageWrap = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
        manageWrap.setOpaque(false);
        manageWrap.add(manageButton);
        JPanel titleRow = new JPanel(new BorderLayout());
        titleRow.setOpaque(false);
        titleRow.add(title, BorderLayout.WEST);
        titleRow.add(manageWrap, BorderLayout.EAST);
        head.add(titleRow, BorderLayout.NORTH);
        add(head, BorderLayout.NORTH);
        grid.setOpaque(false);
        empty.setFont(UiFonts.chinesePlain(12));
        empty.setForeground(CandyTheme.MUTED);
        add(grid, BorderLayout.CENTER);
    }

    void setOnManagePlugins(Runnable handler) {
        this.onManagePlugins = handler;
    }

    CandyButton manageButtonForTests() {
        return manageButton;
    }

    void setUnreadFor(String pluginId, int count) {
        if (count > 0) {
            unread.put(pluginId, count);
        } else {
            unread.remove(pluginId);
        }
        grid.repaint();
    }

    int unreadForTests(String pluginId) {
        return unread.getOrDefault(pluginId, 0);
    }

    void setItems(List<AnimeShell.ExtraNavItem> items, Consumer<AnimeShell.ExtraNavItem> open) {
        grid.removeAll();
        if (items.isEmpty()) {
            grid.add(empty);
        }
        for (AnimeShell.ExtraNavItem item : items) {
            grid.add(new Card(item, open, id -> unread.getOrDefault(id, 0)));
        }
        grid.revalidate();
        grid.repaint();
    }

    /** 視窗窄於一張卡片時才縮寬；否則永遠用固定 {@link #CARD_W}。 */
    static int cardWidthFor(int gridWidth) {
        if (gridWidth <= 0) {
            return CARD_W;
        }
        return Math.min(CARD_W, gridWidth);
    }

    /** 依格子寬度計算一行可放幾張固定寬卡片。 */
    static int columnsFor(int gridWidth) {
        int cardW = cardWidthFor(gridWidth);
        return Math.max(1, (Math.max(gridWidth, 0) + CARD_GAP) / (cardW + CARD_GAP));
    }

    /**
     * 說明最多兩行：第一行盡量在空白或標點處換行，第二行放不下就加省略號。
     */
    static List<String> fitTwoLines(String text, FontMetrics metrics, int width) {
        List<String> lines = new ArrayList<>(2);
        if (text == null || text.isEmpty() || width <= 0 || metrics == null) {
            return lines;
        }
        if (metrics.stringWidth(text) <= width) {
            lines.add(text);
            return lines;
        }
        int cut = 0;
        for (int i = 1; i <= text.length(); i++) {
            if (metrics.stringWidth(text.substring(0, i)) <= width) {
                cut = i;
            } else {
                break;
            }
        }
        if (cut <= 0) {
            lines.add(CandyTheme.fit(text, metrics, width));
            return lines;
        }
        int pretty = lastBreak(text, cut);
        if (pretty > 0) {
            cut = pretty;
        }
        String line1 = rtrim(text.substring(0, cut));
        String rest = ltrim(text.substring(cut));
        if (line1.isEmpty() && !rest.isEmpty()) {
            return fitTwoLines(rest, metrics, width);
        }
        lines.add(line1);
        if (!rest.isEmpty()) {
            lines.add(CandyTheme.fit(rest, metrics, width));
        }
        return lines;
    }

    private static int lastBreak(String text, int end) {
        int min = Math.max(1, end / 2);
        for (int i = end; i >= min; i--) {
            char c = text.charAt(i - 1);
            if (c == ' ' || c == '\t' || c == '、' || c == '，' || c == ',' || c == '。' || c == '；'
                    || c == '：' || c == ':' || c == '/' || c == '／') {
                return i;
            }
        }
        return end;
    }

    private static String rtrim(String s) {
        int end = s.length();
        while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(0, end);
    }

    private static String ltrim(String s) {
        int start = 0;
        while (start < s.length() && Character.isWhitespace(s.charAt(start))) {
            start++;
        }
        return s.substring(start);
    }

    /** 依寬度自動換行的卡片格；高度跟著列數走，窄視窗也不會裁掉最後一排。 */
    private static final class CardGrid extends JPanel {
        private int lastWidth = -1;

        CardGrid() {
            super(null);
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    if (getWidth() != lastWidth) {
                        revalidate();
                    }
                }
            });
        }

        private int rowsFor(int width) {
            int n = Math.max(1, getComponentCount());
            int cols = columnsFor(width);
            return (n + cols - 1) / cols;
        }

        @Override
        public Dimension getPreferredSize() {
            int width = getWidth() > 0 ? getWidth()
                    : (getParent() != null && getParent().getWidth() > 0 ? getParent().getWidth() : 420);
            int rows = rowsFor(width);
            return new Dimension(cardWidthFor(width), rows * CARD_H + Math.max(0, rows - 1) * CARD_GAP);
        }

        @Override
        public void doLayout() {
            int width = Math.max(0, getWidth());
            int cardW = cardWidthFor(width);
            int cols = columnsFor(width);
            int i = 0;
            for (java.awt.Component c : getComponents()) {
                int col = i % cols;
                int row = i / cols;
                if (c instanceof Card) {
                    c.setBounds(col * (cardW + CARD_GAP), row * (CARD_H + CARD_GAP), cardW, CARD_H);
                } else {
                    c.setBounds(0, 0, width, 24);
                }
                i++;
            }
            lastWidth = width;
        }
    }

    int cardCountForTests() {
        int n = 0;
        for (java.awt.Component c : grid.getComponents()) {
            if (c instanceof Card) {
                n++;
            }
        }
        return n;
    }

    JComponent cardForTests(int index) {
        int n = 0;
        for (java.awt.Component c : grid.getComponents()) {
            if (c instanceof Card) {
                if (n++ == index) {
                    return (Card) c;
                }
            }
        }
        return null;
    }

    private static final class Card extends JComponent {
        private final AnimeShell.ExtraNavItem item;
        private final String icon;
        private final java.util.function.ToIntFunction<String> unreadOf;
        private boolean hover;

        Card(AnimeShell.ExtraNavItem item, Consumer<AnimeShell.ExtraNavItem> open,
             java.util.function.ToIntFunction<String> unreadOf) {
            this.item = item;
            this.unreadOf = unreadOf;
            this.icon = TabNavIcon.iconForPlugin(item.id(), item.iconId());
            setPreferredSize(new Dimension(CARD_W, CARD_H));
            setFocusable(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            String tip = item.tooltip().isEmpty() ? item.label() : item.label() + "：" + item.tooltip();
            setToolTipText(tip);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }

                // 不靠 mouseClicked：第一次進工具頁時焦點轉移或指標微移，AWT 會吃掉 clicked，
                // 看起來要點兩下。改在左鍵放開且仍在卡片內時開啟。
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1 && open != null
                            && e.getX() >= 0 && e.getY() >= 0
                            && e.getX() < getWidth() && e.getY() < getHeight()) {
                        open.accept(item);
                    }
                }
            });
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                ClassicBevel.fillRaised(g, 0, 0, getWidth(), getHeight(), hover ? new Color(212, 212, 212) : CandyTheme.PANEL);
                int size = TabNavIcon.ICON_SIZE * 2;
                int iy = (getHeight() - size) / 2;
                TabNavIcon.draw(g, icon, 8, iy, size, hover);
                int count = unreadOf.applyAsInt(item.id());
                int tx = 8 + size + 8;
                int tw = Math.max(0, getWidth() - tx - 6 - (count > 0 ? 14 : 0));
                String sub = item.tooltip();
                g.setFont(UiFonts.chineseBold(12));
                FontMetrics nm = g.getFontMetrics();
                g.setFont(UiFonts.chinesePlain(11));
                FontMetrics sm = g.getFontMetrics();
                List<String> subLines = sub.isEmpty() ? List.of() : fitTwoLines(sub, sm, tw);
                int block = nm.getHeight() + subLines.size() * sm.getHeight();
                int top = Math.max(0, (getHeight() - block) / 2);
                g.setFont(UiFonts.chineseBold(12));
                g.setColor(CandyTheme.INK);
                g.drawString(CandyTheme.fit(item.label(), nm, tw), tx, top + nm.getAscent());
                if (!subLines.isEmpty()) {
                    g.setFont(UiFonts.chinesePlain(11));
                    g.setColor(CandyTheme.MUTED);
                    int y = top + nm.getHeight();
                    for (String line : subLines) {
                        g.drawString(line, tx, y + sm.getAscent());
                        y += sm.getHeight();
                    }
                }
                if (count > 0) {
                    paintUnreadBadge(g, count);
                }
            } finally {
                g.dispose();
            }
        }

        /** 右上角安靜的紅點（>1 時帶數字），跟底部列徽章同款；不彈窗、不出聲。 */
        private void paintUnreadBadge(Graphics2D g, int count) {
            int badge = 10;
            int x = getWidth() - badge - 6;
            int y = 6;
            g.setColor(new Color(180, 40, 40));
            g.fillOval(x, y, badge, badge);
            if (count > 1) {
                g.setColor(Color.WHITE);
                g.setFont(UiFonts.latinBold(8));
                String label = count > 9 ? "9+" : String.valueOf(count);
                FontMetrics fm = g.getFontMetrics();
                g.drawString(label, x + (badge - fm.stringWidth(label)) / 2,
                        y + (badge + fm.getAscent() - fm.getDescent()) / 2);
            }
        }
    }
}
