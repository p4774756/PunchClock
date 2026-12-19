package com.example.plugin.gittools;

import com.example.ui.NightTheme;
import org.junit.Assume;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/** 截圖：只有帶 -Dchecklist.out=資料夾 時才輸出 Patch 分頁（含選取列對比）與暱稱範例。 */
public class PatchChecklistShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static void deleteTree(Path root) throws Exception {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private static void repo(Path dir, String name) throws Exception {
        Files.createDirectories(dir);
        GitHistoryTest.git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        GitHistoryTest.write(dir, "README.md", name + "\n");
        GitHistoryTest.write(dir, "old.txt", "old\n");
        GitHistoryTest.write(dir, "remove.txt", "remove\n");
        GitHistoryTest.git(dir, "add", ".");
        GitHistoryTest.git(dir, "commit", "-q", "-m", "init");
    }

    @Test
    public void shots() throws Exception {
        String out = System.getProperty("checklist.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path outDir = Paths.get(out);
        Files.createDirectories(outDir);
        Path root = Paths.get("target", "checklist-repos").toAbsolutePath();
        deleteTree(root);
        Path a = root.resolve("PunchClock");
        repo(a, "punchclock");
        repo(root.resolve("backup").resolve("PunchClock"), "punchclock");
        repo(root.resolve("pdf-tagger"), "pdf");
        GitHistoryTest.write(a, "README.md", "punchclock\nchanged\n");
        Files.createDirectories(a.resolve("src"));
        GitHistoryTest.write(a, "src/Main.java", "class Main {}\n");
        GitHistoryTest.git(a, "add", "src/Main.java");
        GitHistoryTest.git(a, "mv", "old.txt", "新 名稱.txt");
        Files.delete(a.resolve("remove.txt"));
        Files.createDirectories(a.resolve("docs"));
        GitHistoryTest.write(a, "docs/說明 文件.md", "note\n");

        AtomicReference<String> ps = new AtomicReference<>("");
        GitProjects projects = new GitProjects(ps::get, ps::set);
        projects.add(a);
        projects.add(root.resolve("backup").resolve("PunchClock"));
        projects.add(root.resolve("pdf-tagger"));
        projects.setNickname(projects.list().get(1), "PunchClock（備份）");
        HashMap<String, String> store = new HashMap<>();
        store.put(OutputPane.EXPANDED_KEY, "true");
        GitPanel[] holder = new GitPanel[1];
        SwingUtilities.invokeAndWait(NightTheme::installLook);
        SwingUtilities.invokeAndWait(() -> holder[0] = new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(store)));
        GitPanel panel = holder[0];
        try {
            GitHistoryTest.waitUntil(() -> panel.pathLabelForTest().fullText().startsWith("目錄：") && !panel.busyForTest());
            GitHistoryTest.waitUntil(() -> panel.changeListForTest().changeCount() >= 5);
            SwingUtilities.invokeAndWait(() -> {
                NightTheme.apply(panel);
                panel.tabsForTest().setSelectedIndex(0);
            });
            Thread.sleep(300);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Shots.write(panel, 900, 600, "checklist", "patch-tab.png");
                    Files.copy(Paths.get("target", "shots-checklist", "patch-tab.png"), outDir.resolve("patch-tab.png"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    panel.changeListForTest().setSelectedIndex(2);
                    Shots.write(panel, 900, 600, "checklist", "patch-tab-selected-row.png");
                    Files.copy(Paths.get("target", "shots-checklist", "patch-tab-selected-row.png"),
                            outDir.resolve("patch-tab-selected-row.png"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    panel.changeListForTest().setSelectedIndex(4);
                    Shots.write(panel, 900, 600, "checklist", "patch-tab-selected-untracked.png");
                    Files.copy(Paths.get("target", "shots-checklist", "patch-tab-selected-untracked.png"),
                            outDir.resolve("patch-tab-selected-untracked.png"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            panel.stop();
        }
    }
}
