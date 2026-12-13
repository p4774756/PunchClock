package com.example.ui;

import com.example.plugin.ui.WrapLayout;

import com.example.service.HomeIllustrationLibrary;

import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * 「設定 → 外觀 → 首頁插圖」（#1368）：列出伺服器圖庫的插圖，勾選就下載、取消就刪掉本機那張。
 * 首頁只顯示勾選（已下載）的插圖（按「換圖」才換，#1621）；一張都不勾就是乾淨的純色背景。
 *
 * <p>只負責畫面；下載與刪除由 {@code onToggle} 交給呼叫端在背景做。程式端用 {@link #showEntries}
 * 同步狀態不會觸發回呼。
 */
public final class HomeIllustrationGalleryPanel extends JPanel {

    static final int THUMB_W = 120;
    static final int THUMB_H = 72;

    private final Font mainFont;
    private final JPanel grid = new JPanel(new WrapLayout(FlowLayout.LEFT, 8, 8));
    private final JLabel status = new JLabel(" ");
    private final JButton refreshButton;
    private final Map<String, JCheckBox> boxes = new LinkedHashMap<>();
    private final Map<String, JLabel> thumbs = new LinkedHashMap<>();
    private BiConsumer<HomeIllustrationLibrary.Entry, Boolean> onToggle = (e, on) -> { };
    private Runnable onRefresh = () -> { };
    private boolean syncing;

    public HomeIllustrationGalleryPanel(Font mainFont, Font boldFont) {
        super(new BorderLayout(0, 6));
        this.mainFont = mainFont;
        setOpaque(false);
        setAlignmentX(LEFT_ALIGNMENT);

        CompactShellPanels.WrappingLabel hint = new CompactShellPanels.WrappingLabel(
                "勾選要下載的插圖，首頁會顯示已下載的那些，按「換圖」換下一張；取消勾選會刪掉本機那張。").trackWidth();
        hint.setFont(mainFont);
        hint.setForeground(NightTheme.MUTED);

        refreshButton = new CandyButton("重新整理", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        refreshButton.setFont(UiFonts.chinesePlain(12));
        refreshButton.setToolTipText("重新讀取伺服器圖庫");
        refreshButton.addActionListener(e -> onRefresh.run());
        status.setFont(UiFonts.chinesePlain(12));
        status.setForeground(NightTheme.MUTED);

        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setOpaque(false);
        top.add(hint, BorderLayout.CENTER);
        top.add(refreshButton, BorderLayout.EAST);

        grid.setOpaque(false);
        add(top, BorderLayout.NORTH);
        add(grid, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        setStatus("尚未讀取圖庫");
    }

    public void setOnToggle(BiConsumer<HomeIllustrationLibrary.Entry, Boolean> handler) {
        onToggle = handler == null ? (e, on) -> { } : handler;
    }

    public void setOnRefresh(Runnable handler) {
        onRefresh = handler == null ? () -> { } : handler;
    }

    public void setStatus(String text) {
        status.setText(text == null || text.isBlank() ? " " : text);
    }

    public void setBusy(boolean busy) {
        refreshButton.setEnabled(!busy);
        for (JCheckBox box : boxes.values()) {
            box.setEnabled(!busy);
        }
    }

    /** 重畫清單：伺服器清單加上「本機有、伺服器已經沒有」的那幾張（仍可取消勾選刪掉）。 */
    public void showEntries(List<HomeIllustrationLibrary.Entry> entries, Set<String> downloaded) {
        syncing = true;
        try {
            grid.removeAll();
            boxes.clear();
            thumbs.clear();
            for (HomeIllustrationLibrary.Entry entry : entries) {
                grid.add(card(entry, downloaded.contains(entry.id)));
            }
            if (entries.isEmpty()) {
                JLabel empty = new JLabel("圖庫目前是空的");
                empty.setFont(mainFont);
                empty.setForeground(NightTheme.MUTED);
                grid.add(empty);
            }
        } finally {
            syncing = false;
        }
        grid.revalidate();
        grid.repaint();
    }

    public void setThumbnail(String id, BufferedImage image) {
        JLabel label = thumbs.get(id);
        if (label == null || image == null) {
            return;
        }
        label.setText(null);
        label.setIcon(new ImageIcon(cover(image, THUMB_W, THUMB_H)));
    }

    public void setChecked(String id, boolean checked) {
        JCheckBox box = boxes.get(id);
        if (box == null) {
            return;
        }
        syncing = true;
        try {
            box.setSelected(checked);
        } finally {
            syncing = false;
        }
    }

    boolean isCheckedForTests(String id) {
        JCheckBox box = boxes.get(id);
        return box != null && box.isSelected();
    }

    JCheckBox checkBoxForTests(String id) {
        return boxes.get(id);
    }

    private JPanel card(HomeIllustrationLibrary.Entry entry, boolean checked) {
        JPanel card = new JPanel(new BorderLayout(0, 4));
        card.setOpaque(true);
        // v4.4.51：卡片跟著主題配色；BBS 深黑下勾選框文字是亮字，淺灰底會看不見。
        card.setBackground(cardBackground());
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(cardBorder()),
                BorderFactory.createEmptyBorder(4, 4, 4, 4)));

        JLabel thumb = new JLabel("…", SwingConstants.CENTER);
        thumb.setFont(UiFonts.chinesePlain(11));
        thumb.setForeground(NightTheme.MUTED);
        thumb.setPreferredSize(new Dimension(THUMB_W, THUMB_H));
        thumb.setOpaque(true);
        thumb.setBackground(thumbBackground());
        thumbs.put(entry.id, thumb);

        JCheckBox box = new CandyCheckBox(shortTitle(entry.title), checked);
        box.setFont(UiFonts.chinesePlain(12));
        box.setOpaque(false);
        box.setToolTipText(entry.title + (entry.size > 0 ? "（" + formatBytes(entry.size) + "）" : ""));
        box.getAccessibleContext().setAccessibleName("下載首頁插圖 " + entry.title);
        box.addActionListener(e -> {
            if (!syncing) {
                onToggle.accept(entry, box.isSelected());
            }
        });
        boxes.put(entry.id, box);

        card.add(thumb, BorderLayout.CENTER);
        card.add(box, BorderLayout.SOUTH);
        Dimension pref = card.getPreferredSize();
        card.setPreferredSize(new Dimension(THUMB_W + 10, pref.height));
        return card;
    }

    /** 插圖卡片底色（BBS 深黑：深灰黑；經典灰底：原本的淺灰）。 */
    public static Color cardBackground(boolean bbs) {
        return bbs ? UiTheme.BBS_SURFACE : new Color(236, 236, 236);
    }

    public static Color cardBackground() {
        return cardBackground(UiTheme.bbs());
    }

    /** 插圖卡片細邊框。 */
    public static Color cardBorder(boolean bbs) {
        return bbs ? UiTheme.BBS_EDGE : new Color(176, 176, 176);
    }

    public static Color cardBorder() {
        return cardBorder(UiTheme.bbs());
    }

    /** 縮圖還沒載入時的底色。 */
    public static Color thumbBackground(boolean bbs) {
        return bbs ? UiTheme.BBS_FIELD : new Color(208, 208, 208);
    }

    public static Color thumbBackground() {
        return thumbBackground(UiTheme.bbs());
    }

    /** 卡片上勾選框名稱的文字色（CandyCheckBox 畫的是主題文字色）。 */
    public static Color cardTextColor(boolean bbs) {
        return bbs ? UiTheme.BBS_TEXT : Color.BLACK;
    }

    static String shortTitle(String title) {
        String t = title == null ? "" : title.trim();
        return t.length() <= 9 ? t : t.substring(0, 8) + "…";
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return Math.round(bytes / 1024.0) + " KB";
        }
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }

    static BufferedImage cover(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double scale = Math.max(w / (double) src.getWidth(), h / (double) src.getHeight());
            int dw = (int) Math.ceil(src.getWidth() * scale);
            int dh = (int) Math.ceil(src.getHeight() * scale);
            g.drawImage(src, (w - dw) / 2, Math.min(0, (h - dh) / 3), dw, dh, null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
