package com.example.plugin.peers;

import com.example.ui.CandyTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;
import com.example.ui.UiTheme;

import javax.swing.Icon;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import javax.swing.border.EmptyBorder;

/**
 * 好友表第 0 欄：頭像／在線點、好友名稱（粗體），後面接自訂狀態。
 * 名稱沒有暱稱時就是裝置名稱（#1278）；名稱與狀態過長都以省略號裁切，
 * 滑鼠停在名稱區顯示完整名稱、停在狀態區顯示完整狀態。
 */
final class PeerFriendNameCell extends JPanel {

    static final int ICON_TEXT_GAP = 6;
    /** 名稱與狀態之間的間距。 */
    static final int NAME_STATUS_GAP = 8;
    /** 有狀態時名稱最多佔文字區的比例，留空間給狀態。 */
    static final double NAME_MAX_SHARE = 0.6;
    /** 未選取列的狀態文字：經典灰底是深灰；BBS 深黑底改用亮灰藍，不然幾乎看不見。 */
    static final Color STATUS_MUTED = UiTheme.pick(UiTheme.BBS_MUTED, new Color(0x20, 0x20, 0x20));
    static final Color STATUS_HIGH = Color.WHITE;
    private static final String ELLIPSIS = "…";

    private final EmptyBorder cellBorder = new EmptyBorder(4, 4, 4, 2);

    private Icon icon;
    private String displayId = "";
    private String status = "";
    private String name = "";
    private Font mainFont = UiFonts.chinesePlain(13);
    private Font nameFont = UiFonts.chineseBold(13);
    private int columnWidth;
    private boolean highContrast;

    PeerFriendNameCell() {
        setOpaque(true);
        setBorder(cellBorder);
        setLayout(null);
        setToolTipText(null);
    }

    private boolean offline;

    /** 離線好友的狀態字改灰（選取／滑過時仍用高對比白字）。 */
    void setOffline(boolean offline) {
        this.offline = offline;
    }

    void configure(
            int colWidth,
            String displayId,
            String status,
            boolean self,
            Font mainFont,
            Font boldFont,
            Icon icon,
            boolean highContrast,
            int marqueeOffset) {
        this.columnWidth = Math.max(0, colWidth);
        this.displayId = displayId == null ? "" : displayId;
        this.status = status == null ? "" : status.trim();
        this.mainFont = mainFont != null ? mainFont : UiFonts.chinesePlain(13);
        this.nameFont = boldFont != null ? boldFont : UiFonts.chineseBold(13);
        this.name = displayName(null, this.displayId);
        this.icon = icon;
        this.highContrast = highContrast;
        setToolTipText(null);
    }

    String displayId() {
        return displayId;
    }

    String statusText() {
        return status;
    }

    /** 顯示名稱：有暱稱用暱稱，否則退回裝置名稱（#1278）。 */
    static String displayName(String nickname, String deviceName) {
        String nick = nickname == null ? "" : nickname.trim();
        if (!nick.isEmpty()) {
            return nick;
        }
        return deviceName == null ? "" : deviceName.trim();
    }

    String nameText() {
        return name;
    }

    /** 頭像右側實際畫出的名稱（過長時含省略號）。 */
    String visibleNameText() {
        Layout layout = cellLayout();
        if (name.isEmpty() || layout.nameSlot <= 0) {
            return "";
        }
        return clipToWidth(name, getFontMetrics(nameFont), layout.nameSlot);
    }

    int nameStartX() {
        return cellLayout().nameStart;
    }

    boolean needsStatusMarquee() {
        return false;
    }

    Icon avatarIcon() {
        return icon;
    }

    /** 頭像右側實際畫出的狀態（過長時含省略號）。沒有狀態時為空字串。 */
    String visibleStatusText() {
        if (status.isEmpty()) {
            return "";
        }
        Layout layout = cellLayout();
        if (layout.statusSlot <= 0) {
            return "";
        }
        return clipToWidth(status, getFontMetrics(statusFont()), layout.statusSlot);
    }

    int avatarEndX() {
        return cellLayout().nameStart;
    }

    int statusStartX() {
        return cellLayout().statusStart;
    }

    /**
     * 依儲存格內 x 座標回傳 tooltip：頭貼與名稱區是完整名稱，狀態區是完整狀態。
     */
    String tooltipForX(int x) {
        Layout layout = cellLayout();
        if (x < layout.nameStart + layout.nameSlot + NAME_STATUS_GAP / 2) {
            return name.isEmpty() ? null : name;
        }
        if (!status.isEmpty() && x >= layout.statusStart - NAME_STATUS_GAP / 2) {
            return status;
        }
        return null;
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        if (event == null) {
            return null;
        }
        return tooltipForX(event.getX());
    }

    @Override
    public String getToolTipText() {
        return null;
    }

    int measureContentWidth() {
        Insets in = cellBorder.getBorderInsets(this);
        int iconPart = icon == null ? 0 : icon.getIconWidth() + ICON_TEXT_GAP;
        int total = in.left + in.right + iconPart;
        if (!name.isEmpty()) {
            total += getFontMetrics(nameFont).stringWidth(name);
        }
        if (!status.isEmpty()) {
            total += (name.isEmpty() ? 0 : NAME_STATUS_GAP) + getFontMetrics(statusFont()).stringWidth(status);
        }
        return total;
    }

    @Override
    public Dimension getPreferredSize() {
        Insets in = cellBorder.getBorderInsets(this);
        int w = measureContentWidth();
        if (columnWidth > 0) {
            w = Math.min(w, columnWidth);
        }
        int rowH = Math.max(18, icon == null ? 18 : icon.getIconHeight()) + in.top + in.bottom;
        return new Dimension(Math.max(1, w), rowH);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Layout layout = cellLayout();
            Insets in = cellBorder.getBorderInsets(this);
            int innerH = Math.max(0, cellHeight() - in.top - in.bottom);
            if (icon != null) {
                int iconY = in.top + (innerH - icon.getIconHeight()) / 2;
                icon.paintIcon(this, g, in.left, iconY);
            }
            if (!name.isEmpty() && layout.nameSlot > 0) {
                g.setFont(nameFont);
                g.setColor(highContrast ? STATUS_HIGH : (offline ? PeerPanelFactory.PEER_OFFLINE_INK : CandyTheme.INK));
                String visibleName = clipToWidth(name, g.getFontMetrics(), layout.nameSlot);
                if (!visibleName.isEmpty()) {
                    g.drawString(visibleName, layout.nameStart, layout.baseline);
                }
            }
            if (status.isEmpty() || layout.statusSlot <= 0) {
                return;
            }
            Font statusFont = statusFont();
            g.setFont(statusFont);
            FontMetrics statusFm = g.getFontMetrics();
            g.setColor(highContrast ? STATUS_HIGH : (offline ? PeerPanelFactory.PEER_OFFLINE_INK : STATUS_MUTED));
            String visibleStatus = clipToWidth(status, statusFm, layout.statusSlot);
            if (!visibleStatus.isEmpty()) {
                g.drawString(visibleStatus, layout.statusStart, layout.baseline);
            }
        } finally {
            g.dispose();
        }
    }

    private Font statusFont() {
        return mainFont;
    }

    private int cellWidth() {
        if (columnWidth > 0) {
            return columnWidth;
        }
        return Math.max(0, getWidth());
    }

    private int cellHeight() {
        return getHeight() > 0 ? getHeight() : getPreferredSize().height;
    }

    private Layout cellLayout() {
        Insets in = cellBorder.getBorderInsets(this);
        int width = cellWidth();
        int height = cellHeight();
        int innerH = Math.max(0, height - in.top - in.bottom);
        int right = Math.max(in.left, width - in.right);
        int nameStart = in.left;
        if (icon != null) {
            nameStart = in.left + icon.getIconWidth() + ICON_TEXT_GAP;
        }
        int textSlot = Math.max(0, right - nameStart);
        int nameSlot = 0;
        if (!name.isEmpty()) {
            int nameW = getFontMetrics(nameFont).stringWidth(name);
            if (status.isEmpty()) {
                nameSlot = Math.min(nameW, textSlot);
            } else {
                int statusW = getFontMetrics(statusFont()).stringWidth(status);
                int share = (int) Math.floor(textSlot * NAME_MAX_SHARE);
                int room = Math.max(share, textSlot - NAME_STATUS_GAP - statusW);
                nameSlot = Math.max(0, Math.min(nameW, room));
            }
        }
        int statusStart = name.isEmpty() ? nameStart : nameStart + nameSlot + NAME_STATUS_GAP;
        FontMetrics fm = getFontMetrics(statusFont());
        int baseline = in.top + (innerH + fm.getAscent() - fm.getDescent()) / 2;
        int statusSlot = status.isEmpty() ? 0 : Math.max(0, right - statusStart);
        return new Layout(nameStart, nameSlot, statusStart, statusSlot, right, baseline);
    }

    static String clipToWidth(String text, FontMetrics fm, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) {
            return "";
        }
        if (fm.stringWidth(text) <= maxWidth) {
            return text;
        }
        int ellipsisW = fm.stringWidth(ELLIPSIS);
        if (ellipsisW > maxWidth) {
            return "";
        }
        int end = text.length();
        while (end > 0) {
            end = text.offsetByCodePoints(end, -1);
            String clipped = text.substring(0, end) + ELLIPSIS;
            if (fm.stringWidth(clipped) <= maxWidth) {
                return clipped;
            }
        }
        return ELLIPSIS;
    }

    private static final class Layout {
        final int nameStart;
        final int nameSlot;
        final int statusStart;
        final int statusSlot;
        final int right;
        final int baseline;

        Layout(int nameStart, int nameSlot, int statusStart, int statusSlot, int right, int baseline) {
            this.nameStart = nameStart;
            this.nameSlot = nameSlot;
            this.statusStart = statusStart;
            this.statusSlot = statusSlot;
            this.right = right;
            this.baseline = baseline;
        }
    }
}
