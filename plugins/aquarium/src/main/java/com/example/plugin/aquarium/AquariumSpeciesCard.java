package com.example.plugin.aquarium;

import com.example.ui.UiFonts;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * #1605 放魚列物種介紹小卡：滑鼠停在物種格上時，在缸裡那一格正上方浮出像素風小卡，
 * 取代原本只有「選擇○○，在缸裡點一下放出」的純文字 tooltip。
 * 只是一個不吃滑鼠、不可聚焦的子元件，不開新視窗、不彈窗、不搶焦點。
 * 位置永遠在缸的可視範圍內：左右靠邊緣時往內推、小尾巴仍指向那一格；缸太矮放不下時改貼在缸頂。
 */
final class AquariumSpeciesCard extends JComponent {

    static final int SHOW_DELAY_MS = 350;
    static final int MARGIN = 4;
    static final int GAP = 4;
    static final int TAIL = 5;
    static final int BORDER = 2;
    static final int PAD_X = 9;
    static final int PAD_Y = 7;
    static final int LINE_GAP = 3;

    static final Color OUTER = new Color(0x03101E);
    static final Color FRAME_HI = new Color(0x9FD3EE);
    static final Color FRAME_LO = new Color(0x3C6E94);
    static final Color BG = new Color(0x0A2846);
    static final Color BG_TOP = new Color(0x123A60);
    static final Color NAME = new Color(0xFFE08A);
    static final Color INTRO = new Color(0xE6F6FF);
    static final Color META = new Color(0xB9D8EA);
    static final Color CLEANER = new Color(0x9BE8B0);
    static final Color HINT = new Color(0x8FB3CC);
    static final Color BLOCKED = new Color(0xFFB08A);
    static final Color RULE = new Color(0x2A5578);

    private final AquariumPanel owner;
    private AquariumSpeciesGuide.Card card;
    private Icon icon;
    private JComponent anchor;
    /** 小尾巴中心在小卡內的 x。 */
    private int tailX;
    private final Timer delay;
    private JComponent pending;

    AquariumSpeciesCard(AquariumPanel owner) {
        this.owner = owner;
        setOpaque(false);
        setFocusable(false);
        setVisible(false);
        setEnabled(false);
        delay = new Timer(SHOW_DELAY_MS, e -> {
            if (pending != null) {
                showFor(pending);
            }
        });
        delay.setRepeats(false);
    }

    /** 不吃滑鼠：點擊、移動都交給底下的缸。 */
    @Override
    public boolean contains(int x, int y) {
        return false;
    }

    // ---------------------------------------------------------------- 停留追蹤

    void install(JComponent button, String species) {
        button.putClientProperty("aqua.card", species);
        AquariumSpeciesGuide.Entry entry = AquariumSpeciesGuide.get(species);
        if (entry != null) {
            // 不再用系統 tooltip，改把介紹放進無障礙描述
            button.getAccessibleContext().setAccessibleDescription(entry.name + "：" + entry.intro);
        }
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hover(button);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (pending == button || anchor == button) {
                    scheduleHide(button);
                }
            }
        };
        button.addMouseListener(m);
        button.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && !button.isShowing()
                    && (pending == button || anchor == button)) {
                hideCard();
            }
        });
    }

    /**
     * 滑鼠離開某一格：稍等一下再收起。從一格直接移到隔壁格時，會先收到離開、再收到進入，
     * 這段空檔不收，小卡就能直接換成下一格的內容，不會閃一下。
     */
    private void scheduleHide(JComponent button) {
        SwingUtilities.invokeLater(() -> {
            if (pending == button || anchor == button) {
                hideCard();
            }
        });
    }

    /** 滑鼠停到某一格：已經有小卡就直接換內容，否則等停留時間到再出現。 */
    void hover(JComponent button) {
        if (isVisible() && anchor != null) {
            showFor(button);
            return;
        }
        pending = button;
        delay.restart();
    }

    /** 放魚列重新排版（左右箭頭、滾輪、視窗大小）：小卡跟著那一格；那一格被捲出去就收起。 */
    void stripLaidOut() {
        if (anchor == null || !isVisible()) {
            return;
        }
        JComponent button = anchor;
        if (!button.isShowing() || !visibleInAncestors(button)) {
            // 左右箭頭把這一格捲出去了
            hideCard();
            return;
        }
        place();
    }

    /** 缸或資料變了（水質、數量、連線）時，正在顯示的小卡重新組字。 */
    void refresh() {
        if (anchor != null && isVisible()) {
            showFor(anchor);
        }
    }

    void hideCard() {
        delay.stop();
        pending = null;
        anchor = null;
        if (isVisible()) {
            setVisible(false);
            repaintParent();
        }
    }

    void showFor(JComponent button) {
        Object sp = button.getClientProperty("aqua.card");
        if (!(sp instanceof String) || !button.isShowing() || !visibleInAncestors(button)) {
            hideCard();
            return;
        }
        AquariumSpeciesGuide.Card c = owner.speciesCardForTests((String) sp);
        if (c == null) {
            hideCard();
            return;
        }
        delay.stop();
        pending = button;
        anchor = button;
        card = c;
        icon = AquariumIcons.species((String) sp, 2);
        setVisible(true);
        place();
    }

    private void repaintParent() {
        if (getParent() != null) {
            getParent().repaint();
        }
    }

    /** 這一格有沒有被放魚列裁掉（捲出去的格子會被搬到畫面外）。 */
    static boolean visibleInAncestors(Component c) {
        Rectangle r = new Rectangle(0, 0, c.getWidth(), c.getHeight());
        Component cur = c;
        while (cur.getParent() != null) {
            r = SwingUtilities.convertRectangle(cur, r, cur.getParent());
            cur = cur.getParent();
            Rectangle b = new Rectangle(0, 0, cur.getWidth(), cur.getHeight());
            r = r.intersection(b);
            if (r.isEmpty()) {
                return false;
            }
            if (cur instanceof java.awt.Window) {
                break;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- 位置

    private void place() {
        Component host = getParent();
        if (host == null || anchor == null) {
            return;
        }
        Dimension d = getPreferredSize();
        Rectangle a = SwingUtilities.convertRectangle(anchor.getParent(), anchor.getBounds(), host);
        Rectangle r = placement(a, d.width, d.height, host.getWidth(), host.getHeight());
        tailX = a.x + a.width / 2 - r.x;
        setBounds(r);
        revalidate();
        repaint();
        host.repaint();
    }

    /**
     * 小卡位置（相對於缸）：水平置中對齊那一格，超出左右邊緣就往內推；
     * 垂直放在那一格上方（缸底），缸太矮時貼缸頂。
     */
    static Rectangle placement(Rectangle anchor, int cw, int ch, int hostW, int hostH) {
        int x = anchor.x + anchor.width / 2 - cw / 2;
        x = Math.max(MARGIN, Math.min(x, hostW - cw - MARGIN));
        if (hostW - cw - MARGIN < MARGIN) {
            x = Math.max(0, (hostW - cw) / 2);
        }
        int y = hostH - ch - GAP;
        if (y < MARGIN) {
            y = Math.max(0, Math.min(MARGIN, hostH - ch));
        }
        return new Rectangle(x, y, cw, ch);
    }

    // ---------------------------------------------------------------- 畫

    private Font nameFont() {
        return UiFonts.chineseBold(13);
    }

    private Font textFont() {
        return UiFonts.chinesePlain(12);
    }

    private List<Object[]> rows() {
        List<Object[]> rows = new ArrayList<>();
        if (card == null) {
            return rows;
        }
        rows.add(new Object[] {"name", card.name});
        rows.add(new Object[] {"intro", card.intro});
        rows.add(new Object[] {"rule", ""});
        rows.add(new Object[] {"meta", card.role});
        if (card.cleanerBadge != null) {
            rows.add(new Object[] {"cleaner", card.cleanerBadge});
        }
        if (card.cleanerEffect != null) {
            rows.add(new Object[] {"cleaner", card.cleanerEffect});
        }
        rows.add(new Object[] {"meta", card.layer});
        rows.add(new Object[] {"hint", card.hint});
        return rows;
    }

    private Font fontFor(String kind) {
        return "name".equals(kind) ? nameFont() : textFont();
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(textFont());
        FontMetrics nm = getFontMetrics(nameFont());
        int iconW = icon == null ? 0 : icon.getIconWidth() + 6;
        int w = 0;
        int h = 0;
        for (Object[] row : rows()) {
            String kind = (String) row[0];
            if ("rule".equals(kind)) {
                h += 6;
                continue;
            }
            FontMetrics m = "name".equals(kind) ? nm : fm;
            int rw = m.stringWidth((String) row[1]) + ("name".equals(kind) ? iconW : 0);
            w = Math.max(w, rw);
            h += m.getHeight() + LINE_GAP;
        }
        w += PAD_X * 2 + BORDER * 2;
        h += PAD_Y * 2 + BORDER * 2 + TAIL - LINE_GAP;
        return new Dimension(w, h);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        if (card == null) {
            return;
        }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            int w = getWidth();
            int bodyH = getHeight() - TAIL;
            // 外框（深藍黑）→ 像素倒角（左上亮、右下暗）→ 底色
            g.setColor(OUTER);
            fillPixelRect(g, 0, 0, w, bodyH, 2);
            g.setColor(FRAME_LO);
            fillPixelRect(g, 1, 1, w - 2, bodyH - 2, 2);
            g.setColor(FRAME_HI);
            fillPixelRect(g, 1, 1, w - 3, bodyH - 3, 2);
            g.setColor(FRAME_LO);
            g.fillRect(BORDER + 1, bodyH - BORDER, w - BORDER * 2 - 1, 1);
            g.fillRect(w - BORDER, BORDER + 1, 1, bodyH - BORDER * 2 - 1);
            g.setColor(BG);
            g.fillRect(BORDER, BORDER, w - BORDER * 2, bodyH - BORDER * 2);
            g.setColor(BG_TOP);
            g.fillRect(BORDER, BORDER, w - BORDER * 2, 2);

            // 小尾巴（階梯狀像素三角），指向那一格，夾在框內
            int tx = Math.max(BORDER + 6, Math.min(tailX, w - BORDER - 7));
            for (int i = 0; i < TAIL; i++) {
                int half = TAIL - i;
                g.setColor(i == 0 ? BG : BG);
                g.fillRect(tx - half, bodyH - BORDER + i, half * 2 + 1, 1);
                g.setColor(OUTER);
                g.fillRect(tx - half - 1, bodyH - BORDER + i, 1, 1);
                g.fillRect(tx + half + 1, bodyH - BORDER + i, 1, 1);
                if (i > 0) {
                    // 尾巴左右的斜邊：右側暗、左側亮
                    g.setColor(FRAME_LO);
                    g.fillRect(tx + half, bodyH - BORDER + i, 1, 1);
                }
            }
            g.setColor(OUTER);
            g.fillRect(tx - 1, bodyH - BORDER + TAIL, 3, 1);
            // 尾巴根部蓋掉框線，讓它和小卡連成一體
            g.setColor(BG);
            g.fillRect(tx - TAIL + 1, bodyH - BORDER, TAIL * 2 - 1, 1);

            int x = BORDER + PAD_X;
            int y = BORDER + PAD_Y;
            for (Object[] row : rows()) {
                String kind = (String) row[0];
                if ("rule".equals(kind)) {
                    g.setColor(RULE);
                    g.fillRect(BORDER + 4, y + 2, w - BORDER * 2 - 8, 1);
                    y += 6;
                    continue;
                }
                Font f = fontFor(kind);
                g.setFont(f);
                FontMetrics m = g.getFontMetrics();
                int tx0 = x;
                if ("name".equals(kind) && icon != null) {
                    int iy = y + (m.getHeight() - icon.getIconHeight()) / 2;
                    icon.paintIcon(this, g, x, iy);
                    tx0 += icon.getIconWidth() + 6;
                }
                Color c;
                switch (kind) {
                    case "name":
                        c = NAME;
                        break;
                    case "intro":
                        c = INTRO;
                        break;
                    case "cleaner":
                        c = CLEANER;
                        break;
                    case "hint":
                        c = card.blocked ? BLOCKED : HINT;
                        break;
                    default:
                        c = META;
                }
                g.setColor(c);
                g.drawString((String) row[1], tx0, y + m.getAscent());
                y += m.getHeight() + LINE_GAP;
            }
        } finally {
            g.dispose();
        }
    }

    /** 切角的像素矩形（四角各切去 corner 像素）。 */
    private static void fillPixelRect(Graphics2D g, int x, int y, int w, int h, int corner) {
        g.fillRect(x + corner, y, w - corner * 2, h);
        g.fillRect(x, y + corner, w, h - corner * 2);
        if (corner >= 2) {
            g.fillRect(x + 1, y + 1, w - 2, h - 2);
        }
    }

    // ---------------------------------------------------------------- 測試

    boolean showingForTests() {
        return isVisible() && card != null;
    }

    AquariumSpeciesGuide.Card cardForTests() {
        return card;
    }

    JComponent anchorForTests() {
        return anchor;
    }

    int tailXForTests() {
        return tailX;
    }

    void fireDelayForTests() {
        delay.stop();
        if (pending != null) {
            showFor(pending);
        }
    }

    Point tailTipForTests() {
        return new Point(getX() + tailX, getY() + getHeight());
    }
}
