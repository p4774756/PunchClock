package com.example.ui;

import com.example.PeerGraffiti;
import com.example.service.PeerImage;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.function.BiConsumer;

/** 好友聊天 Win98 迷你塗鴉畫板。 */
public final class PeerGraffitiDialog extends JDialog {

    public static final class SendPayload {
        public final PeerGraffiti.Mode mode;
        public final String imageEncoded;

        SendPayload(PeerGraffiti.Mode mode, String imageEncoded) {
            this.mode = mode;
            this.imageEncoded = imageEncoded;
        }
    }

    private final PeerGraffitiBoard board;
    private JButton sendButton;
    private JRadioButton directMode;
    private JRadioButton cardMode;
    private volatile boolean sending;

    private PeerGraffitiDialog(Frame owner) {
        super(owner, "塗鴉畫板", true);
        java.awt.Font plain = UiFonts.chinesePlain(13);
        java.awt.Font bold = UiFonts.chineseBold(13);
        setLayout(new BorderLayout(0, 0));
        // 只留原生的一條標題列（舊的自繪藍條會變成雙層標題）

        board = new PeerGraffitiBoard();
        attachSendRefreshOnInk(board, this::refreshSendEnabled);
        // 經典小畫家：左側直排工具列、中間滿版純白畫布、底部精簡列
        JPanel canvasWrap = new JPanel(new BorderLayout());
        canvasWrap.setBorder(new EmptyBorder(8, 8, 4, 10));
        canvasWrap.setOpaque(false);
        canvasWrap.add(board, BorderLayout.CENTER);
        add(canvasWrap, BorderLayout.CENTER);

        JPanel palette = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        add(buildToolColumn(plain, palette), BorderLayout.WEST);

        JPanel bottom = buildBottomRow(plain, bold, palette);
        bottom.setBorder(new EmptyBorder(4, 10, 10, 12));
        add(bottom, BorderLayout.SOUTH);

        refreshSendEnabled();
        setMinimumSize(new Dimension(520, 400));
        pack();
        setResizable(true);
        NightTheme.apply(getContentPane());
        // NightTheme 會把畫布刷成主題底色，這裡還原成純白
        board.setBackground(Color.WHITE);
        setLocationRelativeTo(owner);
    }

    /** 左側直排工具：畫筆／橡皮擦／復原／清空，加上三種筆刷粗細圓點。 */
    private JPanel buildToolColumn(java.awt.Font plain, JPanel paletteRow) {
        JPanel col = new JPanel();
        col.setLayout(new javax.swing.BoxLayout(col, javax.swing.BoxLayout.Y_AXIS));
        col.setBorder(new EmptyBorder(8, 10, 4, 2));
        col.setOpaque(false);
        JButton pen = toolButton("畫筆", plain);
        JButton eraser = toolButton("橡皮擦", plain);
        JButton undo = toolButton("復原", plain);
        JButton clear = toolButton("清空", plain);
        pen.setToolTipText("畫筆");
        eraser.setToolTipText("橡皮擦");
        undo.setToolTipText("復原上一筆");
        clear.setToolTipText("清空畫布");
        highlightEraser(pen, true);
        pen.addActionListener(e -> {
            board.setEraser(false);
            highlightEraser(pen, true);
            highlightEraser(eraser, false);
        });
        eraser.addActionListener(e -> {
            board.setEraser(true);
            highlightEraser(eraser, true);
            highlightEraser(pen, false);
        });
        undo.addActionListener(e -> {
            board.undo();
            refreshSendEnabled();
        });
        clear.addActionListener(e -> {
            board.clearCanvas();
            refreshSendEnabled();
        });
        for (JButton b : new JButton[]{pen, eraser, undo, clear}) {
            b.setAlignmentX(Component.LEFT_ALIGNMENT);
            b.setMaximumSize(new Dimension(Integer.MAX_VALUE, b.getPreferredSize().height));
            col.add(b);
            col.add(javax.swing.Box.createVerticalStrut(4));
        }
        col.add(javax.swing.Box.createVerticalStrut(6));
        JPanel sizes = new JPanel();
        sizes.setLayout(new javax.swing.BoxLayout(sizes, javax.swing.BoxLayout.Y_AXIS));
        sizes.setOpaque(false);
        sizes.setAlignmentX(Component.LEFT_ALIGNMENT);
        JButton[] dots = new JButton[3];
        String[] names = {"細", "中", "粗"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            dots[i] = sizeDot(PeerGraffitiBoard.BRUSH_SIZES[i], names[i]);
            dots[i].addActionListener(e -> {
                board.setBrushSizeIndex(idx);
                for (int k = 0; k < dots.length; k++) {
                    dots[k].putClientProperty("graffiti.selected", k == idx);
                    dots[k].repaint();
                }
            });
            dots[i].setAlignmentX(Component.LEFT_ALIGNMENT);
            dots[i].setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
            sizes.add(dots[i]);
            sizes.add(javax.swing.Box.createVerticalStrut(4));
        }
        dots[1].putClientProperty("graffiti.selected", true);
        col.add(sizes);
        col.add(javax.swing.Box.createVerticalGlue());
        return col;
    }

    /** 筆刷粗細：一顆顯示實際粗細圓點的小按鈕。 */
    private static JButton sizeDot(int diameter, String tip) {
        JButton btn = new JButton() {
            @Override
            protected void paintComponent(java.awt.Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    boolean sel = Boolean.TRUE.equals(getClientProperty("graffiti.selected"));
                    if (sel) {
                        ClassicBevel.fillSunken(g, 0, 0, getWidth(), getHeight(), Color.WHITE);
                    } else {
                        ClassicBevel.fillRaised(g, 0, 0, getWidth(), getHeight(), ClassicBevel.FACE);
                    }
                    g.setColor(Color.BLACK);
                    int d = Math.min(diameter, getHeight() - 6);
                    g.fillOval((getWidth() - d) / 2, (getHeight() - d) / 2, d, d);
                } finally {
                    g.dispose();
                }
            }
        };
        Dimension d = new Dimension(64, 24);
        btn.setPreferredSize(d);
        btn.setMinimumSize(d);
        btn.setToolTipText(tip);
        btn.setBorder(BorderFactory.createEmptyBorder());
        btn.setFocusPainted(false);
        btn.setContentAreaFilled(false);
        btn.setOpaque(false);
        return btn;
    }

    /** 底部：選色預覽＋色盤；右側模式與取消／送出。 */
    private JPanel buildBottomRow(java.awt.Font plain, java.awt.Font bold, JPanel paletteRow) {
        JPanel colors = paletteRow;
        colors.setOpaque(false);
        JButton[] colorButtons = new JButton[PeerGraffitiBoard.PALETTE.length];
        JPanel preview = new JPanel() {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                super.paintComponent(g);
                ClassicBevel.paintSunkenEdges((Graphics2D) g, 0, 0, getWidth(), getHeight());
            }
        };
        preview.setOpaque(true);
        preview.setBackground(PeerGraffitiBoard.PALETTE[0]);
        preview.setPreferredSize(new Dimension(30, 26));
        preview.setToolTipText("目前顏色");
        colors.add(preview);
        for (int i = 0; i < PeerGraffitiBoard.PALETTE.length; i++) {
            final Color c = PeerGraffitiBoard.PALETTE[i];
            JButton btn = swatchButton(c);
            int index = i;
            btn.addActionListener(e -> {
                board.setEraser(false);
                board.setBrushColor(c);
                preview.setBackground(c);
                highlightSwatches(colorButtons, index);
            });
            colorButtons[i] = btn;
            colors.add(btn);
        }
        highlightSwatches(colorButtons, 0);
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.add(colors, BorderLayout.WEST);
        row.add(buildSendRow(plain, bold), BorderLayout.EAST);
        return row;
    }

    private JPanel buildSendRow(java.awt.Font plain, java.awt.Font bold) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        row.setOpaque(false);
        directMode = new JRadioButton("直接顯示", true);
        cardMode = new JRadioButton("塗鴉卡片", false);
        directMode.setFont(plain);
        cardMode.setFont(plain);
        directMode.setOpaque(false);
        cardMode.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        group.add(directMode);
        group.add(cardMode);
        CandyButton cancel = new CandyButton("取消", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        cancel.setFont(plain);
        cancel.addActionListener(e -> dispose());
        sendButton = new CandyButton("送出", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        sendButton.setFont(bold);
        sendButton.setToolTipText("空白畫布不能送出");
        sendButton.addActionListener(e -> encodeAndSend());
        row.add(directMode);
        row.add(cardMode);
        row.add(cancel);
        row.add(sendButton);
        return row;
    }

    private void encodeAndSend() {
        if (sending || !board.hasInk()) {
            if (!board.hasInk()) {
                UiFonts.showWarning(this, "請先在畫布上塗鴉。", "塗鴉畫板");
            }
            return;
        }
        sending = true;
        sendButton.setEnabled(false);
        PeerGraffiti.Mode mode = cardMode.isSelected() ? PeerGraffiti.Mode.CARD : PeerGraffiti.Mode.DIRECT;
        BufferedImage image = board.renderImage();
        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws Exception {
                return PeerImage.encode(image);
            }

            @Override
            protected void done() {
                sending = false;
                try {
                    String encoded = get();
                    result = new SendPayload(mode, encoded);
                    dispose();
                } catch (Exception ex) {
                    refreshSendEnabled();
                    String msg = ex.getCause() instanceof IOException
                            ? ex.getCause().getMessage() : "圖片編碼失敗";
                    UiFonts.showWarning(PeerGraffitiDialog.this, msg, "塗鴉畫板");
                }
            }
        };
        worker.execute();
    }

    private SendPayload result;

    private void refreshSendEnabled() {
        if (sendButton != null) {
            sendButton.setEnabled(board.hasInk() && !sending);
        }
    }

    static void attachSendRefreshOnInk(PeerGraffitiBoard board, Runnable onInkChange) {
        board.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                onInkChange.run();
            }
        });
    }

    JButton swatchButton(Color color) {
        JButton btn = new JButton() {
            @Override
            protected void paintComponent(java.awt.Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    if (!isOpaque()) {
                        setOpaque(true);
                    }
                    g.setColor(color);
                    g.fillRect(4, 4, getWidth() - 8, getHeight() - 8);
                    if (Boolean.TRUE.equals(getClientProperty("graffiti.selected"))) {
                        g.setColor(ClassicBevel.DARK);
                        g.drawRect(1, 1, getWidth() - 3, getHeight() - 3);
                    }
                    ClassicBevel.paintSunkenEdges(g, 0, 0, getWidth(), getHeight());
                } finally {
                    g.dispose();
                }
            }
        };
        Dimension d = new Dimension(26, 22);
        btn.setPreferredSize(d);
        btn.setMinimumSize(d);
        btn.setMaximumSize(d);
        btn.setBorder(BorderFactory.createEmptyBorder());
        btn.setFocusPainted(false);
        return btn;
    }

    private static JButton toolButton(String text, java.awt.Font font) {
        CandyButton btn = new CandyButton(text, CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        btn.setFont(font);
        return btn;
    }

    private static void highlightSwatches(JButton[] buttons, int selected) {
        for (int i = 0; i < buttons.length; i++) {
            buttons[i].putClientProperty("graffiti.selected", i == selected);
            buttons[i].repaint();
        }
    }

    private static void highlightEraser(JButton eraser, boolean on) {
        eraser.putClientProperty("graffiti.selected", on);
        eraser.repaint();
    }

    /** 阻塞到使用者送出或取消；送出時 callback 會在對話框關閉後於 EDT 被呼叫。 */
    public static void showModal(Component owner, BiConsumer<PeerGraffiti.Mode, String> onSend) {
        Frame frame = owner instanceof Frame ? (Frame) owner : (Frame) SwingUtilities.getWindowAncestor(owner);
        PeerGraffitiDialog dialog = new PeerGraffitiDialog(frame);
        dialog.setVisible(true);
        if (dialog.result != null && onSend != null) {
            onSend.accept(dialog.result.mode, dialog.result.imageEncoded);
        }
    }

    /** 測試用：組好工具列與畫布，不彈窗。 */
    static PeerGraffitiBoard exposeBoardForTest(PeerGraffitiDialog dialog) {
        return dialog.board;
    }

}