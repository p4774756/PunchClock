package com.example;

import org.junit.After;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Windows 用 java -jar 啟動時，工作列一開始顯示 java.exe 圖示，要等好友外掛更新未讀徽章才換成 App 圖示。
 * 主程式應自己把 App 圖示套到主視窗，並在視窗顯示後再重設一次。需要視窗環境（CI 用 xvfb）。
 */
public class WindowsTaskbarIconAfterShowTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private String oldHome;
    private App app;
    private List<Image> iconsAtConstruction;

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
    public void coreSetsAppIconsAndReappliesThemAfterWindowOpens() throws Exception {
        Assume.assumeFalse("需要視窗環境（CI 用 xvfb）", GraphicsEnvironment.isHeadless());
        Path home = tmp.newFolder("home").toPath();
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Files.createDirectories(home.resolve(".punchclock").resolve("plugins"));

        boolean[] reappliedBeforeShow = new boolean[1];
        int[] iconCountBeforeShow = new int[1];
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            iconCountBeforeShow[0] = app.getIconImages().size();
            iconsAtConstruction = List.copyOf(app.getIconImages());
            reappliedBeforeShow[0] = app.frameIconsReappliedAfterShowForTests();
            app.setVisible(true);
        });
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });

        assertFalse("沒有任何外掛時，主程式也要自己套上 App 圖示", iconCountBeforeShow[0] == 0);
        assertFalse("顯示前不算已重設", reappliedBeforeShow[0]);
        SwingUtilities.invokeAndWait(() -> {
            assertTrue("主視窗要顯示", app.isShowing());
            assertTrue("視窗顯示後要重設過圖示", app.frameIconsReappliedAfterShowForTests());
            assertFalse("重設後仍是 App 圖示", app.getIconImages().isEmpty());
            assertEquals("重設後仍是建構時套上的 App 圖示", iconsAtConstruction, app.getIconImages());
        });
    }

    @Test
    public void reapplyKeepsIconsAlreadySetByPlugin() throws Exception {
        Assume.assumeFalse("需要視窗環境（CI 用 xvfb）", GraphicsEnvironment.isHeadless());
        Path home = tmp.newFolder("home2").toPath();
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Files.createDirectories(home.resolve(".punchclock").resolve("plugins"));

        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setVisible(true);
        });
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> {
            List<Image> before = List.copyOf(app.getIconImages());
            // 已重設過就不再動，之後外掛疊上的未讀徽章不會被蓋掉。
            app.reapplyFrameIconsAfterShown();
            assertEquals(before, app.getIconImages());
        });
    }
}
