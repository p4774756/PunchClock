package com.example;

import com.example.plugin.PluginFolder;
import com.example.ui.PanelFactory;
import org.junit.After;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 「設定 → 版本」的「立即重新啟動」：外掛更新已下載、待重啟套用時才出現，只有使用者按下才重啟（沿用外掛頁那顆按鈕的重啟流程，
 * 外掛頁與主題切換共用 {@code App.requestPluginRelaunch}，遇到定時工作或傳檔進行中會延後並只在狀態列提示）。
 * 真的開 App（CI 用 xvfb）；加 -Dpc.restartbtn.shot=檔名.png 可輸出整個視窗截圖。
 */
public class PluginRestartButtonTest {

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

    private static byte[] jar(String id, String version) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream zip = new JarOutputStream(bytes)) {
            zip.putNextEntry(new JarEntry("META-INF/syshelper-plugin.properties"));
            zip.write(("id=" + id + "\nname=" + id + "\nversion=" + version
                    + "\nminCoreVersion=\napiVersion=2\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test
    public void defaultStateHasNoRestartButton() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            PanelFactory.createServerConfigBody(refs, com.example.ui.UiFonts.chinesePlain(13),
                    com.example.ui.UiFonts.chineseBold(13), com.example.ui.UiFonts.latinPlain(13));
            assertNotNull(refs.restartForPluginButton);
            assertEquals("立即重新啟動", refs.restartForPluginButton.getText());
            assertFalse("沒有待套用的外掛更新時不顯示", refs.restartForPluginButton.isVisible());
            assertFalse(String.valueOf(refs.restartForPluginButton.getToolTipText()).contains("打卡"));
        });
    }

    @Test
    public void buttonFollowsPendingPluginUpdatesAndNeverRestartsOnItsOwn() throws Exception {
        Assume.assumeFalse("需要視窗環境（CI 用 xvfb）", GraphicsEnvironment.isHeadless());
        Path home = tmp.newFolder("home").toPath();
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Files.createDirectories(home.resolve(".punchclock").resolve("plugins"));
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setSize(1000, 720);
            app.setVisible(true);
        });
        Thread.sleep(1500);

        PluginFolder folder = app.pluginFolderForTests();
        Files.write(folder.jarFor("quote"), jar("quote", "1.6.1"));
        Path staged = folder.dir().resolve(PluginFolder.jarFileName("quote") + ".new");
        JButton[] button = new JButton[1];
        SwingUtilities.invokeAndWait(() -> button[0] = app.serverRefs.restartForPluginButton);
        assertNotNull(button[0]);
        assertEquals("只有一個動作（按下才重啟）", 1, button[0].getActionListeners().length);

        // 還沒下載更新：已是最新版本，沒有按鈕
        SwingUtilities.invokeAndWait(() -> {
            app.clientUpdateUi.showUpToDate(false);
            assertFalse(button[0].isVisible());
        });

        // 下載了行情 1.6.2：提示出現，按鈕跟著出現
        Files.write(staged, jar("quote", "1.6.2"));
        SwingUtilities.invokeAndWait(() -> {
            app.clientUpdateUi.refreshPendingPluginUpdates(false);
            assertEquals("已下載 1 個外掛更新（quote v1.6.2），重新啟動 SysHelper 後套用。",
                    app.serverRefs.updateStatusDetail.getText());
            assertTrue("提示出現時要有按鈕", button[0].isVisible());
            assertEquals("立即重新啟動", button[0].getText());
            assertFalse("不可含打卡字樣", String.valueOf(button[0].getToolTipText()).contains("打卡"));
        });

        // 其他狀態（有新版、檢查中…）收起
        SwingUtilities.invokeAndWait(() -> {
            app.clientUpdateUi.showUpdateText("有可用的更新", "新版 v9.9.9", com.example.ui.NightTheme.MUTED);
            assertFalse(button[0].isVisible());
            app.clientUpdateUi.showUpToDate(false);
            assertTrue(button[0].isVisible());
            app.clientUpdateUi.showUpdateUnchecked();
            assertFalse(button[0].isVisible());
        });

        // 套用（重啟後 .new 消失）→ 收起
        SwingUtilities.invokeAndWait(() -> app.clientUpdateUi.showUpToDate(false));
        Files.delete(staged);
        SwingUtilities.invokeAndWait(() -> {
            app.clientUpdateUi.refreshPendingPluginUpdates(false);
            assertFalse(button[0].isVisible());
        });

        String shot = System.getProperty("pc.restartbtn.shot");
        if (shot != null && !shot.isBlank()) {
            Files.write(staged, jar("quote", "1.6.2"));
            SwingUtilities.invokeAndWait(() -> {
                app.clientUpdateUi.showUpToDate(false);
                app.clientUpdateUi.refreshPendingPluginUpdates(false);
                app.showPluginSettings();
                JTabbedPane tabs = (JTabbedPane) SwingUtilities.getAncestorOfClass(JTabbedPane.class, button[0]);
                tabs.setSelectedIndex(PanelFactory.SETTINGS_VERSION_TAB);
                app.setLocation(20, 20);
                app.setSize(1000, 720);
                app.toFront();
            });
            Thread.sleep(1200);
            Rectangle r = app.getBounds();
            BufferedImage img = new Robot().createScreenCapture(r);
            ImageIO.write(img, "png", new File(shot));
        }
    }
}
