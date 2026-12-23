package com.example.plugin.peers;

import com.example.ui.CandyButton;
import com.example.ui.CandyPanel;
import com.example.ui.CandyTheme;
import com.example.ui.ClassicBevel;
import com.example.ui.TransferProgressDialog;

import com.example.PeerFileRules;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionListener;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 聊天區的直傳進度／收件／已儲存卡。
 */
public final class PeerChatRelayCard extends JPanel {

    private static final Color CARD_FACE = ClassicBevel.FACE;
    private static final Color CARD_EDGE = ClassicBevel.DARK;
    /** 接收倒數剩這麼久（含）以內改用警示色。 */
    static final long COUNTDOWN_LOW_MS = 30_000L;
    /** 倒數平常的顏色：BBS 深黑用亮青，經典灰底維持原本的深藍。 */
    static final Color COUNTDOWN_INK = PeerThemeColors.pick(PeerThemeColors.BBS_CYAN, new Color(0, 0, 128));
    /** 倒數快到時的顏色：BBS 深黑用亮黃，經典灰底用深棕橘。 */
    static final Color COUNTDOWN_LOW_INK = PeerThemeColors.pick(PeerThemeColors.BBS_YELLOW, new Color(0x7A, 0x2E, 0x00));

    private final JLabel titleLabel;
    private final JLabel detailLabel;
    private final JLabel statusLabel;
    /** 傳比較久（滿 5 秒）才出現的遊戲吐槽小語；平常隱藏，不佔版面。 */
    private final JLabel captionLabel;
    private final JProgressBar bar;
    private final JPanel actionRow;
    private final JPanel stack;
    private final Font plain;
    private final Font small;
    private final AtomicBoolean finished = new AtomicBoolean();
    private Timer countdownTimer;
    private Runnable cancelAction;
    private volatile boolean cancelling;
    private final TransferStats stats = new TransferStats();
    private final TransferCaptions.Rotation captionRotation = new TransferCaptions.Rotation();
    private long transferStartedAt;
    private int lastPercent = -1;
    private Timer captionTimer;

    public PeerChatRelayCard(Font plainFont) {
        this.plain = plainFont;
        this.small = plainFont.deriveFont((float) Math.max(11, plainFont.getSize() - 2));
        setLayout(new BorderLayout(0, 6));
        setOpaque(true);
        setBackground(CARD_FACE);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(CARD_EDGE),
                new EmptyBorder(8, 10, 8, 10)));
        putClientProperty(CandyPanel.MARK, Boolean.TRUE);
        setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel north = new JPanel(new BorderLayout(0, 2));
        north.setOpaque(false);
        titleLabel = label("", plain.deriveFont(Font.BOLD), CandyTheme.INK);
        detailLabel = label(" ", small, CandyTheme.MUTED);
        north.add(titleLabel, BorderLayout.NORTH);
        north.add(detailLabel, BorderLayout.SOUTH);

        bar = TransferProgressDialog.createRelayProgressBar();
        bar.setPreferredSize(new Dimension(280, 36));
        bar.setMinimumSize(new Dimension(180, 36));

        // 進度說明固定保留兩行高度：進度更新是兩行（已傳／總大小＋速度／剩餘時間），
        // 每段分段訊息（例如「正在接收直傳 第 30 / 67 段」）只有一行，兩者輪流覆寫同一個標籤時卡片才不會忽高忽低。
        statusLabel = new ReservedLabel(2);
        styleLabel(statusLabel, " ", small, CandyTheme.MUTED);
        // 小語固定保留位置（未滿 5 秒、或結束前都留著空白），窄視窗換行時依最長句子保留足夠行數。
        captionLabel = new ReservedLabel(1);
        styleLabel(captionLabel, " ", small, PeerThemeColors.pick(PeerThemeColors.BBS_MUTED, CandyTheme.MUTED));

        actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        actionRow.setOpaque(false);

        stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new javax.swing.BoxLayout(stack, javax.swing.BoxLayout.Y_AXIS));
        stack.add(north);
        stack.add(bar);
        stack.add(statusLabel);
        stack.add(captionLabel);
        stack.add(actionRow);
        alignStack();
        add(stack, BorderLayout.CENTER);
    }

    @Override
    public Dimension getMaximumSize() {
        Dimension pref = getPreferredSize();
        return new Dimension(Integer.MAX_VALUE, pref.height);
    }

    public void showOutboundTransfer(String filename, String sizeLabel) {
        titleLabel.setText("直傳  " + filename + (sizeLabel.isEmpty() ? "" : " · " + sizeLabel));
        detailLabel.setText(" ");
        statusLabel.setText("準備中…");
        stats.reset();
        setProgressSpaceReserved(true);
        beginCaptionTracking();
        bar.setIndeterminate(true);
        bar.setStringPainted(false);
        actionRow.removeAll();
        JButton cancel = new CandyButton("取消", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        cancel.setFont(small);
        cancel.addActionListener(e -> requestCancel());
        actionRow.add(cancel);
        relayout();
    }

    public void showInboundTransfer(String filename, String sizeLabel) {
        titleLabel.setText("接收  " + filename + (sizeLabel.isEmpty() ? "" : " · " + sizeLabel));
        detailLabel.setText(" ");
        statusLabel.setText("準備中…");
        stats.reset();
        setProgressSpaceReserved(true);
        beginCaptionTracking();
        bar.setIndeterminate(true);
        bar.setStringPainted(false);
        actionRow.removeAll();
        JButton cancel = new CandyButton("取消", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        cancel.setFont(small);
        cancel.addActionListener(e -> requestCancel());
        actionRow.add(cancel);
        relayout();
    }

    /**
     * 顯示收件確認卡。{@code timeoutMs} 是「現在還剩多少毫秒」可以決定：邀請剛到就是完整的 3 分鐘，
     * 若邀請在聊天視窗關閉期間先到，呼叫端會傳入扣掉等待時間後的剩餘時間。
     */
    public void showInboundOffer(String fromId, String filename, String sizeLabel, boolean folder,
                                 long timeoutMs, Runnable onAccept, Runnable onDecline) {
        if (timeoutMs <= 0L) {
            showInboundOfferExpired(fromId, filename, sizeLabel, folder);
            return;
        }
        stopCaptionTracking();
        setProgressSpaceReserved(false);
        titleLabel.setText("同事直傳  " + filename);
        detailLabel.setText("來自【" + fromId + "】" + (sizeLabel.isEmpty() ? "" : " · " + sizeLabel)
                + (folder ? "（資料夾 ZIP）" : ""));
        statusLabel.setText("請在 " + PeerFileRules.RELAY_ACCEPT_TIMEOUT_LABEL + " 內決定");
        bar.setVisible(false);
        bar.setIndeterminate(false);
        actionRow.removeAll();
        long deadline = System.currentTimeMillis() + Math.max(1L, timeoutMs);
        JButton accept = new CandyButton("接收", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        JButton decline = new CandyButton("拒收", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        accept.setFont(small);
        decline.setFont(small);
        accept.addActionListener(finishOnce(() -> {
            statusLabel.setText("已接收，請選擇儲存位置…");
            if (onAccept != null) {
                onAccept.run();
            }
        }));
        decline.addActionListener(finishOnce(onDecline));
        actionRow.add(accept);
        actionRow.add(decline);
        // 一開始就顯示剩餘時間（例如 1:30），不等第一個 500ms tick 才從「3 分鐘」換成數字
        JLabel countdown = label(formatCountdown(timeoutMs), small, countdownColor(timeoutMs));
        actionRow.add(countdown);
        stopCountdown();
        countdownTimer = new Timer(500, e -> {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) {
                stopCountdown();
                if (finished.compareAndSet(false, true)) {
                    setOfferClosed("已逾時（視為拒收）");
                    if (onDecline != null) {
                        onDecline.run();
                    }
                }
                return;
            }
            countdown.setText(formatCountdown(left));
            countdown.setForeground(countdownColor(left));
        });
        countdownTimer.start();
        relayout();
    }

    /** 邀請在聊天視窗開啟前就已超過接收期限：只顯示內容與「已逾時」，不放接收／拒收，也不倒數。 */
    public void showInboundOfferExpired(String fromId, String filename, String sizeLabel, boolean folder) {
        stopCaptionTracking();
        setProgressSpaceReserved(false);
        titleLabel.setText("同事直傳  " + filename);
        detailLabel.setText("來自【" + fromId + "】" + (sizeLabel.isEmpty() ? "" : " · " + sizeLabel)
                + (folder ? "（資料夾 ZIP）" : ""));
        finished.set(true);
        stopCountdown();
        bar.setVisible(false);
        bar.setIndeterminate(false);
        actionRow.removeAll();
        statusLabel.setText("已逾時（視為拒收）");
        relayout();
    }

    /** 倒數文字顏色：剩 30 秒以內用警示色，其餘用平常色。 */
    static Color countdownColor(long leftMs) {
        return leftMs <= COUNTDOWN_LOW_MS ? COUNTDOWN_LOW_INK : COUNTDOWN_INK;
    }

    /** 測試用：倒數標籤目前的前景色；沒有倒數標籤時回傳 null。 */
    Color countdownForegroundForTest() {
        for (Component child : actionRow.getComponents()) {
            if (child instanceof JLabel) {
                return ((JLabel) child).getForeground();
            }
        }
        return null;
    }

    /** 剩餘毫秒 → 「分:秒」（無條件進位到秒）。 */
    static String formatCountdown(long leftMs) {
        int sec = (int) ((Math.max(0L, leftMs) + 999) / 1000);
        return (sec / 60) + ":" + String.format("%02d", sec % 60);
    }

    /** 測試用：倒數標籤目前的文字；沒有倒數標籤時回傳 null。 */
    String countdownTextForTest() {
        for (Component child : actionRow.getComponents()) {
            if (child instanceof JLabel) {
                return ((JLabel) child).getText();
            }
        }
        return null;
    }

    public void setOnCancel(Runnable action) {
        cancelAction = action;
    }

    public void setPreparing(String status) {
        runLater(() -> {
            if (!cancelling && status != null && !status.isBlank()) {
                statusLabel.setText(status);
            }
            bar.setIndeterminate(true);
            bar.setStringPainted(false);
        });
    }

    public void setProgress(long transferred, long total, boolean outbound) {
        runLater(() -> {
            long done = Math.max(0L, transferred);
            if (total <= 0L) {
                lastPercent = -1;
                refreshCaption();
                bar.setIndeterminate(true);
                bar.setStringPainted(false);
                statusLabel.setText(done > 0 ? (outbound ? "傳送中…" : "接收中…") : statusLabel.getText());
                return;
            }
            bar.setIndeterminate(false);
            int value = (int) Math.min(1000L, (done * 1000L) / Math.max(1L, total));
            bar.setValue(value);
            int percent = (int) Math.min(100L, (done * 100L) / Math.max(1L, total));
            lastPercent = percent;
            refreshCaption();
            bar.setStringPainted(true);
            bar.setString(percent + "%");
            double rate = stats.record(done, System.currentTimeMillis());
            // 兩行：已傳／總大小；速率與剩餘時間（340px 的窄視窗也放得下、不截斷）
            int before = statusLabel.getPreferredSize().height;
            statusLabel.setText("<html>" + escape(TransferStats.head(outbound, done, total)) + "<br>"
                    + escape(TransferStats.tail(done, total, rate)) + "</html>");
            statusLabel.setToolTipText(TransferStats.statusLine(outbound, done, total, rate));
            if (statusLabel.getPreferredSize().height != before) {
                relayout();
            }
        });
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** 收件確認卡已經完成使命（開始接收），整張收起來，不再佔版面。 */
    public void collapse() {
        runLater(() -> {
            finished.set(true);
            stopCountdown();
            setVisible(false);
            Container parent = getParent();
            if (parent != null) {
                parent.setVisible(false);
                parent.revalidate();
                parent.repaint();
            }
        });
    }

    // ---- 傳比較久的小語 ----

    private void beginCaptionTracking() {
        transferStartedAt = System.currentTimeMillis();
        lastPercent = -1;
        captionRotation.reset();
        hideCaption();
        if (captionTimer != null) {
            captionTimer.stop();
        }
        // 進度事件可能間隔很久（慢速或卡住時），用計時器確保滿 5 秒與每 9 秒換句都會更新。
        captionTimer = new Timer(1000, e -> refreshCaption());
        captionTimer.start();
    }

    private void stopCaptionTracking() {
        if (captionTimer != null) {
            captionTimer.stop();
            captionTimer = null;
        }
        hideCaption();
    }

    private void hideCaption() {
        // 只清掉文字，位置保留，卡片高度不變。
        captionLabel.setText(" ");
    }

    private boolean captionShown() {
        String t = captionLabel.getText();
        return t != null && !t.replaceAll("<[^>]+>", "").trim().isEmpty();
    }

    private void refreshCaption() {
        if (captionTimer == null || finished.get() || cancelling) {
            return;
        }
        updateCaption(System.currentTimeMillis() - transferStartedAt);
    }

    /** 依已過時間更新小語；測試可直接指定已過時間。 */
    void updateCaption(long elapsedMs) {
        String text = TransferCaptions.next(captionRotation, lastPercent, elapsedMs);
        if (text.isEmpty()) {
            hideCaption();
            return;
        }
        if (text.equals(captionLabel.getText()) && captionShown()) {
            return;
        }
        int width = Math.max(160, getWidth() > 0 ? getWidth() - 24 : bar.getPreferredSize().width);
        int before = captionLabel.getPreferredSize().height;
        captionLabel.setText("<html><body style='width:" + width + "px'>" + escape(text) + "</body></html>");
        if (captionLabel.getPreferredSize().height != before) {
            relayout();
        } else {
            captionLabel.repaint();
        }
    }

    /** 測試用：小語目前是否顯示。 */
    boolean captionVisibleForTest() {
        return captionShown();
    }

    /** 測試用：小語目前文字（去掉 HTML 標記）。 */
    String captionTextForTest() {
        return captionLabel.getText().replaceAll("<[^>]+>", "").trim();
    }

    /** 測試用：把開始時間往前推，模擬已經傳了一段時間。 */
    void setTransferStartedAtForTest(long startedAt) {
        transferStartedAt = startedAt;
    }

    /** 測試用：小時計時器是否仍在跑。 */
    boolean captionTimerRunningForTest() {
        return captionTimer != null && captionTimer.isRunning();
    }

    /** 測試用：目前的進度說明（去掉 HTML 標記）。 */
    public String statusTextForTest() {
        return statusLabel.getText().replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
    }

    public void setStatus(String status) {
        runLater(() -> {
            if (!cancelling && status != null && !status.isBlank()) {
                int before = statusLabel.getPreferredSize().height;
                statusLabel.setText(status);
                if (statusLabel.getPreferredSize().height != before) {
                    relayout();
                }
            }
        });
    }

    public void finishSuccess(boolean outbound, String filename) {
        runLater(() -> {
            finished.set(true);
            stopCountdown();
            stopCaptionTracking();
        setProgressSpaceReserved(false);
            bar.setVisible(false);
            bar.setIndeterminate(false);
            actionRow.removeAll();
            statusLabel.setText(outbound ? "傳送完成" : "接收完成");
            titleLabel.setText((outbound ? "已直傳  " : "已接收  ") + filename);
            relayout();
        });
    }

    public void finishFailure(String message) {
        runLater(() -> {
            finished.set(true);
            stopCountdown();
            stopCaptionTracking();
        setProgressSpaceReserved(false);
            bar.setVisible(false);
            bar.setIndeterminate(false);
            actionRow.removeAll();
            statusLabel.setText(message == null || message.isBlank() ? "直傳失敗" : message);
            relayout();
        });
    }

    public void finishCancelled() {
        runLater(() -> {
            finished.set(true);
            stopCountdown();
            stopCaptionTracking();
        setProgressSpaceReserved(false);
            bar.setVisible(false);
            bar.setIndeterminate(false);
            actionRow.removeAll();
            statusLabel.setText("已取消");
            relayout();
        });
    }

    public void showSaved(Path file) {
        runLater(() -> {
            finished.set(true);
            stopCountdown();
            stopCaptionTracking();
        setProgressSpaceReserved(false);
            bar.setVisible(false);
            bar.setIndeterminate(false);
            actionRow.removeAll();
            titleLabel.setText("已儲存  " + (file == null ? "" : file.getFileName().toString()));
            detailLabel.setText(file == null ? "" : file.toAbsolutePath().toString());
            statusLabel.setText(" ");
            if (file != null) {
                JButton open = new CandyButton("開啟檔案", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
                JButton folder = new CandyButton("打開資料夾", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
                open.setFont(small);
                folder.setFont(small);
                open.addActionListener(e -> openFile(file));
                folder.addActionListener(e -> openFolder(file));
                actionRow.add(open);
                actionRow.add(folder);
            }
            relayout();
        });
    }

    /** 測試用：邀請倒數是否仍在跑。 */
    boolean countdownActiveForTest() {
        return countdownTimer != null && countdownTimer.isRunning();
    }

    public void setOfferClosed(String message) {
        runLater(() -> {
            finished.set(true);
            stopCountdown();
            stopCaptionTracking();
        setProgressSpaceReserved(false);
            bar.setVisible(false);
            bar.setIndeterminate(false);
            actionRow.removeAll();
            statusLabel.setText(message);
            relayout();
        });
    }

    private void requestCancel() {
        Runnable action = cancelAction;
        if (action == null || cancelling || finished.get()) {
            return;
        }
        cancelling = true;
        stopCaptionTracking();
        statusLabel.setText("正在取消…");
        action.run();
    }

    private ActionListener finishOnce(Runnable action) {
        return e -> {
            if (finished.compareAndSet(false, true)) {
                stopCountdown();
                actionRow.removeAll();
                bar.setVisible(false);
                bar.setIndeterminate(false);
                if (action != null) {
                    action.run();
                }
                relayout();
            }
        };
    }

    private void stopCountdown() {
        if (countdownTimer != null) {
            countdownTimer.stop();
            countdownTimer = null;
        }
    }

    private static void openFile(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        try {
            Desktop.getDesktop().open(file.toFile());
        } catch (IOException ignored) {
        }
    }

    private static void openFolder(Path file) {
        if (file == null) {
            return;
        }
        Path dir = Files.isDirectory(file) ? file : file.getParent();
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try {
            Desktop.getDesktop().open(dir.toFile());
        } catch (IOException ignored) {
        }
    }

    private void setProgressSpaceReserved(boolean reserved) {
        ((ReservedLabel) statusLabel).reserved = reserved;
        ((ReservedLabel) captionLabel).reserved = reserved;
    }

    /**
     * 傳輸進行中固定高度的文字列：至少保留 {@code lines} 行；小語另外依目前寬度估算最長句子需要幾行。
     * 結束後取消保留，恢復依內容高度。
     */
    private final class ReservedLabel extends JLabel {
        private final int lines;
        private boolean reserved;
        private int reservedWidth = -1;
        private int reservedCaptionLines = 1;

        ReservedLabel(int lines) {
            this.lines = lines;
        }

        private int reservedHeight() {
            int lineHeight = getFontMetrics(getFont()).getHeight();
            int count = lines;
            if (lines == 1) {
                int width = Math.max(120, captionWidth());
                if (width != reservedWidth) {
                    reservedWidth = width;
                    reservedCaptionLines = 1;
                    for (List<String> pool : List.of(TransferCaptions.EARLY, TransferCaptions.MID,
                            TransferCaptions.LATE, TransferCaptions.LONG)) {
                        for (String text : pool) {
                            JLabel probe = new JLabel("<html><body style='width:" + width + "px'>"
                                    + escape(text) + "</body></html>");
                            probe.setFont(getFont());
                            int h = probe.getPreferredSize().height;
                            reservedCaptionLines = Math.max(reservedCaptionLines,
                                    (int) Math.round(h / (double) Math.max(1, lineHeight)));
                        }
                    }
                }
                count = reservedCaptionLines;
            }
            // 兩行 HTML 會多一點行距，多留 2px 保險。
            JLabel probe = new JLabel(count == 1 ? "Ag永" : "<html>Ag永" + "<br>Ag永".repeat(count - 1) + "</html>");
            probe.setFont(getFont());
            return probe.getPreferredSize().height + (count > 1 ? 2 : 0);
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            if (reserved) {
                d.height = Math.max(d.height, reservedHeight());
            }
            return d;
        }

        @Override
        public Dimension getMinimumSize() {
            Dimension d = super.getMinimumSize();
            if (reserved) {
                d.height = Math.max(d.height, getPreferredSize().height);
            }
            return d;
        }
    }

    private int captionWidth() {
        return Math.max(160, getWidth() > 0 ? getWidth() - 24 : bar.getPreferredSize().width);
    }

    private static JLabel label(String text, Font font, Color color) {
        JLabel label = new JLabel(text);
        styleLabel(label, text, font, color);
        return label;
    }

    private static void styleLabel(JLabel label, String text, Font font, Color color) {
        label.setText(text);
        label.setFont(font);
        label.setForeground(color);
        label.setHorizontalAlignment(SwingConstants.LEFT);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
    }

    private void alignStack() {
        for (Component child : stack.getComponents()) {
            if (child instanceof JComponent) {
                ((JComponent) child).setAlignmentX(Component.LEFT_ALIGNMENT);
            }
        }
    }

    private void relayout() {
        alignStack();
        revalidate();
        repaint();
        Container parent = getParent();
        if (parent instanceof JComponent) {
            parent.invalidate();
            parent.revalidate();
            parent.repaint();
        }
    }

    private void runLater(Runnable task) {
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
    }
}