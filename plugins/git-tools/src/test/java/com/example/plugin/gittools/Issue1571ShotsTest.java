package com.example.plugin.gittools;

import com.example.ui.NightTheme;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertTrue;

/** #1571：建置指令分頁截圖（常用按鈕、歷史下拉、執行中、成功、失敗、停止、夜間＋選取）。 */
public class Issue1571ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final int W = 1000;
    private static final int H = 640;

    interface EdtJob {
        void run() throws Exception;
    }

    private static void edt(EdtJob r) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void buildTabShots() throws Exception {
        Assume.assumeTrue(Issue1571Test.posix() && GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("order-service").toPath();
        GitHistoryTest.git(dir, "init", "-q");
        Files.createDirectories(dir.resolve("order-api"));
        Path mvn = Issue1571Test.fakeMvn(tmp.getRoot().toPath());
        GitToolsPrefs prefs = GitToolsPrefs.memory(new HashMap<>());
        prefs.put(MavenRunner.MVN_PATH_KEY, mvn.toString());
        for (String h : new String[] {"clean install -DskipTests", "test -Dtest=OrderServiceTest", "clean package -DskipTests -pl order-api -am"}) {
            MavenRunner.addHistory(prefs, dir, h);
        }
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService(), null, prefs);
        try {
            GitHistoryTest.waitUntil(() -> panel.branchTextForTest().startsWith("目前分支"));
            MavenPanel m = panel.mavenForTest();
            edt(() -> {
                m.setWindowsForTest(false);
                panel.tabsForTest().setSelectedIndex(2);
                Shots.write(panel, W, H, "1571", "1-quick-buttons.png");
            });
            // 自訂參數＋歷史下拉
            edt(() -> {
                m.setArgsForTest("clean package -DskipTests -pl order-api -am");
                BufferedImage img = Shots.write(panel, W, H, "1571", "2-custom-args.png");
                JList<String> list = new JList<>();
                javax.swing.ListModel<String> model = m.argsForTest().getModel();
                javax.swing.DefaultListModel<String> copy = new javax.swing.DefaultListModel<>();
                for (int i = 0; i < model.getSize(); i++) {
                    copy.addElement(model.getElementAt(i));
                }
                list.setModel(copy);
                list.setFont(m.argsForTest().getFont());
                list.setSelectionBackground(com.example.ui.CandyTheme.ROW_SELECT);
                list.setSelectionForeground(com.example.ui.CandyTheme.PINK_INK);
                list.setSelectedIndex(0);
                list.setBorder(javax.swing.BorderFactory.createLineBorder(java.awt.Color.BLACK));
                JComponent combo = m.argsForTest();
                Point p = SwingUtilities.convertPoint(combo.getParent(), combo.getLocation(), panel);
                list.setSize(combo.getWidth(), list.getPreferredSize().height);
                Graphics2D g = img.createGraphics();
                g.translate(p.x, p.y + combo.getHeight());
                list.doLayout();
                list.paint(g);
                g.dispose();
                save(img, "2-history-dropdown.png");
            });
            // 執行中（長時間）→ 停止
            edt(() -> m.runArgs("clean install sleep"));
            GitHistoryTest.waitUntil(() -> {
                m.flushForTest();
                return m.outputForTest().contains("長時間建置中");
            });
            edt(() -> Shots.write(panel, W, H, "1571", "3-running.png"));
            edt(m::stopCurrent);
            GitHistoryTest.waitUntil(() -> !m.runningForTest());
            edt(() -> {
                assertTrue(m.statusForTest(), m.statusForTest().startsWith("已停止"));
                Shots.write(panel, W, H, "1571", "6-stopped.png");
            });
            // 成功
            edt(() -> m.runArgs("clean package -DskipTests -pl order-api -am"));
            GitHistoryTest.waitUntil(() -> !m.runningForTest());
            edt(() -> {
                assertTrue(m.statusForTest(), m.statusForTest().startsWith("成功"));
                Shots.write(panel, W, H, "1571", "4-success.png");
            });
            // 失敗
            edt(() -> m.runArgs("test fail"));
            GitHistoryTest.waitUntil(() -> !m.runningForTest());
            edt(() -> {
                assertTrue(m.statusForTest(), m.statusForTest().startsWith("失敗"));
                Shots.write(panel, W, H, "1571", "5-failure.png");
            });
            // 夜間主題＋選取文字
            edt(() -> {
                javax.swing.JTextPane out = m.outputPaneForTest();
                String t = out.getText();
                int a = t.indexOf("[WARNING] Using platform");
                int b = t.indexOf("BUILD FAILURE");
                out.select(a, b + "BUILD FAILURE".length());
                out.getCaret().setSelectionVisible(true);
                NightTheme.apply(panel);
                Shots.write(panel, W, H, "1571", "7-night-selected.png");
            });
        } finally {
            panel.stop();
        }
    }

    private static void save(BufferedImage img, String name) throws Exception {
        Path d = Paths.get("target", "shots-1571");
        Files.createDirectories(d);
        ImageIO.write(img, "png", d.resolve(name).toFile());
        Path keep = Paths.get("/workspace/batch6/shots/1571");
        if (Files.isDirectory(keep)) {
            ImageIO.write(img, "png", keep.resolve(name).toFile());
        }
    }
}
