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

    static final int CARD_W = 132;
    static final int CARD_H = 84;

    private final CardGrid grid = new CardGrid();
    private final JLabel empty = new JLabel("目前沒有啟用的外掛（可到「設定 → 外掛」開啟）");
    /** #1298 右上角「管理外掛…」：直接跳到「設定 → 外掛」；只切分頁，不彈窗。 */
    static final String MANAGE_PLUGINS_LABEL = "管理外掛…";
    private final CandyButton manageButton =
            new CandyButton(MANAGE_PLUGINS_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
    private Runnable onManagePlugins;

    ToolsLauncherPanel() {
        super(new BorderLayout(0, 6));
        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        setBorder(new EmptyBorder(12, 12, 12, 12));
        JLabel title = new JLabel("工具");
        title.setFont(UiFonts.chineseBold(15));
        title.setForeground(CandyTheme.INK);
        JLabel hint = new JLabel("點選外掛直接開啟；進入外掛後，點上方「← 工具」返回這裡");
        hint.setFont(UiFonts.chinesePlain(11));
        hint.setForeground(CandyTheme.MUTED);
        JPanel head = new JPanel(new BorderLayout(0, 2));
        head.setOpaque(false);
        head.add(hint, BorderLayout.SOUTH);
        manageButton.setFont(UiFonts.chinesePlain(12));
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
        private static final int GAP = 10;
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
            return Math.max(1, (Math.max(width, CARD_W) + GAP) / (CARD_W + GAP));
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
            return new Dimension(CARD_W, rows * CARD_H + (rows - 1) * GAP);
        }

        @Override
        public void doLayout() {
            int cols = columnsFor(getWidth());
            int i = 0;
            for (java.awt.Component c : getComponents()) {
                int col = i % cols;
                int row = i / cols;
                if (c instanceof Card) {
                    c.setBounds(col * (CARD_W + GAP), row * (CARD_H + GAP), CARD_W, CARD_H);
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
        private boolean hover;

        Card(AnimeShell.ExtraNavItem item, Consumer<AnimeShell.ExtraNavItem> open) {
            this.item = item;
            setPreferredSize(new Dimension(CARD_W, CARD_H));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(item.tooltip().isEmpty() ? item.label() : item.tooltip());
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
                ClassicBevel.fillRaised(g, 0, 0, getWidth(), getHeight(), hover ? new Color(208, 208, 208) : CandyTheme.PANEL);
                int icon = TabNavIcon.ICON_SIZE * 2;
                TabNavIcon.draw(g, item.iconId(), (getWidth() - icon) / 2, 10, icon, hover);
                g.setFont(UiFonts.chinesePlain(12));
                g.setColor(CandyTheme.INK);
                FontMetrics fm = g.getFontMetrics();
                String label = item.label();
                int lw = fm.stringWidth(label);
                g.drawString(label, Math.max(4, (getWidth() - lw) / 2), 10 + icon + 8 + fm.getAscent());
            } finally {
                g.dispose();
            }
        }
    }
}
