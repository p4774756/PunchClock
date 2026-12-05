package com.example.plugin.peers;

import com.example.ui.CandyButton;
import com.example.ui.NightTheme;
import com.example.ui.UiFonts;


import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.function.Consumer;

/**
 * #1334 聊天收到的圖片：在上面用筆刷、圓圈、箭頭、文字標幾筆，再傳回去給對方。
 * 只在使用者主動點「標註」時才開；不彈窗、不搶焦點、不出聲。座標用原圖像素（見 {@link ImageAnnotation}）。
 */
public final class ImageAnnotationDialog extends JDialog {

    private static final int MAX_VIEW_W = 760;
    private static final int MAX_VIEW_H = 520;

    private final BufferedImage original;
    private final ImageAnnotation annotation = new ImageAnnotation();
    private final Canvas canvas;
    private ImageAnnotation.Tool tool = ImageAnnotation.Tool.BRUSH;
    private int colorIndex;
    private int widthIndex = 1;
    private JButton sendButton;
    private volatile boolean sending;
    private String result;

    private ImageAnnotationDialog(Window owner, BufferedImage original) {
        super(owner, "標註圖片", ModalityType.APPLICATION_MODAL);
        this.original = original;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        java.awt.Font plain = UiFonts.chinesePlain(13);
        java.awt.Font bold = UiFonts.chineseBold(13);
        setLayout(new BorderLayout());
        canvas = new Canvas();
        JPanel wrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 8));
        wrap.setOpaque(false);
        wrap.setBorder(new EmptyBorder(6, 10, 0, 10));
        wrap.add(canvas);
        add(wrap, BorderLayout.CENTER);

        JPanel south = new JPanel();
        south.setLayout(new javax.swing.BoxLayout(south, javax.swing.BoxLayout.Y_AXIS));
        south.setOpaque(false);
        south.setBorder(new EmptyBorder(6, 10, 10, 10));
        JPanel tools = buildTools(plain);
        JPanel sendRow = buildSendRow(plain, bold);
        tools.setAlignmentX(Component.LEFT_ALIGNMENT);
        sendRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        south.add(tools);
        south.add(sendRow);
        add(south, BorderLayout.SOUTH);
        refreshSend();
        pack();
        setResizable(false);
        NightTheme.apply(getContentPane());
        setLocationRelativeTo(owner);
    }

    private JPanel buildTools(java.awt.Font plain) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        row.setOpaque(false);
        JButton[] toolBtns = new JButton[4];
        String[] names = {"筆刷", "圓圈", "箭頭", "文字"};
        ImageAnnotation.Tool[] tools = ImageAnnotation.Tool.values();
        for (int i = 0; i < tools.length; i++) {
            final int idx = i;
            JButton b = button(names[i], plain);
            b.addActionListener(e -> {
                tool = tools[idx];
                mark(toolBtns, idx);
                canvas.setCursor(Cursor.getPredefinedCursor(tool == ImageAnnotation.Tool.TEXT
                        ? Cursor.TEXT_CURSOR : Cursor.CROSSHAIR_CURSOR));
            });
            toolBtns[i] = b;
            row.add(b);
        }
        mark(toolBtns, 0);
        row.add(new JLabel(" "));
        JButton[] colorBtns = new JButton[ImageAnnotation.PALETTE.length];
        for (int i = 0; i < colorBtns.length; i++) {
            final int idx = i;
            JButton b = swatch(ImageAnnotation.PALETTE[i]);
            b.setToolTipText(ImageAnnotation.PALETTE_NAMES[i]);
            b.addActionListener(e -> {
                colorIndex = idx;
                mark(colorBtns, idx);
            });
            colorBtns[i] = b;
            row.add(b);
        }
        mark(colorBtns, 0);
        row.add(new JLabel(" "));
        JButton[] widthBtns = new JButton[ImageAnnotation.WIDTH_NAMES.length];
        for (int i = 0; i < widthBtns.length; i++) {
            final int idx = i;
            JButton b = button(ImageAnnotation.WIDTH_NAMES[i], plain);
            b.addActionListener(e -> {
                widthIndex = idx;
                mark(widthBtns, idx);
            });
            widthBtns[i] = b;
            row.add(b);
        }
        mark(widthBtns, widthIndex);
        row.add(new JLabel(" "));
        JButton undo = button("復原", plain);
        undo.addActionListener(e -> {
            annotation.undo();
            canvas.repaint();
            refreshSend();
        });
        JButton clear = button("清空", plain);
        clear.addActionListener(e -> {
            annotation.clear();
            canvas.repaint();
            refreshSend();
        });
        row.add(undo);
        row.add(clear);
        return row;
    }

    private JPanel buildSendRow(java.awt.Font plain, java.awt.Font bold) {
        JPanel row = new JPanel(new BorderLayout(8, 6));
        row.setOpaque(false);
        JLabel hint = new JLabel("標好後按「送出」，會連同標註的圖一起回給對方");
        hint.setFont(plain.deriveFont(11f));
        hint.setForeground(NightTheme.MUTED);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        CandyButton cancel = new CandyButton("取消", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        cancel.setFont(plain);
        cancel.addActionListener(e -> dispose());
        sendButton = new CandyButton("送出", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        sendButton.setFont(bold);
        sendButton.addActionListener(e -> encodeAndClose());
        buttons.add(cancel);
        buttons.add(sendButton);
        row.add(hint, BorderLayout.CENTER);
        row.add(buttons, BorderLayout.EAST);
        return row;
    }

    private void encodeAndClose() {
        if (sending || annotation.isEmpty()) {
            return;
        }
        sending = true;
        sendButton.setEnabled(false);
        BufferedImage merged = annotation.render(original);
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return PeerImage.encode(merged);
            }

            @Override
            protected void done() {
                sending = false;
                try {
                    result = get();
                    dispose();
                } catch (Exception ex) {
                    refreshSend();
                    String msg = ex.getCause() instanceof IOException
                            ? ex.getCause().getMessage() : "圖片編碼失敗";
                    UiFonts.showWarning(ImageAnnotationDialog.this, msg, "標註圖片");
                }
            }
        }.execute();
    }

    private void refreshSend() {
        if (sendButton != null) {
            sendButton.setEnabled(!annotation.isEmpty() && !sending);
        }
    }

    private static JButton button(String text, java.awt.Font font) {
        CandyButton b = new CandyButton(text, CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        b.setFont(font);
        return b;
    }

    private static JButton swatch(Color color) {
        JButton b = new JButton() {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.setColor(color);
                    g.fillRect(4, 4, getWidth() - 8, getHeight() - 8);
                    if (Boolean.TRUE.equals(getClientProperty("anno.selected"))) {
                        g.setColor(Color.WHITE);
                        g.setStroke(new BasicStroke(2f));
                        g.drawRect(1, 1, getWidth() - 3, getHeight() - 3);
                    }
                } finally {
                    g.dispose();
                }
            }
        };
        Dimension d = new Dimension(26, 22);
        b.setPreferredSize(d);
        b.setMinimumSize(d);
        b.setMaximumSize(d);
        b.setBorder(BorderFactory.createEmptyBorder());
        b.setFocusPainted(false);
        b.setContentAreaFilled(false);
        return b;
    }

    private static void mark(JButton[] buttons, int selected) {
        for (int i = 0; i < buttons.length; i++) {
            buttons[i].putClientProperty("anno.selected", i == selected);
            if (!(buttons[i] instanceof CandyButton)) {
                buttons[i].repaint();
            } else {
                buttons[i].setFont(buttons[i].getFont().deriveFont(i == selected ? java.awt.Font.BOLD : java.awt.Font.PLAIN));
            }
        }
    }

    /** 圖片顯示區：縮放到放得下，滑鼠座標換算回原圖像素。 */
    private final class Canvas extends JPanel {
        private final double scale;
        private ImageAnnotation.Item active;

        Canvas() {
            double sx = (double) MAX_VIEW_W / original.getWidth();
            double sy = (double) MAX_VIEW_H / original.getHeight();
            scale = Math.min(1.0, Math.min(sx, sy));
            setPreferredSize(new Dimension(Math.max(120, (int) Math.round(original.getWidth() * scale)),
                    Math.max(80, (int) Math.round(original.getHeight() * scale))));
            setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) {
                        return;
                    }
                    double x = e.getX() / scale;
                    double y = e.getY() / scale;
                    if (tool == ImageAnnotation.Tool.TEXT) {
                        askText(x, y);
                        return;
                    }
                    active = annotation.begin(tool, colorIndex, widthIndex, x, y);
                    repaint();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (active == null) {
                        return;
                    }
                    annotation.drag(active, clamp(e.getX() / scale, original.getWidth()),
                            clamp(e.getY() / scale, original.getHeight()));
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (active == null) {
                        return;
                    }
                    annotation.finish(active);
                    active = null;
                    repaint();
                    refreshSend();
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
        }

        private double clamp(double v, int max) {
            return Math.max(0, Math.min(max, v));
        }

        private void askText(double x, double y) {
            Object input = JOptionPane.showInputDialog(ImageAnnotationDialog.this,
                    "輸入要標在圖上的字（最多 " + ImageAnnotation.MAX_TEXT_CHARS + " 字）",
                    "標註文字", JOptionPane.PLAIN_MESSAGE, null, null, "");
            if (input != null) {
                annotation.addText(String.valueOf(input), colorIndex, widthIndex, x, y);
                repaint();
                refreshSend();
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setColor(Color.DARK_GRAY);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.scale(scale, scale);
                g.drawImage(original, 0, 0, null);
                annotation.paint(g, original.getWidth(), original.getHeight());
            } finally {
                g.dispose();
            }
        }
    }

    /** 阻塞到使用者送出或取消；送出時 onSend 在對話框關閉後於 EDT 呼叫（參數是編好碼的圖）。 */
    public static void showModal(Component owner, BufferedImage image, Consumer<String> onSend) {
        if (image == null) {
            return;
        }
        Window w = owner instanceof Window ? (Window) owner : SwingUtilities.getWindowAncestor(owner);
        ImageAnnotationDialog dialog = new ImageAnnotationDialog(w, image);
        dialog.setVisible(true);
        if (dialog.result != null && onSend != null) {
            onSend.accept(dialog.result);
        }
    }
}
