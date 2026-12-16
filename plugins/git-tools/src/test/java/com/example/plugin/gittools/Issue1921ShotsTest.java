package com.example.plugin.gittools;

import com.example.ui.NightTheme;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;

/** #1921／#1922 截圖：歷史右鍵選單（含選取列）、狀態頁「捨棄所選變更」按鈕與確認對話框（一般與夜間主題）。 */
public class Issue1921ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final int W = 1000;
    private static final int H = 720;

    private interface Job {
        void run() throws Exception;
    }

    private static void edt(Job r) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void copyOut(String name) throws Exception {
        Path keep = Paths.get("/workspace/git-history-copy-shots");
        if (Files.isDirectory(keep)) {
            Files.copy(Paths.get("target", "shots-1921", name), keep.resolve(name),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static BufferedImage shot(javax.swing.JComponent c, int w, int h, String name) throws Exception {
        BufferedImage img = Shots.write(c, w, h, "1921", name);
        copyOut(name);
        return img;
    }

    /** 把選單畫在面板截圖上（離線沒有真的彈出視窗）。 */
    private static void withMenu(GitPanel panel, GitHistoryPanel h, int row, String name) throws Exception {
        BufferedImage base = Shots.write(panel, W, H, "1921", "tmp-base.png");
        JPopupMenu popup = h.popupForTest();
        java.awt.Dimension ps = popup.getPreferredSize();
        popup.setSize(ps);
        Shots.layoutAll(popup);
        BufferedImage menu = new BufferedImage(ps.width, ps.height, BufferedImage.TYPE_INT_RGB);
        Graphics2D mg = menu.createGraphics();
        popup.printAll(mg);
        mg.dispose();
        Rectangle cell = h.tableForTest().getCellRect(row, 2, true);
        java.awt.Point p = SwingUtilities.convertPoint(h.tableForTest(), cell.x + 40, cell.y + cell.height / 2, panel);
        Graphics2D g = base.createGraphics();
        g.drawImage(menu, p.x, p.y, null);
        g.dispose();
        ImageIO.write(base, "png", Paths.get("target", "shots-1921", name).toFile());
        copyOut(name);
    }

    @Test
    public void shots() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path d = tmp.newFolder("order-service").toPath();
        GitHistoryTest.git(d, "init", "-q", "-b", "main");
        GitHistoryTest.config(d);
        GitHistoryTest.write(d, "README.md", "# order\n");
        GitHistoryTest.write(d, "OrderService.java", "class OrderService {}\n");
        GitHistoryTest.write(d, "old notes.txt", "old\n");
        GitHistoryTest.git(d, "add", ".");
        GitHistoryTest.git(d, "commit", "-q", "-m", "初始化專案");
        GitHistoryTest.write(d, "OrderService.java", "class OrderService { void place() {} }\n");
        GitHistoryTest.git(d, "commit", "-q", "-am", "新增下單流程\n\n- 檢查庫存\n- 建立訂單後寄出通知");
        GitHistoryTest.write(d, "README.md", "# order service\n");
        GitHistoryTest.git(d, "commit", "-q", "-am", "更新說明文件");
        // 狀態頁的變更
        GitHistoryTest.write(d, "OrderService.java", "class OrderService { void place() { check(); } }\n");
        java.nio.file.Files.delete(d.resolve("old notes.txt"));
        GitHistoryTest.write(d, "設定 草稿.txt", "draft\n");

        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(d);
        GitPanel panel = new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(new HashMap<>()));
        try {
            GitHistoryTest.waitUntil(() -> panel.changeCountForTest() == 3);
            // 狀態頁：勾兩個 → 按鈕可按
            edt(() -> {
                ChangeList cl = panel.changesForTest();
                cl.setAllChecked(false);
                cl.toggle(0);
                cl.toggle(2);
                cl.setSelectedIndex(0);
            });
            GitHistoryTest.waitUntil(() -> panel.diffForTest().currentForTest() != null);
            edt(() -> shot(panel, W, H, "11-discard-button.png"));
            edt(() -> {
                panel.changesForTest().setAllChecked(false);
                shot(panel, W, H, "12-discard-button-disabled.png");
                panel.changesForTest().setAllChecked(true);
            });
            edt(() -> {
                java.util.List<GitStatus.Change> sel = panel.changesForTest().checkedChanges();
                Object[] options = {GitPanel.DISCARD_LABEL, "取消"};
                JOptionPane op = new JOptionPane(GitPanel.discardConfirmView(sel), JOptionPane.WARNING_MESSAGE,
                        JOptionPane.DEFAULT_OPTION, null, options, options[1]);
                java.awt.Dimension ps = op.getPreferredSize();
                shot(op, ps.width + 20, ps.height + 10, "13-discard-confirm.png");
            });

            GitHistoryPanel h = panel.historyForTest();
            edt(() -> panel.tabsForTest().setSelectedIndex(1));
            GitHistoryTest.waitUntil(() -> h.rowCountForTest() >= 3 && !h.loadingForTest());
            edt(() -> h.selectRowForTest(1));
            GitHistoryTest.waitUntil(() -> h.detailForTest().contains("建立訂單後寄出通知"));
            edt(() -> withMenu(panel, h, 1, "01-history-menu.png"));
            edt(() -> {
                h.detailAreaForTest().select(h.detailForTest().indexOf("新增下單流程"), h.detailForTest().indexOf("- 檢查庫存") + 6);
                shot(panel, W, H, "02-history-selected-row-detail-select.png");
            });
            edt(() -> {
                NightTheme.installLook();
                NightTheme.apply(panel);
                NightTheme.apply(h.popupForTest());
                withMenu(panel, h, 1, "03-history-menu-night.png");
                panel.tabsForTest().setSelectedIndex(0);
                shot(panel, W, H, "14-discard-button-night.png");
            });
        } finally {
            panel.stop();
        }
    }
}
