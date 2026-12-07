package com.example.plugin.formatter;

import javax.swing.JTextArea;
import javax.swing.text.BadLocationException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.util.List;

/**
 * 會把隱藏字元疊畫在文字上的 {@link JTextArea}（#1456）。
 * 只在 paintComponent 後面多畫標記，不改 Document：複製、選取、格式化拿到的都是原始文字。
 * 為了不拖慢大段文字，只掃描畫面看得到的那幾行。
 */
final class InvisibleTextArea extends JTextArea {

    private static final Color MARK_INK = new Color(0x5A, 0x6E, 0xB4);
    private static final Color CR_INK = new Color(0xB0, 0x40, 0x40);
    private static final Color DOT_INK = new Color(0x9A, 0xA4, 0xC4);
    private static final Color TRAILING_FILL = new Color(255, 170, 0, 110);
    private static final Color FULLWIDTH_FILL = new Color(60, 120, 255, 95);
    private static final Color NBSP_FILL = new Color(255, 80, 50, 105);
    private static final Color ZERO_WIDTH_FILL = new Color(200, 0, 200, 190);
    private static final Color OTHER_FILL = new Color(0, 170, 150, 105);

    private InvisibleChars.Options options = new InvisibleChars.Options();

    InvisibleChars.Options options() {
        return options;
    }

    void setOptions(InvisibleChars.Options next) {
        InvisibleChars.Options value = next == null ? new InvisibleChars.Options() : next;
        if (!value.equals(options)) {
            options = value;
            repaint();
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (!options.any()) {
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            paintMarks(g2);
        } catch (BadLocationException | RuntimeException ignored) {
            // 標記只是輔助，畫不出來就不畫，不影響文字
        } finally {
            g2.dispose();
        }
    }

    private void paintMarks(Graphics2D g) throws BadLocationException {
        int length = getDocument().getLength();
        if (length == 0) {
            return;
        }
        Rectangle clip = g.getClipBounds() == null ? new Rectangle(0, 0, getWidth(), getHeight()) : g.getClipBounds();
        int from = Math.max(0, viewToModel2D(new Point(0, Math.max(0, clip.y))));
        int to = Math.min(length, viewToModel2D(new Point(getWidth(), clip.y + clip.height)) + 1);
        // 對齊整行：往前找到行首、往後找到行尾，行尾空白的判斷才正確
        from = getLineStartOffset(getLineOfOffset(from));
        int lastLine = getLineOfOffset(Math.min(length, Math.max(from, to)));
        to = Math.min(length, getLineEndOffset(lastLine));
        String slice = getDocument().getText(from, to - from);
        List<InvisibleChars.Mark> marks = InvisibleChars.marks(slice, options);
        if (marks.isEmpty()) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        FontMetrics fm = g.getFontMetrics(getFont());
        int spaceWidth = Math.max(4, fm.charWidth(' '));
        for (InvisibleChars.Mark m : marks) {
            int offset = from + m.start;
            Rectangle2D r = modelToView2D(offset);
            if (r == null) {
                continue;
            }
            double x = r.getX();
            double y = r.getY();
            double h = r.getHeight();
            double w = cellWidth(offset, r, spaceWidth);
            switch (m.kind) {
                case LF:
                    drawReturn(g, x, y, h, MARK_INK, false);
                    break;
                case CRLF:
                    drawReturn(g, x, y, h, CR_INK, true);
                    break;
                case CR:
                    drawCr(g, x, y, h);
                    break;
                case TAB:
                    drawTab(g, x, y, w, h);
                    break;
                case SPACE:
                    drawDot(g, x, y, w, h);
                    break;
                case TRAILING_SPACE:
                    g.setColor(TRAILING_FILL);
                    g.fill(new Rectangle2D.Double(x, y, w, h));
                    drawDot(g, x, y, w, h);
                    break;
                case SPECIAL:
                    drawSpecial(g, m.special, x, y, w, h);
                    break;
                default:
                    break;
            }
        }
    }

    /** 這個字元佔的寬度：取到下一個位置的 x；換行、零寬或在別一行時退回空白寬度。 */
    private double cellWidth(int offset, Rectangle2D start, int fallback) {
        try {
            Rectangle2D next = modelToView2D(offset + 1);
            if (next != null && Math.abs(next.getY() - start.getY()) < 1 && next.getX() > start.getX()) {
                return next.getX() - start.getX();
            }
        } catch (BadLocationException ignored) {
            // 用預設寬度
        }
        return fallback;
    }

    private static void drawDot(Graphics2D g, double x, double y, double w, double h) {
        g.setColor(DOT_INK);
        double d = 2.4;
        g.fill(new java.awt.geom.Ellipse2D.Double(x + w / 2 - d / 2, y + h / 2 - d / 2 + 1, d, d));
    }

    private static void drawTab(Graphics2D g, double x, double y, double w, double h) {
        g.setColor(MARK_INK);
        g.setStroke(new BasicStroke(1.2f));
        double cy = y + h / 2 + 1;
        double x1 = x + 1;
        double x2 = x + Math.max(8, w) - 2;
        g.draw(new java.awt.geom.Line2D.Double(x1, cy, x2, cy));
        g.draw(new java.awt.geom.Line2D.Double(x2 - 3, cy - 3, x2, cy));
        g.draw(new java.awt.geom.Line2D.Double(x2 - 3, cy + 3, x2, cy));
    }

    /** ↵：先往下再往左的小勾箭頭，不依賴字型有沒有這個符號。 */
    private static void drawReturn(Graphics2D g, double x, double y, double h, Color ink, boolean withCr) {
        g.setColor(ink);
        g.setStroke(new BasicStroke(1.2f));
        double cx = x + 1;
        if (withCr) {
            Font f = g.getFont().deriveFont(Font.BOLD, Math.max(8f, g.getFont().getSize2D() - 4f));
            g.setFont(f);
            FontMetrics fm = g.getFontMetrics();
            g.drawString("CR", (float) cx, (float) (y + (h + fm.getAscent() - fm.getDescent()) / 2));
            cx += fm.stringWidth("CR") + 2;
        }
        double top = y + h * 0.28;
        double mid = y + h * 0.66;
        g.draw(new java.awt.geom.Line2D.Double(cx + 7, top, cx + 7, mid));
        g.draw(new java.awt.geom.Line2D.Double(cx + 7, mid, cx + 1, mid));
        g.draw(new java.awt.geom.Line2D.Double(cx + 4, mid - 3, cx + 1, mid));
        g.draw(new java.awt.geom.Line2D.Double(cx + 4, mid + 3, cx + 1, mid));
    }

    private static void drawCr(Graphics2D g, double x, double y, double h) {
        g.setColor(CR_INK);
        Font f = g.getFont().deriveFont(Font.BOLD, Math.max(8f, g.getFont().getSize2D() - 4f));
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        g.drawString("CR", (float) (x + 1), (float) (y + (h + fm.getAscent() - fm.getDescent()) / 2));
    }

    private static void drawSpecial(Graphics2D g, InvisibleChars.Special kind, double x, double y, double w, double h) {
        switch (kind) {
            case FULLWIDTH:
                g.setColor(FULLWIDTH_FILL);
                g.fill(new Rectangle2D.Double(x, y, w, h));
                break;
            case NBSP:
                g.setColor(NBSP_FILL);
                g.fill(new Rectangle2D.Double(x, y, w, h));
                break;
            case ZERO_WIDTH:
                // 零寬字元本身沒有寬度：畫一條醒目的細直條
                g.setColor(ZERO_WIDTH_FILL);
                g.fill(new Rectangle2D.Double(x - 1, y, 3, h));
                break;
            default:
                g.setColor(OTHER_FILL);
                g.fill(new Rectangle2D.Double(x, y, Math.max(w, 3), h));
                break;
        }
    }
}
