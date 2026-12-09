package com.example.plugin.gittools;

import com.example.ui.NightTheme;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;

/** #1596 截圖：日間／夜間、一般尺寸與較矮視窗（880×830）、輸出收合／展開、選取列對比、Patch 分頁。 */
public class Issue1596ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void edt(Issue1571ShotsTest.EdtJob r) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void shot(javax.swing.JComponent c, int w, int h, String name) throws Exception {
        Shots.write(c, w, h, "1596", name);
    }

    @Test
    public void layoutShots() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path bare = tmp.newFolder("origin.git").toPath();
        GitHistoryTest.git(bare, "init", "-q", "--bare", "-b", "main");
        Path dir = tmp.getRoot().toPath().resolve("order-service");
        GitHistoryTest.git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), dir.toString());
        GitHistoryTest.config(dir);
        GitHistoryTest.git(dir, "checkout", "-q", "-b", "main");
        Files.createDirectories(dir.resolve("src/main/java/demo"));
        String base = String.join("\n", "package demo;", "", "public class OrderService {", "    private final int limit = 10;", "",
                "    public String title() {", "        return \"訂單查詢\";", "    }", "}", "");
        GitHistoryTest.write(dir, "src/main/java/demo/OrderService.java", base);
        GitHistoryTest.write(dir, "README.md", "# 範例專案\n\n說明文件\n");
        GitHistoryTest.write(dir, "pom.xml", "<project/>\n");
        GitHistoryTest.git(dir, "add", ".");
        GitHistoryTest.git(dir, "commit", "-q", "-m", "init");
        GitHistoryTest.git(dir, "push", "-q", "-u", "origin", "main");
        GitHistoryTest.git(dir, "checkout", "-q", "-b", "feature/BAU-263-order-search-refactor-and-cleanup");
        GitHistoryTest.write(dir, "src/main/java/demo/OrderService.java", base.replace("limit = 10", "limit = 20")
                .replace("訂單查詢", "訂單查詢（新版）"));
        GitHistoryTest.write(dir, "README.md", "# 範例專案\n\n說明文件，補上安裝步驟\n");
        Files.createDirectories(dir.resolve("docs"));
        GitHistoryTest.write(dir, "docs/新功能說明.txt", "第一行：新功能\n第二行：使用方式\n第三行：注意事項\n");
        GitHistoryTest.write(dir, "src/main/java/demo/PaymentClient.java", "package demo;\n\nclass PaymentClient {\n}\n");
        GitHistoryTest.write(dir, "src/main/resources-placeholder.txt", "x\n");

        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitToolsPrefs prefs = GitToolsPrefs.memory(new HashMap<>());
        GitPanel panel = new GitPanel(projects, new GitService(), null, prefs);
        try {
            GitHistoryTest.waitUntil(() -> panel.changeCountForTest() >= 5);
            ChangeList list = panel.changesForTest();
            edt(() -> {
                list.setSelectedIndex(0);
                panel.messageForTest().setText("調整訂單查詢的上限\n\n- 上限改為 20\n- 補上說明文件");
            });
            GitHistoryTest.waitUntil(() -> panel.diffForTest().currentForTest() != null);
            OutputPane out = panel.outputForTest();
            // 讓輸出有內容
            edt(() -> panel.buttonForTest(GitPanel.FETCH_LABEL).doClick());
            GitHistoryTest.waitUntil(() -> panel.logForTest().contains("fetch"));
            Thread.sleep(1500);
            edt(() -> {
                shot(panel, 880, 830, "01-day-short-collapsed.png");
                shot(panel, 1100, 760, "02-day-normal-collapsed.png");
                out.setExpanded(true);
                shot(panel, 880, 830, "03-day-short-expanded.png");
                shot(panel, 1100, 760, "04-day-normal-expanded.png");
                out.setExpanded(false);
                NightTheme.apply(panel);
                shot(panel, 880, 830, "05-night-short-collapsed-selected.png");
                shot(panel, 1100, 760, "06-night-normal-collapsed-selected.png");
                out.setExpanded(true);
                shot(panel, 880, 830, "07-night-short-expanded.png");
                out.setExpanded(false);
            });
            // 失敗：輸出維持收合，但最後一行看得出來
            edt(() -> {
                panel.tabsForTest().setSelectedIndex(0);
                panel.outputForTest().setExpanded(false);
                // 模擬 pull 失敗的訊息
                javax.swing.JTextArea lg = panel.logAreaForTest();
                lg.append("$ git pull --ff-only\n執行中…\n失敗：pull 失敗（代碼 1）：fatal: Not possible to fast-forward, aborting.\n");
                panel.outputForTest().refreshLastLine();
                shot(panel, 880, 830, "08a-day-short-collapsed-failure.png");
                NightTheme.apply(panel);
                shot(panel, 880, 830, "09a-night-short-collapsed-failure.png");
            });
            // Patch 分頁
            edt(() -> panel.tabsForTest().setSelectedIndex(panel.tabsForTest().indexOfTab(GitPanel.PATCH_TAB)));
            edt(() -> {
                shot(panel, 880, 830, "10-patch-tab.png");
                NightTheme.apply(panel);
                shot(panel, 1100, 760, "11-patch-tab-night.png");
            });
        } finally {
            panel.stop();
        }
    }
}
