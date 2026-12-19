package com.example;

import org.junit.After;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** 「工具」兩個子分頁預覽截圖。只有給 -Dpc.toolssubtabs.shots=資料夾 才會跑（xvfb）。 */
public class ToolsSubTabsShotsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private String oldHome;
    private App app;

    @After
    public void tearDown() throws Exception {
        if (app != null) {
            App a = app;
            SwingUtilities.invokeAndWait(a::dispose);
        }
        if (oldHome != null) {
            System.setProperty("user.home", oldHome);
        }
    }

    private static void relaxMinCore(Path src, Path dst) throws Exception {
        try (java.util.jar.JarFile in = new java.util.jar.JarFile(src.toFile());
                java.util.jar.JarOutputStream out = new java.util.jar.JarOutputStream(Files.newOutputStream(dst))) {
            var entries = in.entries();
            while (entries.hasMoreElements()) {
                java.util.jar.JarEntry e = entries.nextElement();
                byte[] data = in.getInputStream(e).readAllBytes();
                if (e.getName().equals("META-INF/syshelper-plugin.properties")) {
                    String text = new String(data, java.nio.charset.StandardCharsets.UTF_8)
                            .replaceAll("(?m)^minCoreVersion=.*$", "minCoreVersion=1.0.0");
                    data = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                }
                out.putNextEntry(new java.util.jar.JarEntry(e.getName()));
                out.write(data);
                out.closeEntry();
            }
        }
    }

    @Test
    public void shots() throws Exception {
        String out = System.getProperty("pc.toolssubtabs.shots");
        Assume.assumeTrue(out != null && !out.isBlank());
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        File dir = new File(out);
        Files.createDirectories(dir.toPath());
        Robot robot = new Robot();
        Path home = tmp.newFolder("home").toPath();
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Path pdir = home.resolve(".punchclock").resolve("plugins");
        Files.createDirectories(pdir);
        Path root = Path.of("..").toAbsolutePath().normalize();
        for (String rel : new String[] {"plugins/schedule/target/syshelper-plugin-timer.jar",
                "plugins/peer-transfer/target/syshelper-plugin-peer-transfer.jar",
                "plugins/taiwan-id/target/syshelper-plugin-taiwan-id.jar",
                "plugins/pdf-tagger/target/syshelper-plugin-pdf-tagger.jar",
                "plugins/git-tools/target/syshelper-plugin-git-tools.jar",
                "plugins/dosbox/target/syshelper-plugin-dosbox.jar"}) {
            Path src = root.resolve(rel);
            if (Files.isRegularFile(src)) {
                // 本機建置的主程式版號是 4.0.0，放寬外掛的最低主程式版本，截圖才看得到全部外掛
                relaxMinCore(src, pdir.resolve(src.getFileName()));
            }
        }
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setLocation(20, 20);
            app.setVisible(true);
        });
        Thread.sleep(7000);
        if (System.getProperty("pc.toolssubtabs.tall") != null) {
            SwingUtilities.invokeAndWait(() -> app.setSize(app.getWidth(), 1000));
            Thread.sleep(800);
        }
        for (String page : new String[] {"my-tools", "manage"}) {
            SwingUtilities.invokeAndWait(() -> {
                if (page.equals("my-tools")) {
                    app.shell.showTools();
                } else {
                    app.showPluginSettings();
                }
                app.toFront();
            });
            Thread.sleep(1500);
            Rectangle r = app.getBounds();
            BufferedImage img = robot.createScreenCapture(r);
            ImageIO.write(img, "png", new File(dir, page + ".png"));
        }
    }
}
