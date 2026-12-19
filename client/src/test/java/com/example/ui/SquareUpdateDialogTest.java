package com.example.ui;

import org.junit.Assume;
import org.junit.Test;

import java.awt.GraphicsEnvironment;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 「程式更新」進度視窗改用與主視窗相同的方形自訂標題列，進度條在 BBS 深黑主題下為深色軌道、百分比清楚可讀。
 * 輸出預覽：-Dsquare.update.dialog.out=/path/preview.png
 */
public class SquareUpdateDialogTest {

    private static void requireDisplay() {
        Assume.assumeFalse("headless JVM cannot create dialogs", GraphicsEnvironment.isHeadless());
    }

    private static JButton findButton(Container root, String name) {
        for (Component c : root.getComponents()) {
            if (c instanceof JButton && name.equals(c.getName())) {
                return (JButton) c;
            }
            if (c instanceof Container) {
                JButton found = findButton((Container) c, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Component findNamed(Container root, String name) {
        for (Component c : root.getComponents()) {
            if (name.equals(c.getName())) {
                return c;
            }
            if (c instanceof Container) {
                Component found = findNamed((Container) c, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    public void updateDialogUsesSquareCustomChrome() throws Exception {
        requireDisplay();
        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            TransferProgressDialog progress = TransferProgressDialog.open(owner, "程式更新");
            JDialog dialog = progress.dialogForTest();
            assertTrue("進度視窗應無系統標題列", dialog.isUndecorated());
            assertEquals(Boolean.TRUE, dialog.getRootPane().getClientProperty("punchclock.dialogChrome"));
            Component bar = findNamed(dialog.getContentPane(), "punchclock.dialogTitleBar");
            assertNotNull("應有自訂標題列", bar);
            assertTrue(bar.getHeight() > 0 || bar.getPreferredSize().height >= 24);
            assertNotNull("標題列應有關閉 ×", findButton(dialog.getContentPane(), "punchclock.dialogClose"));
            progress.close();
            owner.dispose();
        });
    }

    @Test
    public void closeButtonAndEscapeCancelLikeCancelButton() throws Exception {
        requireDisplay();
        SwingUtilities.invokeAndWait(() -> {
            TransferProgressDialog progress = TransferProgressDialog.open(new JFrame(), "程式更新");
            JDialog dialog = progress.dialogForTest();
            AtomicInteger cancels = new AtomicInteger();
            progress.setOnCancel(cancels::incrementAndGet);
            JButton close = findButton(dialog.getContentPane(), "punchclock.dialogClose");
            assertNotNull(close);
            close.doClick();
            assertEquals("關閉 × 應觸發取消", 1, cancels.get());

            TransferProgressDialog second = TransferProgressDialog.open(new JFrame(), "程式更新");
            AtomicInteger escCancels = new AtomicInteger();
            second.setOnCancel(escCancels::incrementAndGet);
            JDialog d2 = second.dialogForTest();
            javax.swing.Action esc = d2.getRootPane().getActionMap().get(
                    d2.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                            .get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0)));
            assertNotNull("Esc 應綁定取消", esc);
            esc.actionPerformed(new java.awt.event.ActionEvent(d2, 0, "esc"));
            assertEquals("Esc 應觸發取消", 1, escCancels.get());

            TransferProgressDialog third = TransferProgressDialog.open(new JFrame(), "程式更新");
            AtomicInteger btnCancels = new AtomicInteger();
            third.setOnCancel(btnCancels::incrementAndGet);
            third.cancelButtonForTest().setEnabled(true);
            third.cancelButtonForTest().doClick();
            assertEquals("取消鈕仍觸發取消", 1, btnCancels.get());
        });
    }

    private static double luminance(Color c) {
        return 0.2126 * c.getRed() + 0.7152 * c.getGreen() + 0.0722 * c.getBlue();
    }

    private static double contrast(Color a, Color b) {
        double la = relative(a);
        double lb = relative(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double relative(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    @Test
    public void progressBarTrackAndPercentHaveContrast() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Color track = CandyProgressBarUI.trackForTest();
            Color text = CandyProgressBarUI.textOnTrackForTest();
            assertTrue("軌道與百分比文字對比至少 4.5:1，實際 " + contrast(track, text),
                    contrast(track, text) >= 4.5);
            if (UiTheme.bbs()) {
                assertTrue("BBS 深黑主題的進度條軌道應為深色", luminance(track) < 60);
            }
            javax.swing.JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            assertTrue(bar.getUI() instanceof CandyProgressBarUI);
            bar.setSize(380, 40);
            JLabelHolder.apply(bar, 0);
            BufferedImage img = new BufferedImage(380, 40, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            bar.paint(g);
            g.dispose();
            // 0% 時右側軌道區應接近軌道色，而不是亮白
            Color sample = new Color(img.getRGB(330, 8));
            if (UiTheme.bbs()) {
                assertTrue("0% 時軌道不應是亮白，實際 " + sample, luminance(sample) < 80);
            }
        });
    }

    private static final class JLabelHolder {
        static void apply(javax.swing.JProgressBar bar, int pct) {
            TransferProgressDialog.applyProgress(bar, null, pct, 100);
        }
    }

    @Test
    public void renderPreview() throws Exception {
        requireDisplay();
        String out = System.getProperty("square.update.dialog.out");
        if (out == null || out.isBlank()) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            try {
                BufferedImage zero = shot(0);
                BufferedImage mid = shot(45);
                int gap = 24;
                BufferedImage all = new BufferedImage(zero.getWidth() + mid.getWidth() + gap * 3,
                        Math.max(zero.getHeight(), mid.getHeight()) + gap * 2, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = all.createGraphics();
                g.setColor(new Color(0x1A, 0x1F, 0x2B));
                g.fillRect(0, 0, all.getWidth(), all.getHeight());
                g.drawImage(zero, gap, gap, null);
                g.drawImage(mid, gap * 2 + zero.getWidth(), gap, null);
                g.dispose();
                Path path = Path.of(out);
                if (path.getParent() != null) {
                    Files.createDirectories(path.getParent());
                }
                ImageIO.write(all, "PNG", path.toFile());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    private static BufferedImage shot(int percent) {
        TransferProgressDialog progress = TransferProgressDialog.open(null, "程式更新");
        JDialog dialog = progress.dialogForTest();
        progress.setOnCancel(() -> { });
        progress.setStatus("正在下載桌面端 v4.4.60…");
        long total = 1_468_006L * 100;
        progress.applyProgress(total * percent / 100, total);
        // 已在 EDT 上：用次要迴圈讓 setStatus 等 invokeLater 先跑完
        java.awt.SecondaryLoop loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        javax.swing.Timer timer = new javax.swing.Timer(200, e -> loop.exit());
        timer.setRepeats(false);
        timer.start();
        loop.enter();
        progress.cancelButtonForTest().setEnabled(true);
        Container pane = dialog.getContentPane();
        pane.setSize(dialog.getSize());
        layout(pane);
        BufferedImage img = new BufferedImage(pane.getWidth(), pane.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        pane.paint(g);
        g.dispose();
        dialog.dispose();
        return img;
    }

    private static void layout(Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) {
            if (child instanceof Container) {
                layout((Container) child);
            }
        }
    }
}
