package com.example.pet;

import com.example.ui.UiFonts;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * #1162：養成小卡「精神」必須畫出數字與可見填色，局部 clip 切在舊 STATUS_BLOCK
 * 邊界時下方按鈕與精神數字仍在。
 */
public class Issue1162PetMenuStatusPaintTest {

    @Test
    public void fullBoundsExpandsOnceComponentHasSize() {
        int[] full = PetMenuRepaint.fullBounds(224, 304, 0, 12, 40, 58);
        assertEquals(0, full[0]);
        assertEquals(0, full[1]);
        assertEquals(224, full[2]);
        assertEquals(304, full[3]);
        int[] pending = PetMenuRepaint.fullBounds(0, 0, 3, 4, 5, 6);
        assertEquals(3, pending[0]);
        assertEquals(4, pending[1]);
        assertEquals(5, pending[2]);
        assertEquals(6, pending[3]);
    }

    @Test
    public void minEnergyStillHasFillWidth() {
        assertTrue(PetContextMenu.barFillWidth(128, DesktopPetCare.MIN) >= 2);
        assertEquals(128, PetContextMenu.barFillWidth(128, DesktopPetCare.MAX));
        assertEquals(0, PetContextMenu.barFillWidth(128, 0));
        assertEquals(0, PetContextMenu.barFillWidth(0, 50));
    }

    @Test
    public void statusBlockLeavesMarginUnderThirdRow() throws Exception {
        AtomicReference<Integer> needed = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            Font font = UiFonts.chinesePlain(11);
            BufferedImage probe = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = probe.createGraphics();
            try {
                g.setFont(font);
                FontMetrics metrics = g.getFontMetrics();
                int rows = PetContextMenu.PAD_TOP
                        + metrics.getAscent()
                        + 2 * 15
                        + metrics.getDescent()
                        + 8;
                needed.set(rows);
            } finally {
                g.dispose();
            }
        });
        assertTrue(
                "STATUS_BLOCK=" + PetContextMenu.STATUS_BLOCK + " needed=" + needed.get(),
                PetContextMenu.STATUS_BLOCK >= needed.get());
        assertTrue(
                "新的狀態列高度必須明顯高於舊的 58，才不會讓精神數字貼在裁切邊上",
                PetContextMenu.STATUS_BLOCK > PetContextMenu.LEGACY_STATUS_BLOCK);
    }

    @Test
    public void energyAtMinShowsNumberFillAndButtons() throws Exception {
        BufferedImage image = paintMenu(100, 98, DesktopPetCare.MIN, null);
        maybeWrite(image, "after-energy-min.png");
        assertStatusAndButtons(image, "精神下限");
        assertEnergyFill(image, "精神下限");
    }

    @Test
    public void energyAtMaxShowsNumberFillAndButtons() throws Exception {
        BufferedImage image = paintMenu(100, 98, DesktopPetCare.MAX, null);
        maybeWrite(image, "after-energy-max.png");
        assertStatusAndButtons(image, "精神滿分");
        assertEnergyFill(image, "精神滿分");
    }

    @Test
    public void legacyStatusBlockClipStillPaintsNumberAndButtons() throws Exception {
        Rectangle clip = new Rectangle(0, 0, 400, PetContextMenu.LEGACY_STATUS_BLOCK);
        BufferedImage image = paintMenu(100, 98, DesktopPetCare.MIN, clip);
        maybeWrite(image, "after-legacy-clip.png");
        assertStatusAndButtons(image, "舊 STATUS_BLOCK 局部 clip");
        assertEnergyFill(image, "舊 STATUS_BLOCK 局部 clip");
    }

    @Test
    public void menuWindowContentPaneIsPaintingOrigin() {
        PetMenuRepaint.Layer layer = new PetMenuRepaint.Layer();
        assertTrue(layer.isPaintingOrigin());
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return;
        }
        JWindow window = PetMenuRepaint.newMenuWindow(null);
        try {
            assertTrue(window.getContentPane() instanceof PetMenuRepaint.Layer);
            assertTrue(((PetMenuRepaint.Layer) window.getContentPane()).isPaintingOrigin());
        } finally {
            window.dispose();
        }
    }

    private static BufferedImage paintMenu(int hunger, int mood, int energy, Rectangle clip)
            throws Exception {
        long t = 1_700_000_000_000L;
        DesktopPetCare care = new DesktopPetCare(() -> t);
        care.setEnabled(true, t);
        care.restore(new DesktopPetCare.Snapshot(
                hunger, mood, energy, t, 0L, 0L, 0L, t, t, true, false));
        AtomicReference<BufferedImage> shot = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            UiFonts.chinesePlain(13);
            PetContextMenu menu = PetContextMenu.build(
                    true, false, false, care, t, noopListener());
            assertEquals(hunger, menu.statusHunger());
            assertEquals(mood, menu.statusMood());
            assertEquals(energy, menu.statusEnergy());
            Dimension size = menu.getPreferredSize();
            menu.setSize(size);
            menu.doLayout();
            BufferedImage image = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            try {
                if (clip != null) {
                    g.setClip(clip);
                }
                menu.paint(g);
            } finally {
                g.dispose();
            }
            shot.set(image);
        });
        return shot.get();
    }

    private static void assertStatusAndButtons(BufferedImage image, String label) {
        assertTrue(label + " 應畫出飽足數字", hasInk(image, valueBand(0)));
        assertTrue(label + " 應畫出心情數字", hasInk(image, valueBand(1)));
        assertTrue(label + " 應畫出精神數字", hasInk(image, valueBand(2)));
        assertTrue(label + " 應畫出飽足標籤", hasInk(image, labelBand(0)));
        assertTrue(label + " 應畫出心情標籤", hasInk(image, labelBand(1)));
        assertTrue(label + " 應畫出精神標籤", hasInk(image, labelBand(2)));
        assertTrue(label + " 應畫出操控模式", hasInk(image, rowBand(0)));
        assertTrue(label + " 應畫出餵食", hasInk(image, rowBand(1)));
        assertTrue(label + " 應畫出摸頭", hasInk(image, rowBand(2)));
        assertTrue(label + " 應畫出玩耍", hasInk(image, rowBand(3)));
        assertTrue(label + " 應畫出顯示除錯", hasInk(image, rowBand(4)));
    }

    private static void assertEnergyFill(BufferedImage image, String label) {
        Rectangle bar = energyBarBand();
        int fillRgb = PetContextMenu.BAR_ENERGY.getRGB() | 0xff000000;
        int hits = 0;
        int top = Math.max(0, bar.y);
        int bottom = Math.min(image.getHeight(), bar.y + bar.height);
        int left = Math.max(0, bar.x);
        int right = Math.min(image.getWidth(), bar.x + bar.width);
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                if (colorDistance(image.getRGB(x, y), fillRgb) <= 40) {
                    hits++;
                }
            }
        }
        assertTrue(label + " 精神軌道應有可見填色（hits=" + hits + "）", hits >= 8);
    }

    private static boolean hasInk(BufferedImage image, Rectangle area) {
        int bgLum = luminance(PetContextMenu.BG.getRGB());
        int top = Math.max(0, area.y);
        int bottom = Math.min(image.getHeight(), area.y + area.height);
        int left = Math.max(0, area.x);
        int right = Math.min(image.getWidth(), area.x + area.width);
        int hits = 0;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int rgb = image.getRGB(x, y);
                if (((rgb >> 24) & 0xff) < 128) {
                    continue;
                }
                if (bgLum - luminance(rgb) >= 30) {
                    hits++;
                }
            }
        }
        return hits >= 8;
    }

    private static Rectangle labelBand(int index) {
        int y = PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_TOP + index * 15;
        return new Rectangle(
                PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_H,
                y - 2,
                PetContextMenu.LABEL_COL,
                16);
    }

    private static Rectangle valueBand(int index) {
        int y = PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_TOP + index * 15;
        int right = PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_H
                + (PetContextMenu.WIDTH - PetContextMenu.PAD_H * 2);
        return new Rectangle(right - PetContextMenu.VALUE_COL, y - 2, PetContextMenu.VALUE_COL + 2, 16);
    }

    private static Rectangle energyBarBand() {
        // 精神列 baseline ≈ PAD_TOP + ascent + 2*gap；軌道在 baseline 上方，這裡用寬帶避免字型微差。
        int y = PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_TOP + 2 * 15;
        int x = PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_H + PetContextMenu.LABEL_COL;
        int w = Math.max(24, PetContextMenu.WIDTH - PetContextMenu.PAD_H * 2 - PetContextMenu.LABEL_COL - PetContextMenu.VALUE_COL);
        return new Rectangle(x, y - 4, w, 28);
    }

    private static Rectangle rowBand(int index) {
        int y = PetContextMenu.SHADOW_PAD + PetContextMenu.STATUS_BLOCK + PetContextMenu.SEP_H;
        int[] sepsBefore = {1, 2, 2, 2, 3};
        y += sepsBefore[index] * PetContextMenu.SEP_H + index * PetContextMenu.ROW_H;
        return new Rectangle(
                PetContextMenu.SHADOW_PAD + PetContextMenu.PAD_H,
                y + 4,
                PetContextMenu.WIDTH - PetContextMenu.PAD_H * 2,
                PetContextMenu.ROW_H - 8);
    }

    private static void maybeWrite(BufferedImage image, String name) throws Exception {
        String shotDir = System.getProperty("pet.menu.shotDir");
        if (shotDir == null || shotDir.isBlank()) {
            return;
        }
        Path dir = Path.of(shotDir);
        Files.createDirectories(dir);
        ImageIO.write(image, "png", dir.resolve(name).toFile());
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
