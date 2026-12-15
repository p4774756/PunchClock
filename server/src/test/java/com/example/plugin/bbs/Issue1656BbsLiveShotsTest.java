package com.example.plugin.bbs;

import com.example.plugin.PluginSettings;
import com.example.server.AdminTestServer;
import com.example.server.bbs.BbsRoutes;
import com.example.server.bbs.BbsStore;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * #1656 端到端：SysHelper BBS 終端機外掛真的用 WebSocket 連本機 {@code /ws/bbs}，
 * 拍歡迎畫面、看板列表、有推／噓／→ 的文章，以及站台管理畫面。
 */
public class Issue1656BbsLiveShotsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Javalin app;
    private BbsPanel panel;

    @After
    public void tearDown() throws Exception {
        if (panel != null) {
            SwingUtilities.invokeAndWait(panel::dispose);
        }
        if (app != null) {
            app.stop();
        }
    }

    /** 背景執行緒跑、回 EDT 呼叫回呼（跟核心的 runInBackground 一樣）。 */
    static final BbsPanel.Background THREAD = new BbsPanel.Background() {
        @Override
        public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
            Thread t = new Thread(() -> {
                try {
                    T v = work.call();
                    SwingUtilities.invokeLater(() -> onDone.accept(v));
                } catch (Throwable e) {
                    SwingUtilities.invokeLater(() -> onError.accept(e));
                }
            });
            t.setDaemon(true);
            t.start();
        }
    };

    @Test
    public void pluginRendersLiveServerScreens() throws Exception {
        AtomicLong clock = new AtomicLong(1_796_886_000_000L);
        BbsStore store = new BbsStore(tmp.newFolder("bbs").toPath(), clock::get);
        store.addPost("Talk", "阿傑", "[閒聊] 今天午餐吃什麼？", "附近新開的便當店評價不錯\n菜單在這：https://example.com/menu\n\n大家有推薦的嗎？", "s1");
        clock.addAndGet(BbsStore.POST_GAP_MS);
        store.addPost("Talk", "小美", "[心得] 下班去重訓的第 100 天", "深蹲終於破百公斤了！\n分享一下這陣子的菜單與心得。", "s2");
        String[][] pushes = {
                {"推", "阿傑", "太強了吧！"}, {"推", "小華", "恭喜破百"}, {"→", "路人", "請問一週練幾天？"},
                {"噓", "酸民", "才一百而已"}, {"推", "健身魔人", "下一個目標 120"}, {"→", "小美", "一週三練，分上下肢"},
        };
        int src = 0;
        for (String[] p : pushes) {
            clock.addAndGet(BbsStore.PUSH_GAP_MS + 60_000L);
            store.addPush("Talk", 2, p[0], p[1], p[2], "p" + (src++));
        }
        for (int i = 0; i < 12; i++) {
            store.addPush("Talk", 1, "推", "路人" + i, "+1", "q" + i);
        }
        store.registerAccount("Ming", "小明", "Passw0rd-test", "reg");
        store.approveAccount("Ming");
        clock.addAndGet(BbsStore.POST_GAP_MS);
        store.addPost("Talk", "小明", "Re: [閒聊] 今天午餐吃什麼？", "※ 引述《阿傑》之銘言：\n: 附近新開的便當店評價不錯\n\n我投牛肉麵一票", "s3");
        store.addPost("Dev", "工程師", "[問題] Java Swing 怎麼畫 80x24 終端機？", "如題", "s4");

        AdminTestServer.IsolatedAuth auth = AdminTestServer.isolatedAuth();
        app = Javalin.create();
        new BbsRoutes(auth.authService(), store).register(app);
        app.start(0);
        String url = "ws://127.0.0.1:" + app.port() + BbsRoutes.PATH;

        PluginSettings settings = PluginSettings.inDir(tmp.newFolder("plugin").toPath());
        SiteStore sites = new SiteStore(settings, null);
        Site local = sites.add("本機測試站", url, AnsiParser.Encoding.UTF8);
        AtomicReference<BbsPanel> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            ref.set(new BbsPanel(sites, s -> { }, THREAD, BbsPanel.DEFAULT_CONNECTOR));
            ref.get().selectSite(local.id);
            ref.get().setSize(980, 600);
        });
        panel = ref.get();
        Path dir = Paths.get("target", "shots-1656");
        Files.createDirectories(dir);

        SwingUtilities.invokeAndWait(panel::connect);
        waitFor("歡迎光臨");
        shot(dir, "bbs-welcome.png");
        assertTrue(panel.statusLabel().getText().contains("已連線：本機測試站"));

        SwingUtilities.invokeAndWait(() -> panel.sendText("Ming\rPassw0rd-test\r"));
        waitFor("【看板列表】");
        shot(dir, "bbs-boards.png");

        SwingUtilities.invokeAndWait(() -> panel.sendText("\r"));
        waitFor("文  章  標  題");
        // 文章列表：游標在最後一篇，往上一篇到「下班去重訓」
        SwingUtilities.invokeAndWait(() -> panel.sendText("\u001b[A"));
        Thread.sleep(300);
        shot(dir, "bbs-posts.png");
        SwingUtilities.invokeAndWait(() -> panel.sendText("\r"));
        waitFor("下班去重訓的第 100 天");
        waitFor("一週三練");
        shot(dir, "bbs-post-pushes.png");

        // 推文顏色：推綠、噓紅、→ 灰
        TerminalBuffer buf = panel.buffer();
        assertPushColor(buf, "推 阿傑", 10);
        assertPushColor(buf, "噓 酸民", 9);
        assertPushColor(buf, "→ 路人", 8);

        SwingUtilities.invokeAndWait(() -> {
            panel.selectSite(SiteStore.PTT_ID);
            panel.showManager(true);
        });
        assertTrue(panel.manager().isVisible());
        shot(dir, "bbs-sites.png");
    }

    private static void assertPushColor(TerminalBuffer buf, String prefix, int expectedFg) {
        for (int r = 0; r < buf.rows; r++) {
            String text = buf.rowText(r);
            if (text.startsWith(prefix)) {
                int fg = TerminalBuffer.fg(buf.attrAt(0, r));
                boolean bold = (TerminalBuffer.flags(buf.attrAt(0, r)) & TerminalBuffer.FLAG_BOLD) != 0;
                assertEquals(prefix, expectedFg, bold && fg < 8 ? fg + 8 : fg);
                return;
            }
        }
        throw new AssertionError("畫面上找不到 " + prefix + "\n" + buf.screenText());
    }

    private void waitFor(String text) throws Exception {
        long end = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < end) {
            if (panel.buffer().screenText().contains(text)) {
                Thread.sleep(150);
                return;
            }
            Thread.sleep(30);
        }
        throw new AssertionError("等不到：" + text + "\n" + panel.buffer().screenText());
    }

    private void shot(Path dir, String name) throws Exception {
        AtomicReference<BufferedImage> img = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            layoutAll(panel);
            layoutAll(panel);
            BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            panel.paint(g);
            g.dispose();
            img.set(image);
        });
        ImageIO.write(img.get(), "png", dir.resolve(name).toFile());
        Path keep = Paths.get("/workspace/batch15/shots");
        if (Files.isDirectory(keep)) {
            ImageIO.write(img.get(), "png", keep.resolve(name).toFile());
        }
    }

    private static void layoutAll(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layoutAll((Container) k);
            }
        }
    }
}
