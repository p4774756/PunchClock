package com.example;

import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginCategory;
import com.example.ui.CandyButton;
import com.example.ui.PluginSettingsPanel;
import com.example.ui.PluginStateFilter;
import com.example.ui.UiTheme;
import org.junit.After;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.ComboPopup;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1857 真的開 App（xvfb）輸出截圖：四種過濾、空狀態、「更多」按鈕的一般／hover／pressed／停用、小選單的一般／hover。
 * 只有給 -Dpc.pluginfilter.shots=資料夾 才會跑；主題用 -Dsyshelper.theme=bbs|classic 指定。
 */
public class Issue1857ShotsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private String oldHome;
    private App app;
    private Robot robot;
    private File dir;
    private String theme;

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

    private static PluginCatalog.Row installed(String id, String name, String version, PluginCategory category) {
        return new PluginCatalog.Row(id, name, name + " 說明", PluginCatalog.RowKind.ACTIVE, true, version, 120_000L,
                "syshelper-plugin-" + id + ".jar", null, category);
    }

    private static PluginCatalog.Row available(String id, String name, PluginCatalog.RowKind kind,
                                               PluginCategory category) {
        return new PluginCatalog.Row(id, name, name + " 說明", kind, true, "v1.0.0", null, "", null, category);
    }

    private void shot(String name) throws Exception {
        Thread.sleep(350);
        Rectangle r = new Rectangle(20, 20, 1000, 760);
        BufferedImage img = robot.createScreenCapture(r);
        ImageIO.write(img, "png", new File(dir, theme + "-" + name + ".png"));
    }

    /** 以螢幕座標 center 為中心裁一塊並放大 2 倍，方便檢查小按鈕的字。 */
    private void crop(String name, Point center, int w, int h) throws Exception {
        Thread.sleep(250);
        Rectangle r = new Rectangle(center.x - w / 2, center.y - h / 2, w, h);
        BufferedImage img = robot.createScreenCapture(r);
        BufferedImage big = new BufferedImage(w * 2, h * 2, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = big.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(img, 0, 0, w * 2, h * 2, null);
        g.dispose();
        ImageIO.write(big, "png", new File(dir, theme + "-" + name + ".png"));
    }

    private Point centerOnScreen(java.awt.Component c) throws Exception {
        Point[] p = new Point[1];
        SwingUtilities.invokeAndWait(() -> {
            Point loc = c.getLocationOnScreen();
            p[0] = new Point(loc.x + c.getWidth() / 2, loc.y + c.getHeight() / 2);
        });
        return p[0];
    }

    private void move(Point p) throws Exception {
        robot.mouseMove(p.x - 3, p.y - 3);
        robot.mouseMove(p.x, p.y);
        Thread.sleep(400);
    }

    @Test
    public void shots() throws Exception {
        String out = System.getProperty("pc.pluginfilter.shots");
        Assume.assumeTrue("沒給 -Dpc.pluginfilter.shots 就不輸出截圖", out != null && !out.isBlank());
        Assume.assumeFalse("需要視窗環境（xvfb）", GraphicsEnvironment.isHeadless());
        dir = new File(out);
        Files.createDirectories(dir.toPath());
        theme = UiTheme.current().id();
        robot = new Robot();

        Path home = tmp.newFolder("home").toPath();
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Files.createDirectories(home.resolve(".punchclock").resolve("plugins"));
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setLocation(20, 20);
            app.setSize(1000, 760);
            app.setVisible(true);
        });
        Thread.sleep(1500);
        PluginSettingsPanel panel = app.serverRefs.pluginSettingsPanel;
        assertNotNull(panel);
        // 等 App 自己的外掛掃描做完，再放入示範清單（否則會被背景掃描的結果蓋掉）
        Thread.sleep(5000);
        SwingUtilities.invokeAndWait(() -> {
            app.showPluginSettings();
            panel.setCatalog(List.of(
                    installed("quote", "行情", "v1.6.3", PluginCategory.TOOLS),
                    installed("bbs", "BBS 終端機", "v1.1.1", PluginCategory.SOCIAL),
                    installed("pdf-tagger", "PDF 標籤", "v1.4.0", PluginCategory.TOOLS),
                    available("calculator", "計算機", PluginCatalog.RowKind.OFFICIAL_AVAILABLE, PluginCategory.TOOLS),
                    available("demo-game", "示範遊戲", PluginCatalog.RowKind.OFFICIAL_REMOVED, PluginCategory.GAMES)),
                    (id, on) -> { });
            panel.setPluginUpdates(Map.of("bbs", "v1.2.0"));
            app.toFront();
        });
        Thread.sleep(1200);

        // 四種過濾
        for (PluginStateFilter f : PluginStateFilter.values()) {
            SwingUtilities.invokeAndWait(() -> panel.stateFilterCombo().setSelectedItem(f.label()));
            shot("filter-" + f.id());
        }
        // 過濾後沒有項目：已安裝 + 遊戲
        SwingUtilities.invokeAndWait(() -> {
            panel.stateFilterCombo().setSelectedItem(PluginStateFilter.INSTALLED.label());
            panel.setCategoryFilter(PluginCategory.GAMES);
        });
        shot("filter-empty");
        SwingUtilities.invokeAndWait(() -> {
            panel.setCategoryFilter(null);
            panel.stateFilterCombo().setSelectedItem(PluginStateFilter.ALL.label());
        });
        Thread.sleep(300);

        // 下拉選單展開，滑鼠停在第三項（選取列對比）
        JComboBox<String> combo = panel.stateFilterCombo();
        SwingUtilities.invokeAndWait(combo::showPopup);
        Thread.sleep(500);
        Point[] item = new Point[1];
        SwingUtilities.invokeAndWait(() -> {
            ComboPopup popup = (ComboPopup) combo.getUI().getAccessibleChild(combo, 0);
            JList<?> list = popup.getList();
            Rectangle b = list.getCellBounds(2, 2);
            Point loc = list.getLocationOnScreen();
            item[0] = new Point(loc.x + b.x + b.width / 2, loc.y + b.y + b.height / 2);
        });
        shot("combo-open");
        move(item[0]);
        shot("combo-open-hover");
        crop("combo-open-hover-zoom", new Point(item[0].x, item[0].y - 40), 260, 190);
        SwingUtilities.invokeAndWait(combo::hidePopup);
        Thread.sleep(300);

        // 「更多」按鈕：一般／hover／pressed
        CandyButton more = panel.moreButtonFor("quote");
        assertNotNull(more);
        assertTrue(more.isShowing());
        Point mc = centerOnScreen(more);
        move(new Point(mc.x - 300, mc.y));
        crop("more-normal", mc, 300, 90);
        move(mc);
        crop("more-hover", mc, 300, 90);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        crop("more-pressed", mc, 300, 90);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        Thread.sleep(600);

        // 小選單：一般（滑鼠在按鈕上）→ hover 在項目上
        MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
        Point[] mi = new Point[1];
        JPopupMenu[] popupMenu = new JPopupMenu[1];
        SwingUtilities.invokeAndWait(() -> {
            // 小選單彈出後不在 selectedPath 裡，從按鈕往下找目前顯示中的 JPopupMenu
            for (java.awt.Window w : java.awt.Window.getWindows()) {
                findPopup(w, popupMenu);
            }
            if (popupMenu[0] != null) {
                java.awt.Component first = popupMenu[0].getComponent(0);
                Point loc = first.getLocationOnScreen();
                mi[0] = new Point(loc.x + first.getWidth() / 2, loc.y + first.getHeight() / 2);
            }
        });
        assertNotNull("小選單要真的彈出來", mi[0]);
        crop("menu-normal", new Point(mc.x, mc.y + 30), 300, 120);
        move(mi[0]);
        crop("menu-hover", new Point(mc.x, mc.y + 30), 300, 120);
        shot("menu-hover-window");
        robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
        robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
        Thread.sleep(300);

        // 停用的按鈕（檢查更新中，「更新」按鈕停用）
        SwingUtilities.invokeAndWait(() -> panel.setUpdatesBusy(true));
        CandyButton update = panel.updateButtonFor("bbs");
        assertNotNull(update);
        move(new Point(mc.x - 300, mc.y));
        crop("button-disabled", centerOnScreen(update), 300, 90);
        SwingUtilities.invokeAndWait(() -> panel.setUpdatesBusy(false));
        crop("button-enabled", centerOnScreen(update), 300, 90);
    }

    private static void findPopup(java.awt.Container c, JPopupMenu[] out) {
        if (out[0] != null) {
            return;
        }
        if (c instanceof JPopupMenu && c.isShowing()) {
            out[0] = (JPopupMenu) c;
            return;
        }
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof java.awt.Container) {
                findPopup((java.awt.Container) k, out);
            }
        }
        if (c instanceof java.awt.Window) {
            for (java.awt.Window w : ((java.awt.Window) c).getOwnedWindows()) {
                findPopup(w, out);
            }
        }
    }
}
