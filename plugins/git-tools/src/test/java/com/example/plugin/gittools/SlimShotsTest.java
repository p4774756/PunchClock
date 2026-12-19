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

/** 精簡後截圖：只有帶 -Dslim.out=資料夾 時才輸出 Patch 與清理瘦身兩個分頁（夜間主題）。 */
public class SlimShotsTest {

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
        GitHistoryTest.git(dir, "add", ".");
        GitHistoryTest.git(dir, "commit", "-q", "-m", "init");
    }

    @Test
    public void shots() throws Exception {
        String out = System.getProperty("slim.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path outDir = Paths.get(out);
        Files.createDirectories(outDir);
        Path root = Paths.get("target", "slim-repos").toAbsolutePath();
        deleteTree(root);
        Path a = root.resolve("PunchClock");
        repo(a, "punchclock");
        repo(root.resolve("SysHelper-notes"), "notes");
        repo(root.resolve("pdf-tagger"), "pdf");
        GitHistoryTest.write(a, "README.md", "punchclock\nchanged\n");

        AtomicReference<String> ps = new AtomicReference<>("");
        GitProjects projects = new GitProjects(ps::get, ps::set);
        projects.add(a);
        projects.add(root.resolve("SysHelper-notes"));
        projects.add(root.resolve("pdf-tagger"));
        HashMap<String, String> store = new HashMap<>();
        store.put(OutputPane.EXPANDED_KEY, "true");
        GitPanel[] holder = new GitPanel[1];
        SwingUtilities.invokeAndWait(NightTheme::installLook);
        SwingUtilities.invokeAndWait(() -> holder[0] = new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(store)));
        GitPanel panel = holder[0];
        try {
            GitHistoryTest.waitUntil(() -> panel.pathLabelForTest().fullText().startsWith("目錄：") && !panel.busyForTest());
            SwingUtilities.invokeAndWait(() -> {
                NightTheme.apply(panel);
                panel.tabsForTest().setSelectedIndex(0);
            });
            Thread.sleep(300);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Shots.write(panel, 900, 560, "slim", "patch-tab.png");
                    Files.copy(Paths.get("target", "shots-slim", "patch-tab.png"), outDir.resolve("patch-tab.png"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    panel.tabsForTest().setSelectedIndex(1);
                    NightTheme.apply(panel);
                    Shots.write(panel, 900, 560, "slim", "cleanup-tab.png");
                    Files.copy(Paths.get("target", "shots-slim", "cleanup-tab.png"), outDir.resolve("cleanup-tab.png"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            panel.stop();
        }
    }
}
