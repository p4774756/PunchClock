package com.example.ui.hud;

import com.example.service.HomeIllustrationLibrary;
import com.example.ui.AppBranding;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * #1394 在 Xvfb 上模擬拖曳縮放首頁，量測每一步 EDT 卡多久、減色抖色重算幾次。
 * 預設不跑；加 -Dissue1394.lib=&lt;插圖資料夾&gt; 才執行，截圖寫到 -Dissue1394.shots。
 */
public class Issue1394ResizeMeasureTest {

    @Test(timeout = 180000)
    public void dragResizeHome() throws Exception {
        String lib = System.getProperty("issue1394.lib");
        Assume.assumeTrue("needs -Dissue1394.lib", lib != null && !lib.isEmpty());
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        Path shots = Paths.get(System.getProperty("issue1394.shots", "target/shots-1394"));
        String tag = System.getProperty("issue1394.tag", "run");
        Files.createDirectories(shots);

        JFrame[] holder = new JFrame[1];
        AnimeShell[] shell = new AnimeShell[1];
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame(AppBranding.DISPLAY_NAME);
            holder[0] = frame;
            WindowChrome.install(frame, AppBranding.DISPLAY_NAME, null,
                    new Font(Font.SANS_SERIF, Font.BOLD, 13), new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            JTabbedPane tabs = new JTabbedPane();
            tabs.addTab("排程", new JPanel());
            tabs.addTab("設定", new JPanel());
            shell[0] = new AnimeShell(null, tabs);
            WindowChrome.bodyOf(frame).add(shell[0]);
            WindowChrome.setFramePortrait(frame, new HomePortrait(shell[0]));
            shell[0].configureHomeIllustrations(new HomeIllustrationLibrary(Paths.get(lib)), 600, false);
            shell[0].showHome();
            frame.setSize(1000, 720);
            frame.setLocation(40, 40);
            frame.setVisible(true);
        });
        try {
            Thread.sleep(800);
            SwingUtilities.invokeAndWait(() -> shell[0].awaitHomeAlbumForTests());
            Thread.sleep(500);
            idle();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    BufferedImage off = new BufferedImage(shell[0].getWidth(), shell[0].getHeight(), BufferedImage.TYPE_INT_RGB);
                    java.awt.Graphics2D og = off.createGraphics();
                    shell[0].paint(og);
                    og.dispose();
                    ImageIO.write(off, "png", shots.resolve(tag + "-offscreen.png").toFile());
                } catch (Exception ex) { throw new RuntimeException(ex); }
            });
            shot(holder[0], shots.resolve(tag + "-home-1000x720.png"));
            int missesBefore = lowFiMisses(shell[0]);
            long t0 = System.nanoTime();
            long worst = 0;
            int steps = 0;
            // 模擬從 1000x720 拖到 1400x900 再拖回 820x640，每步 6px。
            int[][] legs = {{1000, 720, 1400, 900}, {1400, 900, 820, 640}};
            for (int[] leg : legs) {
                int n = Math.max(Math.abs(leg[2] - leg[0]), Math.abs(leg[3] - leg[1])) / 6;
                for (int i = 1; i <= n; i++) {
                    int w = leg[0] + (leg[2] - leg[0]) * i / n;
                    int h = leg[1] + (leg[3] - leg[1]) * i / n;
                    long s = System.nanoTime();
                    SwingUtilities.invokeAndWait(() -> holder[0].setSize(w, h));
                    idle();
                    long d = System.nanoTime() - s;
                    worst = Math.max(worst, d);
                    steps++;
                    if (steps % 40 == 0) {
                        Thread.sleep(0);
                    }
                }
            }
            long total = System.nanoTime() - t0;
            Thread.sleep(700);
            idle();
            int missesAfterDrag = lowFiMisses(shell[0]);
            System.out.println("1394-MEASURE " + tag + " steps=" + steps
                    + " totalMs=" + total / 1_000_000 + " avgMs=" + total / 1_000_000 / Math.max(1, steps)
                    + " worstStepMs=" + worst / 1_000_000
                    + " ditherRecompute=" + (missesAfterDrag - missesBefore) + " staleDrawn=" + stale(shell[0]));
            shot(holder[0], shots.resolve(tag + "-home-820x640.png"));
            SwingUtilities.invokeAndWait(() -> holder[0].setSize(1200, 800));
            Thread.sleep(700);
            idle();
            shot(holder[0], shots.resolve(tag + "-home-1200x800.png"));
            SwingUtilities.invokeAndWait(() -> shell[0].openTab(1));
            Thread.sleep(300);
            idle();
            shot(holder[0], shots.resolve(tag + "-tab-1200x800.png"));
        } finally {
            SwingUtilities.invokeAndWait(() -> holder[0].dispose());
        }
    }

    private static int lowFiMisses(AnimeShell s) throws Exception {
        int[] r = new int[1];
        SwingUtilities.invokeAndWait(() -> r[0] = s.lowFiMissesForTests());
        return r[0];
    }

    private static int stale(AnimeShell s) throws Exception {
        int[] r = new int[1];
        SwingUtilities.invokeAndWait(() -> r[0] = s.lowFiStaleServedForTests());
        return r[0];
    }

    private static void idle() throws Exception {
        for (int i = 0; i < 3; i++) {
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    private static void shot(JFrame f, Path out) throws Exception {
        Rectangle[] r = new Rectangle[1];
        SwingUtilities.invokeAndWait(() -> r[0] = new Rectangle(f.getLocationOnScreen(), f.getSize()));
        BufferedImage img = new java.awt.Robot().createScreenCapture(r[0]);
        ImageIO.write(img, "png", out.toFile());
    }
}
