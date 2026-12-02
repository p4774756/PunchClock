package com.example.ui;

import com.example.PeerFileRules;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 離屏畫出「程式更新」進度視窗各狀態，供人工核對；不開視窗。
 * 輸出目錄：-Dapp.update.progress.out=...
 */
public class AppUpdateProgressReview {

    private static final int PANEL_W = 430;
    private static final int PANEL_H = 130;

    @Test
    public void renderUpdateProgressStates() throws Exception {
        if (System.getProperty("app.update.progress.out") == null
                || System.getProperty("app.update.progress.out").isBlank()) {
            return;
        }
        Path out = outputDir();
        Files.createDirectories(out);
        SwingUtilities.invokeAndWait(() -> {
            try {
                write(out, "01-preparing-indeterminate", preparing());
                write(out, "02-unknown-length-2mb", unknownLength());
                write(out, "03-synced-0", synced(0, 10_000_000L));
                write(out, "04-synced-10", synced(10, 10_000_000L));
                write(out, "05-synced-50", synced(50, 10_000_000L));
                write(out, "06-synced-99", synced(99, 10_000_000L));
                write(out, "07-synced-100", synced(100, 10_000_000L));
                write(out, "08-indet-left", indeterminate(0));
                write(out, "09-indet-mid", indeterminate(CandyProgressBarUI.INDET_HALF_CYCLE_FOR_TEST / 2));
                write(out, "10-indet-right", indeterminate(CandyProgressBarUI.INDET_HALF_CYCLE_FOR_TEST));
                write(out, "11-finished-snapped", finished());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    private static Path outputDir() {
        String raw = System.getProperty("app.update.progress.out", "tmp-oki/app-progress-review");
        Path path = Paths.get(raw);
        if (!path.isAbsolute()) {
            path = Paths.get(System.getProperty("user.dir", ".")).resolve(path);
        }
        return path;
    }

    private static void write(Path dir, String name, BufferedImage image) throws Exception {
        Path file = dir.resolve(name + ".png");
        ImageIO.write(image, "PNG", file.toFile());
    }

    private static BufferedImage preparing() {
        DialogShot shot = newDialog("正在下載桌面端 v4.1.0…", "請稍候…");
        shot.bar.setIndeterminate(true);
        shot.bar.setStringPainted(false);
        shot.bar.setValue(0);
        ((CandyProgressBarUI) shot.bar.getUI()).freezeIndeterminateFrame(8);
        return paint(shot.panel);
    }

    private static BufferedImage unknownLength() {
        DialogShot shot = newDialog("正在下載桌面端 v4.1.0…", PeerFileRules.formatSize(2_000_000L));
        shot.bar.setIndeterminate(true);
        shot.bar.setStringPainted(false);
        ((CandyProgressBarUI) shot.bar.getUI()).freezeIndeterminateFrame(8);
        return paint(shot.panel);
    }

    private static BufferedImage indeterminate(int frame) {
        DialogShot shot = newDialog("正在下載桌面端 v4.1.0…", "準備中…");
        shot.bar.setIndeterminate(true);
        shot.bar.setStringPainted(false);
        ((CandyProgressBarUI) shot.bar.getUI()).freezeIndeterminateFrame(frame);
        return paint(shot.panel);
    }

    private static BufferedImage synced(int percent, long total) {
        long done = Math.round(total * (percent / 100.0));
        DialogShot shot = newDialog("正在下載桌面端 v4.1.0…", detail(done, total));
        applyDeterminate(shot.bar, percent);
        return paint(shot.panel);
    }

    private static BufferedImage finished() {
        long total = 10_000_000L;
        DialogShot shot = newDialog("正在下載桌面端 v4.1.0…", detail(total, total));
        applyDeterminate(shot.bar, 100);
        return paint(shot.panel);
    }

    private static void applyDeterminate(JProgressBar bar, int percent) {
        bar.setIndeterminate(false);
        bar.setValue(percent * 10);
        bar.setString(percent + "%");
        bar.setStringPainted(true);
    }

    private static String detail(long done, long total) {
        return PeerFileRules.formatSize(done) + " / " + PeerFileRules.formatSize(total);
    }

    private static DialogShot newDialog(String status, String detail) {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JLabel statusLabel = new JLabel(status);
        // 直接指定夜間色，避免離屏尚未 realize 時 NightTheme 沒套上、截圖變淺灰。
        Color panelBg = new Color(0x24, 0x1B, 0x38);
        Color ink = Color.WHITE;
        Color muted = new Color(180, 176, 196);
        panel.setOpaque(true);
        panel.setBackground(panelBg);
        statusLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        statusLabel.setForeground(ink);
        JLabel detailLabel = new JLabel(detail == null || detail.isBlank() ? " " : detail);
        detailLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        detailLabel.setForeground(muted);
        JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
        JButton cancel = new CandyButton("取消", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        cancel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        JPanel bottom = new JPanel(new BorderLayout(12, 0));
        bottom.setOpaque(true);
        bottom.setBackground(panelBg);
        bottom.add(detailLabel, BorderLayout.CENTER);
        bottom.add(cancel, BorderLayout.EAST);
        panel.add(statusLabel, BorderLayout.NORTH);
        panel.add(bar, BorderLayout.CENTER);
        panel.add(bottom, BorderLayout.SOUTH);
        panel.setPreferredSize(new Dimension(PANEL_W, PANEL_H));
        panel.setSize(PANEL_W, PANEL_H);
        panel.doLayout();
        layoutTree(panel);
        return new DialogShot(panel, bar);
    }

    private static void layoutTree(java.awt.Container container) {
        container.doLayout();
        for (java.awt.Component child : container.getComponents()) {
            if (child instanceof java.awt.Container) {
                layoutTree((java.awt.Container) child);
            }
        }
    }

    private static BufferedImage paint(JPanel panel) {
        BufferedImage image = new BufferedImage(PANEL_W, PANEL_H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(0x24, 0x1B, 0x38));
            g.fillRect(0, 0, PANEL_W, PANEL_H);
            panel.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static final class DialogShot {
        final JPanel panel;
        final JProgressBar bar;

        DialogShot(JPanel panel, JProgressBar bar) {
            this.panel = panel;
            this.bar = bar;
        }
    }
}
