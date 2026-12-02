package com.example.ui;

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
 * 好友表第 0 欄：頭像、名稱與自訂狀態同一行。
 * 狀態過長時以省略號裁切；完整文字改由滑鼠停留在狀態區顯示。
 * 頭貼（或名稱左側）的 tooltip 只顯示裝置 ID。
 */
final class PeerFriendNameCell extends JPanel {

    static final int STATUS_GAP = 8;
    static final int ICON_TEXT_GAP = 4;
    static final Color STATUS_MUTED = new Color(0x64, 0x64, 0x64);
    static final Color STATUS_HIGH = new Color(0xE8, 0xE8, 0xF0);
    private static final String ELLIPSIS = "…";

    private final EmptyBorder cellBorder = new EmptyBorder(4, 4, 4, 2);

    private Icon icon;
    private String displayId = "";
    private String status = "";
    private boolean self;
    private boolean highContrast;
    private Font mainFont = UiFonts.chinesePlain(13);
    private Font boldFont = UiFonts.chineseBold(13);
    private int columnWidth;

    PeerFriendNameCell() {
        setOpaque(true);
        setBorder(cellBorder);
        setLayout(null);
        setToolTipText(null);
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
        this.self = self;
        this.mainFont = mainFont != null ? mainFont : UiFonts.chinesePlain(13);
        this.boldFont = boldFont != null ? boldFont : UiFonts.chineseBold(13);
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

    boolean needsStatusMarquee() {
        return false;
    }

    Icon avatarIcon() {
        return icon;
    }

    /** 名稱右側狀態實際畫出的字（過長時含省略號）。 */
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
     * 依儲存格內 x 座標回傳 tooltip：頭貼區只有裝置 ID，狀態區是完整狀態。
     */
    String tooltipForX(int x) {
        Layout layout = cellLayout();
        if (x < layout.nameStart) {
            return displayId.isEmpty() ? null : displayId;
        }
        if (!status.isEmpty() && x >= layout.statusStart) {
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
        FontMetrics nameFm = getFontMetrics(nameFont());
        int total = in.left + in.right + iconPart + nameFm.stringWidth(displayId);
        if (!status.isEmpty()) {
            FontMetrics statusFm = getFontMetrics(statusFont());
            total += STATUS_GAP + statusFm.stringWidth(status);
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
            Font nameFont = nameFont();
            g.setFont(nameFont);
            FontMetrics nameFm = g.getFontMetrics();
            g.setColor(highContrast ? Color.WHITE : Color.BLACK);
            int nameSlot = Math.max(0, layout.right - layout.nameStart);
            String visibleName = clipToWidth(displayId, nameFm, nameSlot);
            if (!visibleName.isEmpty()) {
                g.drawString(visibleName, layout.nameStart, layout.baseline);
            }
            if (status.isEmpty() || layout.statusSlot <= 0) {
                return;
            }
            Font statusFont = statusFont();
            g.setFont(statusFont);
            FontMetrics statusFm = g.getFontMetrics();
            g.setColor(highContrast ? STATUS_HIGH : STATUS_MUTED);
            String visibleStatus = clipToWidth(status, statusFm, layout.statusSlot);
            if (!visibleStatus.isEmpty()) {
                g.drawString(visibleStatus, layout.statusStart, layout.baseline);
            }
        } finally {
            g.dispose();
        }
    }

    private Font nameFont() {
        return self ? boldFont : mainFont;
    }

    private Font statusFont() {
        int size = Math.max(10, mainFont.getSize() - 1);
        return UiFonts.chinesePlain(size);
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
        FontMetrics nameFm = getFontMetrics(nameFont());
        int nameW = nameFm.stringWidth(displayId);
        int nameEnd = nameStart + nameW;
        int baseline = in.top + (innerH + nameFm.getAscent() - nameFm.getDescent()) / 2;
        if (status.isEmpty()) {
            return new Layout(nameStart, nameEnd, nameEnd, 0, right, baseline);
        }
        int statusStart = nameEnd + STATUS_GAP;
        int statusSlot = Math.max(0, right - statusStart);
        return new Layout(nameStart, nameEnd, statusStart, statusSlot, right, baseline);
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
        final int nameEnd;
        final int statusStart;
        final int statusSlot;
        final int right;
        final int baseline;

        Layout(int nameStart, int nameEnd, int statusStart, int statusSlot, int right, int baseline) {
            this.nameStart = nameStart;
            this.nameEnd = nameEnd;
            this.statusStart = statusStart;
            this.statusSlot = statusSlot;
            this.right = right;
            this.baseline = baseline;
        }
    }
}
