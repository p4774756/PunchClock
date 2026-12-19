package com.example;

import com.example.ui.UiTheme;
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

/** 底部列「外掛」分頁預覽截圖。只有給 -Dpc.pluginstab.shots=資料夾 才會跑（xvfb）。 */
public class PluginsBottomTabShotsTest {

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

    @Test
    public void shots() throws Exception {
        String out = System.getProperty("pc.pluginstab.shots");
        Assume.assumeTrue(out != null && !out.isBlank());
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        File dir = new File(out);
        Files.createDirectories(dir.toPath());
        String theme = UiTheme.current().id();
        Robot robot = new Robot();
        Path home = tmp.newFolder("home").toPath();
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Files.createDirectories(home.resolve(".punchclock").resolve("plugins"));
        Path pdir = home.resolve(".punchclock").resolve("plugins");
        Path root = Path.of("..").toAbsolutePath().normalize();
        for (String rel : new String[] {"plugins/schedule/target/syshelper-plugin-timer.jar",
                "plugins/peer-transfer/target/syshelper-plugin-peer-transfer.jar",
                "plugins/taiwan-id/target/syshelper-plugin-taiwan-id.jar"}) {
            Path src = root.resolve(rel);
            if (Files.isRegularFile(src)) {
                Files.copy(src, pdir.resolve(src.getFileName()));
            }
        }
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setLocation(20, 20);
            app.setVisible(true);
        });
        Thread.sleep(6000);
        if (System.getProperty("pc.pluginstab.tall") != null) {
            SwingUtilities.invokeAndWait(() -> app.setSize(app.getWidth(), 1100));
            Thread.sleep(800);
        }
        for (String page : new String[] {"tools", "settings"}) {
            SwingUtilities.invokeAndWait(() -> {
                if (page.equals("tools")) {
                    app.showPluginSettings();
                } else {
                    app.shell.openTab(app.pluginTabsForTests().indexOf(com.example.plugin.PluginTabs.SETTINGS_ID));
                }
                app.toFront();
            });
            Thread.sleep(1200);
            Rectangle r = app.getBounds();
            BufferedImage img = robot.createScreenCapture(r);
            ImageIO.write(img, "png", new File(dir, theme + "-" + page + ".png"));
        }
    }
}
