package com.example.plugin.gittools;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * #1617／#1618 git-tools 狀態分頁固定截圖：固定路徑、固定提交時間的小專案，有新增／修改／刪除三種變更，
 * 選取一列確認選取底上的狀態色仍清楚。只有帶 {@code -Dvisual.out=資料夾} 時才輸出。
 */
public class GitToolsVisualShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void statusTab() throws Exception {
        String out = System.getProperty("visual.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path outDir = Paths.get(out);
        Files.createDirectories(outDir);
        // 固定在 target 底下（不用亂數暫存資料夾），畫面上的專案名稱與路徑才穩定。
        Path dir = Paths.get("target", "visual-repo", "order-service").toAbsolutePath();
        deleteTree(dir.getParent());
        Files.createDirectories(dir);
        git(dir, "init", "-q");
        git(dir, "symbolic-ref", "HEAD", "refs/heads/main");
        git(dir, "config", "user.name", "SysHelper");
        git(dir, "config", "user.email", "visual@example.test");
        git(dir, "config", "commit.gpgsign", "false");
        write(dir, "README.md", "order service\n");
        write(dir, "OrderService.java", "class OrderService {}\n");
        write(dir, "old-notes.txt", "old\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "初始化專案");
        write(dir, "OrderService.java", "class OrderService { void place() {} }\n");
        write(dir, "PaymentClient.java", "class PaymentClient {}\n");
        Files.delete(dir.resolve("old-notes.txt"));

        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService());
        try {
            GitHistoryTest.waitUntil(() -> panel.changeCountForTest() >= 3);
            SwingUtilities.invokeAndWait(() -> panel.changesForTest().setSelectedIndex(0));
            // 等右側差異載入完（標題不再是「執行中…」），畫面才穩定。
            GitHistoryTest.waitUntil(() -> panel.diffForTest().currentForTest() != null
                    && !panel.diffForTest().titleForTest().contains("執行中"));
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ImageIO.write(render(panel), "png", outDir.resolve("git-tools-status.png").toFile());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            panel.stop();
        }
    }

    private static BufferedImage render(GitPanel panel) {
        panel.setSize(900, 560);
        Shots.layoutAll(panel);
        return WindowChrome.renderOffscreen(panel, 900, 560, ClassicBevel.FACE);
    }

    private static void write(Path dir, String name, String text) throws Exception {
        Files.write(dir.resolve(name), text.getBytes(StandardCharsets.UTF_8));
    }

    /** 固定作者與時間，避免畫面上的 commit 資訊每次不同。 */
    private static void git(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true);
        pb.environment().put("GIT_AUTHOR_DATE", "2026-12-01T09:00:00+08:00");
        pb.environment().put("GIT_COMMITTER_DATE", "2026-12-01T09:00:00+08:00");
        Process p = pb.start();
        String text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException(String.join(" ", cmd) + "\n" + text);
        }
    }

    private static void deleteTree(Path root) throws Exception {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }
}
