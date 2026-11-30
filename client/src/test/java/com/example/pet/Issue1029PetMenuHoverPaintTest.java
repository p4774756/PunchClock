package com.example.pet;

import com.example.ui.UiFonts;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1029：養成面板在 macOS 透明視窗上滑鼠移入後不可變空白；
 * 再右鍵萌寵應關掉面板，而不是被「點外面」先關再打開。
 */
public class Issue1029PetMenuHoverPaintTest {

    @Test
    public void menuStaysFilledAfterHoverAndPartialClipRepaint() throws Exception {
        long t = 1_700_000_000_000L;
        DesktopPetCare care = new DesktopPetCare(() -> t);
        care.setEnabled(true, t);
        care.restore(new DesktopPetCare.Snapshot(
                49, 30, 5, t, 0L, 0L, 0L, t, t, true, false));
        AtomicReference<PetContextMenu> menuRef = new AtomicReference<>();
        AtomicReference<BufferedImage> beforeHover = new AtomicReference<>();
        AtomicReference<BufferedImage> afterHover = new AtomicReference<>();
        AtomicReference<BufferedImage> afterClip = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            UiFonts.chinesePlain(13);
            PetContextMenu menu = PetContextMenu.build(
                    true, false, false, care, t, noopListener());
            Dimension size = menu.getPreferredSize();
            menu.setSize(size);
            menu.doLayout();
            menuRef.set(menu);
            beforeHover.set(paint(menu, null));
            int feedY = feedRowCenterY();
            menu.dispatchEvent(new MouseEvent(
                    menu, MouseEvent.MOUSE_MOVED, t, 0,
                    PetContextMenu.SHADOW_PAD + 40, feedY,
                    PetContextMenu.SHADOW_PAD + 40, feedY,
                    0, false, MouseEvent.NOBUTTON));
            afterHover.set(paint(menu, null));
            int clipH = PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_TOP + 16;
            afterClip.set(paint(menu, new Rectangle(0, 0, size.width, clipH)));
        });
        PetContextMenu menu = menuRef.get();
        assertNotNull(menu);
        assertFilled(beforeHover.get(), "before hover");
        assertFilled(afterHover.get(), "after hover");
        assertFilled(afterClip.get(), "after partial clip");
        assertHoverHighlight(afterHover.get());

        String shotDir = System.getProperty("pet.menu.shotDir");
        if (shotDir != null && !shotDir.isBlank()) {
            Path dir = Path.of(shotDir);
            Files.createDirectories(dir);
            ImageIO.write(beforeHover.get(), "png", dir.resolve("after-full.png").toFile());
            ImageIO.write(afterHover.get(), "png", dir.resolve("after-hover.png").toFile());
            ImageIO.write(afterClip.get(), "png", dir.resolve("after-hover-clip.png").toFile());
        }
    }

    @Test
    public void rightClickOnPetTogglesInsteadOfReopening() {
        assertFalse(
                "點在萌寵上不可被全域 listener 當成外面先關",
                PetMenuDismiss.shouldCloseOnOutsideClick(true, false, false, true));
        assertTrue(
                "點在桌面或其他地方仍要關",
                PetMenuDismiss.shouldCloseOnOutsideClick(true, false, false, false));
        assertTrue(PetMenuDismiss.shouldCloseOnToggle(true));
        assertFalse(PetMenuDismiss.shouldCloseOnToggle(false));
    }

    private static void assertFilled(BufferedImage image, String label) {
        assertNotNull(label, image);
        assertTrue(label + " 應畫出飽足", hasInk(image, statusBand(0)));
        assertTrue(label + " 應畫出心情", hasInk(image, statusBand(1)));
        assertTrue(label + " 應畫出精神", hasInk(image, statusBand(2)));
        assertTrue(label + " 應畫出操控模式", hasInk(image, rowBand(0)));
        assertTrue(label + " 應畫出餵食", hasInk(image, rowBand(1)));
        assertTrue(label + " 應畫出摸頭", hasInk(image, rowBand(2)));
        assertTrue(label + " 應畫出玩耍", hasInk(image, rowBand(3)));
        assertTrue(label + " 應畫出顯示除錯", hasInk(image, rowBand(4)));
    }

    private static void assertHoverHighlight(BufferedImage image) {
        Rectangle feed = rowBand(1);
        int hoverRgb = PetContextMenu.HOVER.getRGB() | 0xff000000;
        int hits = 0;
        int top = Math.max(0, feed.y);
        int bottom = Math.min(image.getHeight(), feed.y + feed.height);
        int left = Math.max(0, feed.x);
        int right = Math.min(image.getWidth(), feed.x + feed.width);
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int rgb = image.getRGB(x, y);
                if (((rgb >> 24) & 0xff) < 128) {
                    continue;
                }
                if (colorDistance(rgb, hoverRgb) <= 24) {
                    hits++;
                }
            }
        }
        assertTrue("滑鼠移到餵食列後應出現粉紅色高亮", hits >= 40);
    }

    private static boolean hasInk(BufferedImage image, Rectangle area) {
        int bgLum = luminance(PetContextMenu.BG.getRGB());
        int top = Math.max(0, area.y);
        int bottom = Math.min(image.getHeight(), area.y + area.height);
        int left = Math.max(0, area.x);
        int right = Math.min(image.getWidth(), area.x + area.width);
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int rgb = image.getRGB(x, y);
                if (((rgb >> 24) & 0xff) < 128) {
                    continue;
                }
                if (bgLum - luminance(rgb) >= 35) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Rectangle statusBand(int index) {
        int y = PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_TOP + index * 15;
        return new Rectangle(
                PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_H,
                y - 2,
                PetContextMenu.WIDTH - PetContextMenu.PAD_H * 2,
                14);
    }

    private static Rectangle rowBand(int index) {
        int y = PetContextMenu.SHADOW_PAD + PetContextMenu.STATUS_BLOCK + PetContextMenu.SEP_H;
        // control 前有分隔線，第一個養成項前也有，除錯前也有
        int[] sepsBefore = {1, 2, 2, 2, 3};
        y += sepsBefore[index] * PetContextMenu.SEP_H + index * PetContextMenu.ROW_H;
        return new Rectangle(
                PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_H,
                y + 4,
                PetContextMenu.WIDTH - PetContextMenu.PAD_H * 2,
                PetContextMenu.ROW_H - 8);
    }

    private static int feedRowCenterY() {
        Rectangle feed = rowBand(1);
        return feed.y + feed.height / 2;
    }

    private static int luminance(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }

    private static int colorDistance(int a, int b) {
        int dr = ((a >> 16) & 0xff) - ((b >> 16) & 0xff);
        int dg = ((a >> 8) & 0xff) - ((b >> 8) & 0xff);
        int db = (a & 0xff) - (b & 0xff);
        return Math.abs(dr) + Math.abs(dg) + Math.abs(db);
    }

    private static BufferedImage paint(PetContextMenu menu, Rectangle clip) {
        Dimension size = menu.getSize();
        BufferedImage img = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setBackground(new Color(0, 0, 0, 0));
            g.clearRect(0, 0, size.width, size.height);
            if (clip != null) {
                g.setClip(clip);
            }
            menu.paint(g);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static PetContextMenu.Listener noopListener() {
        return new PetContextMenu.Listener() {
            @Override
            public void onToggleControl(boolean enable) {
            }

            @Override
            public void onCare(DesktopPetCare.Action action, DesktopPetAnimation.Mode mode) {
            }

            @Override
            public void onToggleDebug() {
            }

            @Override
            public void onDismiss() {
            }
        };
    }
}
