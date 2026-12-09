package com.example.ui.hud;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import java.awt.Rectangle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class Issue865HomeAlbumTest {

    @Test
    public void albumOnShowsFirstThenNextAfterCycle() throws Exception {
        Path dir = Files.createTempDirectory("pc865-album");
        try {
            writeSolidPng(dir.resolve("a-red.png"), Color.RED);
            writeSolidPng(dir.resolve("b-blue.png"), Color.BLUE);
            var lib = HomeIllustrationTestLibs.from(dir);
            SwingUtilities.invokeAndWait(() -> {
                AnimeShell shell = shellHome(380, 520);
                shell.showHome();
                shell.configureHomeIllustrations(lib, false);
                shell.awaitHomeAlbumForTests();
                shell.doLayout();
                assertTrue(shell.homeAlbumActiveForTests());
                assertTrue(isMostlyRed(shell.paintHomeFrameForTests()));
                shell.cycleHomeDisplay();
                shell.settleHomeAlbumForTests();
                assertTrue(isMostlyBlue(shell.paintHomeFrameForTests()));
            });
        } finally {
            deleteTree(dir);
        }
    }

    @Test
    public void noDownloadedIllustrationsShowsPlainBackground() throws Exception {
        Path broken = Files.createTempDirectory("pc865-broken");
        try {
            Files.write(broken.resolve("bad.jpg"), new byte[] {1, 2, 3, 4});
            var brokenLib = HomeIllustrationTestLibs.from(broken);
            var emptyLib = HomeIllustrationTestLibs.empty();
            SwingUtilities.invokeAndWait(() -> {
                AnimeShell shell = shellHome(380, 520);
                shell.showHome();
                shell.configureHomeIllustrations(emptyLib, false);
                shell.awaitHomeAlbumForTests();
                assertFalse(shell.homeAlbumActiveForTests());
                assertTrue(isPlainBackground(shell.paintHomeFrameForTests()));
                assertFalse("沒有插圖時不顯示換圖鈕", shell.swapIllustrationButtonForTests().isVisible());

                shell.configureHomeIllustrations(brokenLib, false);
                shell.awaitHomeAlbumForTests();
                assertFalse(shell.homeAlbumActiveForTests());
                assertTrue(isPlainBackground(shell.paintHomeFrameForTests()));
            });
        } finally {
            deleteTree(broken);
        }
    }

    @Test
    public void noAutoRotateEvenAfterWaiting() throws Exception {
        // #1621 不定時自動換圖：放著不動，插圖不變。
        Path dir = Files.createTempDirectory("pc1621-still");
        try {
            writeSolidPng(dir.resolve("a-red.png"), Color.RED);
            writeSolidPng(dir.resolve("b-blue.png"), Color.BLUE);
            var lib = HomeIllustrationTestLibs.from(dir);
            AnimeShell[] holder = new AnimeShell[1];
            SwingUtilities.invokeAndWait(() -> {
                holder[0] = shellHome(380, 520);
                holder[0].showHome();
                holder[0].configureHomeIllustrations(lib, false);
                holder[0].awaitHomeAlbumForTests();
                assertEquals("a-red", holder[0].currentHomeIllustrationId());
            });
            Thread.sleep(1500);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("a-red", holder[0].currentHomeIllustrationId());
                holder[0].settleHomeAlbumForTests();
                assertTrue(isMostlyRed(holder[0].paintHomeFrameForTests()));
            });
        } finally {
            deleteTree(dir);
        }
    }

    @Test
    public void reopenShowsLastSwappedIllustrationAndFallsBackWhenGone() throws Exception {
        // #1621 按換圖會換並記住；「重開」（新的 shell＋記住的 id）顯示同一張；那張被刪了才回第一張。
        Path dir = Files.createTempDirectory("pc1621-last");
        try {
            writeSolidPng(dir.resolve("a-red.png"), Color.RED);
            writeSolidPng(dir.resolve("b-blue.png"), Color.BLUE);
            writeSolidPng(dir.resolve("c-green.png"), Color.GREEN);
            var lib = HomeIllustrationTestLibs.from(dir);
            SwingUtilities.invokeAndWait(() -> {
                AnimeShell shell = shellHome(380, 520);
                shell.showHome();
                shell.configureHomeIllustrations(lib, false);
                shell.awaitHomeAlbumForTests();
                assertEquals("a-red", shell.currentHomeIllustrationId());
                assertTrue(shell.cycleHomeDisplay());
                String remembered = shell.currentHomeIllustrationId();
                assertEquals("b-blue", remembered);

                // 圖庫重新載入（例如新下載一張）也維持目前這張
                shell.configureHomeIllustrations(lib, false);
                shell.awaitHomeAlbumForTests();
                assertEquals("b-blue", shell.currentHomeIllustrationId());

                AnimeShell reopened = shellHome(380, 520);
                reopened.showHome();
                reopened.setPreferredHomeIllustration(remembered);
                reopened.configureHomeIllustrations(lib, false);
                reopened.awaitHomeAlbumForTests();
                reopened.doLayout();
                assertEquals("b-blue", reopened.currentHomeIllustrationId());
                assertTrue(isMostlyBlue(reopened.paintHomeFrameForTests()));

                AnimeShell gone = shellHome(380, 520);
                gone.showHome();
                gone.setPreferredHomeIllustration("deleted-one");
                gone.configureHomeIllustrations(lib, false);
                gone.awaitHomeAlbumForTests();
                assertEquals("a-red", gone.currentHomeIllustrationId());
            });
        } finally {
            deleteTree(dir);
        }
    }

    @Test
    public void randomSwapAlwaysPicksAnotherAndRemembersIt() throws Exception {
        Path dir = Files.createTempDirectory("pc1621-random");
        try {
            writeSolidPng(dir.resolve("one.png"), Color.ORANGE);
            writeSolidPng(dir.resolve("two.png"), Color.CYAN);
            writeSolidPng(dir.resolve("three.png"), Color.MAGENTA);
            var lib = HomeIllustrationTestLibs.from(dir);
            SwingUtilities.invokeAndWait(() -> {
                HomeAlbumSlideshow slideshow = new HomeAlbumSlideshow(() -> { }, () -> 40, true);
                slideshow.configure(true, lib, true);
                slideshow.reload();
                slideshow.awaitReloadForTests(4000);
                for (int i = 0; i < 10; i++) {
                    String before = slideshow.currentId();
                    assertTrue(slideshow.cycleNext());
                    assertNotEquals(before, slideshow.currentId());
                    assertEquals(slideshow.currentId(), slideshow.preferredId());
                }
            });
        } finally {
            deleteTree(dir);
        }
    }

    private static AnimeShell shellHome(int w, int h) {
        AnimeShell shell = new AnimeShell(null, new JTabbedPane());
        shell.setSize(w, h);
        return shell;
    }

    private static void writeSolidPng(Path file, Color color) throws IOException {
        writeSolidPng(file, 400, 300, color);
    }

    private static void writeSolidPng(Path file, int w, int h, Color color) throws IOException {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ImageIO.write(img, "png", file.toFile());
    }

    private static void assertRectsClose(Rectangle expected, Rectangle actual, int tolerancePx) {
        assertTrue("x", Math.abs(expected.x - actual.x) <= tolerancePx);
        assertTrue("y", Math.abs(expected.y - actual.y) <= tolerancePx);
        assertTrue("width", Math.abs(expected.width - actual.width) <= tolerancePx);
        assertTrue("height", Math.abs(expected.height - actual.height) <= tolerancePx);
    }

    private static boolean isMostlyRed(BufferedImage frame) {
        return dominantHue(frame) == Dominant.RED;
    }

    private static boolean isMostlyBlue(BufferedImage frame) {
        return dominantHue(frame) == Dominant.BLUE;
    }

    private enum Dominant { RED, BLUE, OTHER }

    private static Dominant dominantHue(BufferedImage frame) {
        int tab = ShellDimensions.TAB_BAR_HEIGHT;
        int x0 = frame.getWidth() / 4;
        int y0 = frame.getHeight() / 8;
        int x1 = frame.getWidth() * 3 / 4;
        int y1 = Math.max(y0 + 8, frame.getHeight() - tab - 8);
        long r = 0;
        long b = 0;
        int n = 0;
        for (int y = y0; y < y1; y += 4) {
            for (int x = x0; x < x1; x += 4) {
                int rgb = frame.getRGB(x, y);
                r += (rgb >> 16) & 0xFF;
                b += rgb & 0xFF;
                n++;
            }
        }
        if (n == 0) {
            return Dominant.OTHER;
        }
        r /= n;
        b /= n;
        if (r > 90 && r > b + 25) {
            return Dominant.RED;
        }
        if (b > 90 && b > r + 25) {
            return Dominant.BLUE;
        }
        return Dominant.OTHER;
    }

    private static boolean isPlainBackground(BufferedImage frame) {
        int rgb = frame.getRGB(frame.getWidth() / 2, frame.getHeight() / 3) & 0xFFFFFF;
        return rgb == (AnimeShell.EMPTY_HOME_BACKGROUND.getRGB() & 0xFFFFFF);
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            walk.sorted((a, b) -> b.compareTo(a))
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                            // temp cleanup best-effort
                        }
                    });
        }
    }
}
