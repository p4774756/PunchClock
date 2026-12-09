package com.example.plugin.aquarium;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * #1574 放魚列：開頭一個標題，後面一排物種格。放不下時兩端才出現像素風左右箭頭，
 * 一次捲一整格（最後一格不會被切一半）；捲到底箭頭變灰；滑鼠滾輪也能左右捲。不搶焦點。
 */
final class AquariumReleaseStrip extends JPanel {

    static final int GAP = 4;
    static final Color ARROW_ON = new Color(0xCFE6F5);
    static final Color ARROW_OFF = new Color(0x3E5A72);
    static final Color ARROW_BG = new Color(0x163A5A);
    static final Color ARROW_BG_HOVER = new Color(0x22507A);

    private final Component caption;
    private final List<Component> cells = new ArrayList<>();
    final Arrow left = new Arrow(-1);
    final Arrow right = new Arrow(1);
    private int first;
    private int lastVisible = -1;
    private boolean overflow;
    /** #1605 排版後通知（放魚列捲動、視窗變寬窄），讓物種介紹小卡跟著那一格移動或收起。 */
    private final List<Runnable> layoutListeners = new ArrayList<>();

    AquariumReleaseStrip(Component caption) {
        super(null);
        setOpaque(false);
        this.caption = caption;
        if (caption != null) {
            add(caption);
        }
        add(left);
        add(right);
        addMouseWheelListener(this::onWheel);
    }

    void addLayoutListener(Runnable r) {
        layoutListeners.add(r);
    }

    void addCell(JComponent cell) {
        cells.add(cell);
        add(cell);
        cell.addMouseWheelListener(this::onWheel);
    }

    private void onWheel(MouseWheelEvent e) {
        if (!overflow) {
            return;
        }
        int dir = e.getWheelRotation() > 0 ? 1 : (e.getWheelRotation() < 0 ? -1 : 0);
        if (dir != 0) {
            scrollBy(dir);
            e.consume();
        }
    }

    int firstIndex() {
        return first;
    }

    int lastVisibleIndex() {
        return lastVisible;
    }

    boolean overflowing() {
        return overflow;
    }

    /** 往左（-1）或往右（1）捲一格；回傳是否有動。 */
    boolean scrollBy(int dir) {
        int next = Math.max(0, Math.min(maxFirst(), first + dir));
        if (next == first) {
            return false;
        }
        first = next;
        revalidate();
        doLayout();
        repaint();
        return true;
    }

    /** 確保第 i 格完整露出。 */
    void reveal(int i) {
        if (i < 0 || i >= cells.size()) {
            return;
        }
        doLayout();
        if (!overflow) {
            return;
        }
        while (i < first && scrollBy(-1)) {
            // 往左捲
        }
        while (i > lastVisible && scrollBy(1)) {
            // 往右捲
        }
    }

    private int cellW(int i) {
        return cells.get(i).getPreferredSize().width;
    }

    /** 最後一頁的起點：從最後一格往前塞，塞得下的最前面那格。 */
    private int maxFirst() {
        int avail = cellsArea();
        int used = 0;
        int i = cells.size() - 1;
        for (; i >= 0; i--) {
            int w = cellW(i) + (used > 0 ? GAP : 0);
            if (used + w > avail) {
                break;
            }
            used += w;
        }
        return Math.max(0, Math.min(cells.size() - 1, i + 1));
    }

    private int captionW() {
        return caption == null ? 0 : caption.getPreferredSize().width + GAP;
    }

    private int totalCellsW() {
        int t = 0;
        for (int i = 0; i < cells.size(); i++) {
            t += cellW(i) + (i > 0 ? GAP : 0);
        }
        return t;
    }

    private int cellsArea() {
        Insets in = getInsets();
        int width = getWidth() - in.left - in.right - captionW();
        if (width >= totalCellsW()) {
            return width;
        }
        return Math.max(0, width - 2 * (Arrow.W + GAP));
    }

    @Override
    public void doLayout() {
        Insets in = getInsets();
        int h = getHeight() - in.top - in.bottom;
        int x = in.left;
        if (caption != null) {
            Dimension d = caption.getPreferredSize();
            caption.setBounds(x, in.top + (h - d.height) / 2, d.width, d.height);
            x += d.width + GAP;
        }
        int width = getWidth() - in.right - x;
        overflow = totalCellsW() > width;
        first = overflow ? Math.max(0, Math.min(first, maxFirst())) : 0;
        int ah = Math.min(h, Math.max(14, h - 4));
        if (overflow) {
            left.setVisible(true);
            right.setVisible(true);
            left.setBounds(x, in.top + (h - ah) / 2, Arrow.W, ah);
            right.setBounds(getWidth() - in.right - Arrow.W, in.top + (h - ah) / 2, Arrow.W, ah);
            x += Arrow.W + GAP;
        } else {
            left.setVisible(false);
            right.setVisible(false);
        }
        int limit = overflow ? getWidth() - in.right - Arrow.W - GAP : getWidth() - in.right;
        lastVisible = -1;
        for (int i = 0; i < cells.size(); i++) {
            Component c = cells.get(i);
            Dimension d = c.getPreferredSize();
            if (i < first || x + d.width > limit || (lastVisible >= 0 && lastVisible != i - 1)) {
                // 放不完整的格子不畫（不會露出半格）
                c.setBounds(-10000, 0, d.width, d.height);
                continue;
            }
            c.setBounds(x, in.top + (h - d.height) / 2, d.width, d.height);
            x += d.width + GAP;
            lastVisible = i;
        }
        left.setEnabled(overflow && first > 0);
        right.setEnabled(overflow && lastVisible < cells.size() - 1);
        for (Runnable r : layoutListeners) {
            r.run();
        }
    }

    @Override
    public Dimension getPreferredSize() {
        int h = 0;
        for (Component c : cells) {
            h = Math.max(h, c.getPreferredSize().height);
        }
        if (caption != null) {
            h = Math.max(h, caption.getPreferredSize().height);
        }
        Insets in = getInsets();
        return new Dimension(in.left + in.right + captionW() + totalCellsW(), in.top + in.bottom + h);
    }

    @Override
    public Dimension getMinimumSize() {
        Dimension d = getPreferredSize();
        return new Dimension(captionW() + 2 * (Arrow.W + GAP), d.height);
    }

    /** 像素風左右箭頭：不可聚焦；停用時變灰。 */
    final class Arrow extends JComponent {
        static final int W = 16;
        /** 5×7 的箭頭格（朝右）。 */
        private final String[] grid = {
            "#....",
            "##...",
            "###..",
            "####.",
            "###..",
            "##...",
            "#....",
        };
        final int dir;
        private boolean hover;

        Arrow(int dir) {
            this.dir = dir;
            setFocusable(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(dir < 0 ? "往左捲" : "往右捲");
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (isEnabled()) {
                        scrollBy(Arrow.this.dir);
                    }
                }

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
            };
            addMouseListener(m);
            addMouseWheelListener(AquariumReleaseStrip.this::onWheel);
        }

        @Override
        protected void paintComponent(Graphics g) {
            int w = getWidth();
            int h = getHeight();
            g.setColor(isEnabled() && hover ? ARROW_BG_HOVER : ARROW_BG);
            g.fillRect(0, 0, w, h);
            g.setColor(isEnabled() ? ARROW_ON : ARROW_OFF);
            int px = 2;
            int gw = 5 * px;
            int gh = 7 * px;
            int ox = (w - gw) / 2;
            int oy = (h - gh) / 2;
            for (int r = 0; r < grid.length; r++) {
                for (int c = 0; c < 5; c++) {
                    int cc = dir > 0 ? c : 4 - c;
                    if (grid[r].charAt(cc) == '#') {
                        g.fillRect(ox + c * px + (dir > 0 ? 1 : 0), oy + r * px, px, px);
                    }
                }
            }
        }
    }
}
