package com.example.ui;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * 圖片預覽視窗底部改成單列緊湊工具列，且系統標題列關閉鈕要能關掉視窗。
 * <p>
 * client 模組的 surefire 固定 {@code -Djava.awt.headless=true}，不能 new JDialog，
 * 所以版面／快捷鍵／截圖都測可在 headless 下組起來的 {@link UiFonts#buildCopyableImageUi}。
 */
public class ImagePreviewDialogTest {

    private static final int PORTRAIT_W = 280;
    private static final int PORTRAIT_H = 500;
    private static final int LANDSCAPE_W = 640;
    private static final int LANDSCAPE_H = 400;

    @Test
    public void titleBarCloseUsesDisposeOnClose() {
        assertEquals(
                "native close button should dispose the preview, not do nothing",
                WindowConstants.DISPOSE_ON_CLOSE,
                UiFonts.IMAGE_PREVIEW_CLOSE_OPERATION);
        assertFalse(
                "must not keep the modeless default that ignores the title-bar X",
                UiFonts.IMAGE_PREVIEW_CLOSE_OPERATION == WindowConstants.DO_NOTHING_ON_CLOSE);
        assertFalse(
                "hiding would leave a leftover preview window",
                UiFonts.IMAGE_PREVIEW_CLOSE_OPERATION == WindowConstants.HIDE_ON_CLOSE);
    }

    @Test
    public void titleBarCloseDisposesWhenADialogCanBeCreated() throws Exception {
        assumeFalse("surefire runs client tests headless; JDialog is covered when a display is available",
                GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JDialog dialog = UiFonts.createCopyableImageDialog(
                    null, "", "", "圖片 · 言承旭", samplePortrait());
            try {
                assertEquals(
                        WindowConstants.DISPOSE_ON_CLOSE,
                        dialog.getDefaultCloseOperation());
                dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
                assertFalse(
                        "WINDOW_CLOSING should dispose the preview dialog",
                        dialog.isDisplayable());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    public void toolbarStaysSingleRowOnNarrowPortrait() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            UiFonts.ImagePreviewUi ui = laidOut(samplePortrait());
            assertTrue(
                    "narrow portrait preview should still be at least the min toolbar width",
                    ui.shell.getWidth() >= UiFonts.IMAGE_PREVIEW_MIN_WIDTH);

            JButton copy = ui.copyButton;
            JButton save = ui.saveButton;
            JButton close = ui.closeButton;
            assertEquals(UiFonts.IMAGE_PREVIEW_COPY, copy.getText());
            assertEquals(UiFonts.IMAGE_PREVIEW_SAVE, save.getText());
            assertEquals(UiFonts.IMAGE_PREVIEW_CLOSE, close.getText());

            Rectangle copyBounds = onShell(copy, ui.shell);
            Rectangle saveBounds = onShell(save, ui.shell);
            Rectangle closeBounds = onShell(close, ui.shell);

            assertTrue("copy and save should share one row", sameRow(copyBounds, saveBounds));
            assertTrue("save and close should share one row", sameRow(saveBounds, closeBounds));
            assertTrue("copy should sit left of save", copyBounds.x + copyBounds.width <= saveBounds.x);
            assertTrue("save should sit left of close without overlapping",
                    saveBounds.x + saveBounds.width <= closeBounds.x);
            assertEquals(UiFonts.IMAGE_PREVIEW_TOOLBAR_NAME, ui.toolbar.getName());

            int footerHeight = ui.toolbar.getHeight();
            assertTrue(
                    "footer should stay a compact single strip, was " + footerHeight,
                    footerHeight > 0 && footerHeight <= 44);
        });
    }

    @Test
    public void toolbarStaysSingleRowOnWideLandscape() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            UiFonts.ImagePreviewUi ui = laidOut(sampleLandscape());
            Rectangle copyBounds = onShell(ui.copyButton, ui.shell);
            Rectangle saveBounds = onShell(ui.saveButton, ui.shell);
            Rectangle closeBounds = onShell(ui.closeButton, ui.shell);
            assertTrue(sameRow(copyBounds, saveBounds) && sameRow(saveBounds, closeBounds));
            assertTrue(copyBounds.x + copyBounds.width <= saveBounds.x);
            assertTrue(saveBounds.x + saveBounds.width <= closeBounds.x);
            assertTrue("landscape preview should be wider than the portrait minimum",
                    ui.shell.getWidth() >= 400);
        });
    }

    @Test
    public void escapeAndCopyShortcutsAreInstalled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicBoolean closed = new AtomicBoolean();
            BufferedImage image = samplePortrait();
            UiFonts.ImagePreviewUi ui = UiFonts.buildCopyableImageUi(
                    null, "", "", image, () -> closed.set(true));
            ui.layoutForPreferredSize();
            UiFonts.installImagePreviewKeys(ui.shell, ui.copyButton, image, () -> closed.set(true));

            Object escape = ui.shell.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
            assertNotNull("Esc should close the preview", escape);

            int mask = GraphicsEnvironment.isHeadless()
                    ? java.awt.event.InputEvent.CTRL_DOWN_MASK
                    : Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
            Object copy = ui.shell.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .get(KeyStroke.getKeyStroke(KeyEvent.VK_C, mask));
            assertNotNull("Cmd/Ctrl+C should copy the preview image", copy);

            ui.shell.getActionMap().get(escape).actionPerformed(null);
            assertTrue("Esc should run the close action", closed.get());
        });
    }

    @Test
    public void closeButtonRunsCloseAction() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicBoolean closed = new AtomicBoolean();
            UiFonts.ImagePreviewUi ui = UiFonts.buildCopyableImageUi(
                    null, "", "", samplePortrait(), () -> closed.set(true));
            ui.layoutForPreferredSize();
            ui.closeButton.doClick();
            assertTrue(closed.get());
        });
    }

    @Test
    public void rendersPortraitAndLandscapeScreenshots() throws Exception {
        Path screenshotDir = Files.createTempDirectory("image-preview-bar-screenshots-");
        screenshotDir.toFile().deleteOnExit();
        SwingUtilities.invokeAndWait(() -> {
            try {
                writeScreenshot(screenshotDir, laidOut(samplePortrait()), "圖片 · 言承旭", "image-preview-portrait.png");
                writeScreenshot(screenshotDir, laidOut(sampleLandscape()), "圖片 · 言承旭", "image-preview-landscape.png");
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            }
        });
        Path portrait = screenshotDir.resolve("image-preview-portrait.png");
        Path landscape = screenshotDir.resolve("image-preview-landscape.png");
        portrait.toFile().deleteOnExit();
        landscape.toFile().deleteOnExit();
        assertTrue(Files.size(portrait) > 1000);
        assertTrue(Files.size(landscape) > 1000);
    }

    private static UiFonts.ImagePreviewUi laidOut(BufferedImage image) {
        UiFonts.ImagePreviewUi ui = UiFonts.buildCopyableImageUi(
                null, "", "", image, () -> {
                });
        ui.layoutForPreferredSize();
        return ui;
    }

    private static void writeScreenshot(Path dir, UiFonts.ImagePreviewUi ui, String title, String fileName)
            throws IOException {
        int width = Math.max(1, ui.shell.getWidth());
        int height = Math.max(1, ui.shell.getHeight());
        int titleH = 22;
        BufferedImage image = new BufferedImage(width, titleH + height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            ClassicBevel.fillTitleBar(g, width, titleH);
            Font font = UiFonts.chineseBold(12);
            g.setFont(font);
            g.setColor(Color.WHITE);
            g.drawString(title, 8, 16);
            g.translate(0, titleH);
            ui.shell.paint(g);
        } finally {
            g.dispose();
        }
        ImageIO.write(image, "png", dir.resolve(fileName).toFile());
    }

    private static BufferedImage samplePortrait() {
        return sampleImage(PORTRAIT_W, PORTRAIT_H, true);
    }

    private static BufferedImage sampleLandscape() {
        return sampleImage(LANDSCAPE_W, LANDSCAPE_H, false);
    }

    private static BufferedImage sampleImage(int width, int height, boolean portrait) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            for (int y = 0; y < height; y++) {
                float t = y / (float) Math.max(1, height - 1);
                int r = (int) (70 + 80 * t);
                int green = (int) (110 + 60 * (1 - t));
                int b = (int) (150 + 40 * t);
                g.setColor(new Color(r, green, b));
                g.fillRect(0, y, width, 1);
            }
            g.setColor(new Color(250, 250, 245));
            int margin = Math.max(16, width / 18);
            g.fillRoundRect(margin, margin, width - margin * 2, height - margin * 2, 18, 18);
            g.setColor(new Color(16, 52, 166));
            g.drawRoundRect(margin, margin, width - margin * 2, height - margin * 2, 18, 18);
            if (portrait) {
                g.setColor(new Color(210, 186, 150));
                g.fillOval(width / 2 - 48, height / 5, 96, 96);
                g.setColor(new Color(80, 110, 160));
                g.fillRoundRect(width / 2 - 70, height / 2, 140, 180, 70, 70);
            } else {
                g.setColor(new Color(120, 170, 210));
                g.fillRect(0, height * 2 / 3, width, height / 3);
                g.setColor(new Color(40, 90, 60));
                g.fillPolygon(
                        new int[] {width / 8, width / 3, width / 2},
                        new int[] {height * 2 / 3, height / 4, height * 2 / 3},
                        3);
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private static Rectangle onShell(Component component, Container shell) {
        Point p = SwingUtilities.convertPoint(component.getParent(), component.getLocation(), shell);
        return new Rectangle(p.x, p.y, component.getWidth(), component.getHeight());
    }

    private static boolean sameRow(Rectangle a, Rectangle b) {
        int aMid = a.y + a.height / 2;
        int bMid = b.y + b.height / 2;
        return Math.abs(aMid - bMid) <= 4;
    }
}
