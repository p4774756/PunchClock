package com.example.plugin.doom;

import com.example.plugin.PluginSettings;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1644 截圖：沒有 WAD 的起始畫面（每次都跑）；指定 {@code -Ddoom.wad=…/freedoom1.wad}（或環境變數 DOOM_WAD）時另外跑一局，
 * 截遊戲畫面與暫停畫面，並確認暫停時引擎不再出新畫面、結束後執行緒收掉。截圖寫到 target/doom-shots/。
 */
public class Issue1644DoomShotsTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static final File OUT = new File("target/doom-shots");

    private static void shot(DoomPanel p, String name) throws Exception {
        BufferedImage img = new BufferedImage(720, 560, BufferedImage.TYPE_INT_RGB);
        SwingUtilities.invokeAndWait(() -> {
            p.setSize(720, 560);
            layout(p);
            Graphics2D g = img.createGraphics();
            g.setColor(new java.awt.Color(192, 192, 192));
            g.fillRect(0, 0, 720, 560);
            p.paint(g);
            g.dispose();
        });
        OUT.mkdirs();
        ImageIO.write(img, "png", new File(OUT, name));
    }

    private static void layout(java.awt.Component c) {
        c.doLayout();
        if (c instanceof java.awt.Container) {
            for (java.awt.Component k : ((java.awt.Container) c).getComponents()) {
                layout(k);
            }
        }
    }

    @Test
    public void launcherShot() throws Exception {
        Path dir = folder.newFolder("data").toPath();
        DoomPanel[] p = new DoomPanel[1];
        SwingUtilities.invokeAndWait(() -> p[0] = new DoomPanel(dir, PluginSettings.inDir(dir), s -> { }));
        shot(p[0], "doom-launcher.png");
        assertTrue(new File(OUT, "doom-launcher.png").isFile());
    }

    @Test
    public void gameAndPauseShotsWithRealWad() throws Exception {
        String wadProp = System.getProperty("doom.wad", System.getenv().getOrDefault("DOOM_WAD", ""));
        Assume.assumeTrue("沒指定 -Ddoom.wad 就略過", !wadProp.isEmpty() && Files.isRegularFile(Paths.get(wadProp)));
        Path dir = folder.newFolder("data").toPath();
        DoomPanel[] p = new DoomPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            p[0] = new DoomPanel(dir, PluginSettings.inDir(dir), s -> { });
            assertTrue(p[0].useWad(Paths.get(wadProp)).isEmpty());
        });
        shot(p[0], "doom-ready.png");
        SwingUtilities.invokeAndWait(() -> p[0].start());
        long deadline = System.currentTimeMillis() + 30_000;
        while (p[0].view.frames() < 200 && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertTrue("引擎有在出畫面", p[0].view.frames() >= 200);
        assertNotNull(p[0].view.currentFrame());
        shot(p[0], "doom-playing.png");

        SwingUtilities.invokeAndWait(() -> p[0].pause());
        Thread.sleep(300);
        long before = p[0].view.frames();
        Thread.sleep(1000);
        assertTrue("暫停時不出新畫面", p[0].view.frames() - before <= 1);
        shot(p[0], "doom-paused.png");

        SwingUtilities.invokeAndWait(() -> p[0].resume());
        Thread.sleep(500);
        assertTrue("繼續後又有畫面", p[0].view.frames() > before + 3);

        EngineSession s = p[0].session();
        SwingUtilities.invokeAndWait(() -> p[0].shutdown());
        assertTrue(s.await(5000));
        assertFalse(s.isAlive());
        assertTrue("存檔與設定寫在外掛資料夾", Files.isDirectory(WadFiles.engineDir(dir)));
    }
}
