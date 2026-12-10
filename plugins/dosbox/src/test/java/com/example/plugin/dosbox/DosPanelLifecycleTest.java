package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 面板建立、掛載、真的開機跑一支 .COM、暫停不吃 CPU、結束後執行緒與類別載入器都放掉。
 * 設了 {@code -Ddosbox.shots=<資料夾>} 時順便輸出驗證截圖。
 */
public class DosPanelLifecycleTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static <T> T onEdt(java.util.concurrent.Callable<T> c) throws Exception {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                out.set(c.call());
            } catch (Exception e) {
                err.set(e);
            }
        });
        if (err.get() != null) {
            throw err.get();
        }
        return out.get();
    }

    private static Thread dosThread() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().equals("syshelper-dos") && t.isAlive()).findFirst().orElse(null);
    }

    private static BufferedImage render(java.awt.Component c) {
        BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.printAll(g);
        g.dispose();
        return img;
    }

    private static void layout(java.awt.Container c) {
        c.doLayout();
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof java.awt.Container) {
                layout((java.awt.Container) k);
            }
        }
    }

    private static int brightPixels(BufferedImage img, java.awt.Rectangle r) {
        int n = 0;
        for (int y = r.y; y < r.y + r.height; y++) {
            for (int x = r.x; x < r.x + r.width; x++) {
                int rgb = img.getRGB(x, y);
                if (((rgb >> 16) & 0xFF) > 0x80 || ((rgb >> 8) & 0xFF) > 0x80 || (rgb & 0xFF) > 0x80) {
                    n++;
                }
            }
        }
        return n;
    }

    @Test
    public void createsMutedIdlePanelAndMountsFolder() throws Exception {
        Path games = tmp.newFolder("games").toPath();
        Files.write(games.resolve("HELLO.COM"), TestSupport.helloCom("HI"));
        Files.write(games.resolve("NOTES.TXT"), new byte[] {1});
        Path data = tmp.newFolder("data").toPath();
        DosPanel panel = onEdt(() -> new DosPanel(data, PluginSettings.inDir(data), s -> { }, TestSupport.SYNC));
        onEdt(() -> {
            assertFalse("預設靜音", panel.soundEnabled());
            assertNull(panel.session());
            assertTrue(panel.isHostPaused());
            panel.mountFolder(games, true);
            assertEquals(games, panel.mountDir());
            assertEquals(Arrays.asList("HELLO.COM"), Arrays.asList(panel.programs().toArray()));
            assertEquals(games.toAbsolutePath().toString(), PluginSettings.inDir(data).getString(DosPanel.KEY_SOURCE, ""));
            panel.dispose();
            return null;
        });
        // 下次開啟記得上次的資料夾
        DosPanel again = onEdt(() -> new DosPanel(data, PluginSettings.inDir(data), s -> { }, TestSupport.SYNC));
        onEdt(() -> {
            assertEquals(games, again.mountDir());
            again.dispose();
            return null;
        });
    }

    @Test
    public void bootsRunsProgramPausesAndReleasesEverything() throws Exception {
        Path games = tmp.newFolder("games").toPath();
        Files.write(games.resolve("HELLO.COM"), TestSupport.helloCom("HELLO FROM SYSHELPER DOS"));
        Path data = tmp.newFolder("data").toPath();
        DosPanel panel = onEdt(() -> {
            DosPanel p = new DosPanel(data, PluginSettings.inDir(data), s -> { }, TestSupport.SYNC);
            p.setSize(new Dimension(960, 560));
            layout(p);
            p.mountFolder(games, false);
            return p;
        });
        assertNull("開機前沒有模擬器執行緒", dosThread());
        onEdt(() -> {
            panel.launch("HELLO.COM");
            return null;
        });
        EngineLoader.Session session = onEdt(panel::session);
        assertNotNull(session);
        // 面板不在畫面上（測試裡沒有視窗）就是「分頁看不到」：開機後應該立刻停住。
        assertTrue(session.engine.isPaused());
        onEdt(() -> {
            session.engine.setPaused(false);
            return null;
        });

        long deadline = System.currentTimeMillis() + 60_000;
        BufferedImage shot = null;
        DosScreen screen = panel.screen();
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(500);
            Dimension s = session.engine.screenSize();
            if (s != null) {
                shot = onEdt(() -> render(panel));
                java.awt.Rectangle vp = onEdt(screen::viewport);
                java.awt.Rectangle inPanel = SwingUtilities.convertRectangle(screen, vp, panel);
                if (brightPixels(shot, inPanel) > 400) {
                    break;
                }
            }
        }
        assertNotNull("DOS 畫面沒出來", session.engine.screenSize());
        Thread t = dosThread();
        assertNotNull(t);
        assertTrue(t.isDaemon());

        String shots = System.getProperty("dosbox.shots");
        if (shots != null && shot != null) {
            Files.createDirectories(Paths.get(shots));
            ImageIO.write(shot, "png", Paths.get(shots, "dosbox-panel-running.png").toFile());
        }

        // 鍵盤：在 C:\> 打 DIR＋Enter，畫面要有變化
        BufferedImage before = onEdt(() -> render(panel));
        for (int code : new int[] {java.awt.event.KeyEvent.VK_D, java.awt.event.KeyEvent.VK_I,
                java.awt.event.KeyEvent.VK_R, java.awt.event.KeyEvent.VK_ENTER}) {
            long now = System.currentTimeMillis();
            session.engine.key(new java.awt.event.KeyEvent(screen, java.awt.event.KeyEvent.KEY_PRESSED, now, 0, code,
                    java.awt.event.KeyEvent.CHAR_UNDEFINED));
            Thread.sleep(60);
            session.engine.key(new java.awt.event.KeyEvent(screen, java.awt.event.KeyEvent.KEY_RELEASED, now + 50, 0, code,
                    java.awt.event.KeyEvent.CHAR_UNDEFINED));
            Thread.sleep(60);
        }
        boolean changed = false;
        BufferedImage after = before;
        for (int i = 0; i < 20 && !changed; i++) {
            Thread.sleep(250);
            after = onEdt(() -> render(panel));
            changed = !sameImage(before, after);
        }
        assertTrue("打字後 DOS 畫面沒變", changed);
        if (shots != null) {
            ImageIO.write(after, "png", Paths.get(shots, "dosbox-panel-dir.png").toFile());
        }

        // 暫停：模擬器執行緒停在等待，不再跑 CPU
        session.engine.setPaused(true);
        Thread.sleep(800);
        Thread.State st = t.getState();
        assertTrue("暫停時應該在等待：" + st, st == Thread.State.TIMED_WAITING || st == Thread.State.WAITING);
        long cpu1 = cpuTime(t);
        Thread.sleep(600);
        long cpu2 = cpuTime(t);
        if (cpu1 >= 0 && cpu2 >= 0) {
            assertTrue("暫停時 CPU 時間不該一直增加：" + (cpu2 - cpu1), cpu2 - cpu1 < 50_000_000L);
        }

        // 外掛停止：結束執行緒、放掉類別載入器
        onEdt(() -> {
            panel.dispose();
            return null;
        });
        t.join(5000);
        assertFalse("結束後執行緒要停掉", t.isAlive());
        assertNull(onEdt(panel::session));
        assertNull(screen.engine());

        if (shots != null) {
            BufferedImage idle = onEdt(() -> render(panel));
            ImageIO.write(idle, "png", Paths.get(shots, "dosbox-panel-stopped.png").toFile());
        }
    }

    private static boolean sameImage(BufferedImage a, BufferedImage b) {
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static long cpuTime(Thread t) {
        java.lang.management.ThreadMXBean mx = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!mx.isThreadCpuTimeSupported()) {
            return -1;
        }
        return mx.getThreadCpuTime(t.getId());
    }

    @Test
    public void fitKeepsAspectAndUsesIntegerScale() {
        assertEquals(new java.awt.Rectangle(0, 0, 640, 400), DosScreen.fit(new Dimension(640, 400), 640, 400));
        assertEquals(new java.awt.Rectangle(10, 5, 1280, 800), DosScreen.fit(new Dimension(640, 400), 1300, 810));
        java.awt.Rectangle small = DosScreen.fit(new Dimension(640, 400), 320, 400);
        assertEquals(320, small.width);
        assertEquals(200, small.height);
        assertEquals(100, small.y);
    }
}
