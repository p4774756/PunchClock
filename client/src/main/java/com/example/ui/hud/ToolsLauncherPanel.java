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
import java.util.List;
import java.util.function.Consumer;

/**
 * #1281 底部「工具」頁籤的內容：已啟用的外掛以卡片呈現，點一下直接切進該外掛畫面。
 * 外掛變多也不會撐寬底部導覽列。
 */
final class ToolsLauncherPanel extends JPanel {

    /** #1368 精簡卡片：左邊像素圖示、右邊名稱＋一行說明；欄數依寬度自動調整、卡片撐滿欄寬。 */
    static final int CARD_MIN_W = 170;
    static final int CARD_H = 46;
    static final String HINT = "點一下開啟；外掛上方「← 工具」可回來";

    private final CardGrid grid = new CardGrid();
    private final JLabel empty = new JLabel("目前沒有啟用的外掛（可到「設定 → 外掛」開啟）");
    /** #1298 右上角「管理外掛…」：直接跳到「設定 → 外掛」；只切分頁，不彈窗。 */
    static final String MANAGE_PLUGINS_LABEL = "管理外掛…";
    private final CandyButton manageButton =
            new CandyButton(MANAGE_PLUGINS_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
    private Runnable onManagePlugins;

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

    void setItems(List<AnimeShell.ExtraNavItem> items, Consumer<AnimeShell.ExtraNavItem> open) {
        grid.removeAll();
        if (items.isEmpty()) {
            grid.add(empty);
        }
        for (AnimeShell.ExtraNavItem item : items) {
            grid.add(new Card(item, open));
        }
        grid.revalidate();
        grid.repaint();
    }

    /** 依寬度自動換行的卡片格；高度跟著列數走，窄視窗也不會裁掉最後一排。 */
    private static final class CardGrid extends JPanel {
        private static final int GAP = 6;
        private int lastRows = -1;

        CardGrid() {
            super(null);
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    if (rowsFor(getWidth()) != lastRows) {
                        revalidate();
                    }
                }
            });
        }

        private int columnsFor(int width) {
            return Math.max(1, (Math.max(width, CARD_MIN_W) + GAP) / (CARD_MIN_W + GAP));
        }

        private int rowsFor(int width) {
            int n = Math.max(1, getComponentCount());
            int cols = columnsFor(width);
            return (n + cols - 1) / cols;
        }

        @Override
        public Dimension getPreferredSize() {
            int width = getWidth() > 0 ? getWidth() : (getParent() != null && getParent().getWidth() > 0 ? getParent().getWidth() : 420);
            int rows = rowsFor(width);
            return new Dimension(CARD_MIN_W, rows * CARD_H + (rows - 1) * GAP);
        }

        @Override
        public void doLayout() {
            int width = Math.max(getWidth(), CARD_MIN_W);
            int cols = columnsFor(width);
            int cardW = (width - (cols - 1) * GAP) / cols;
            int i = 0;
            for (java.awt.Component c : getComponents()) {
                int col = i % cols;
                int row = i / cols;
                if (c instanceof Card) {
                    c.setBounds(col * (cardW + GAP), row * (CARD_H + GAP), cardW, CARD_H);
                } else {
                    c.setBounds(0, 0, getWidth(), 24);
                }
                i++;
            }
            lastRows = rowsFor(getWidth());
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
        private boolean hover;

        Card(AnimeShell.ExtraNavItem item, Consumer<AnimeShell.ExtraNavItem> open) {
            this.item = item;
            this.icon = TabNavIcon.iconForPlugin(item.id(), item.iconId());
            setPreferredSize(new Dimension(CARD_MIN_W, CARD_H));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(item.tooltip().isEmpty() ? item.label() : item.label() + "：" + item.tooltip());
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

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (javax.swing.SwingUtilities.isLeftMouseButton(e) && open != null) {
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
                int tx = 8 + size + 8;
                int tw = Math.max(0, getWidth() - tx - 6);
                String sub = item.tooltip();
                g.setFont(UiFonts.chineseBold(12));
                FontMetrics nm = g.getFontMetrics();
                g.setFont(UiFonts.chinesePlain(11));
                FontMetrics sm = g.getFontMetrics();
                int block = nm.getHeight() + (sub.isEmpty() ? 0 : sm.getHeight());
                int top = (getHeight() - block) / 2;
                g.setFont(UiFonts.chineseBold(12));
                g.setColor(CandyTheme.INK);
                g.drawString(CandyTheme.fit(item.label(), nm, tw), tx, top + nm.getAscent());
                if (!sub.isEmpty()) {
                    g.setFont(UiFonts.chinesePlain(11));
                    g.setColor(CandyTheme.MUTED);
                    g.drawString(CandyTheme.fit(sub, sm, tw), tx, top + nm.getHeight() + sm.getAscent());
                }
            } finally {
                g.dispose();
            }
        }
    }
}
