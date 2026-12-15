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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * BBS 帳號審核端到端：SysHelper BBS 終端機外掛用 WebSocket 連本機 {@code /ws/bbs}，
 * 註冊（設密碼）→ 審核中登入被擋 → 站長在帳號名單核准 → 新帳號可登入；並拍各畫面。
 */
public class BbsApprovalShotsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Javalin app;
    private final List<BbsPanel> panels = new ArrayList<>();

    @After
    public void tearDown() throws Exception {
        for (BbsPanel p : panels) {
            SwingUtilities.invokeAndWait(p::dispose);
        }
        if (app != null) {
            app.stop();
        }
    }

    private BbsPanel connect(SiteStore sites, Site site, String waitText) throws Exception {
        AtomicReference<BbsPanel> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            ref.set(new BbsPanel(sites, s -> { }, Issue1656BbsLiveShotsTest.THREAD, BbsPanel.DEFAULT_CONNECTOR));
            ref.get().selectSite(site.id);
            ref.get().setSize(980, 600);
        });
        BbsPanel p = ref.get();
        panels.add(p);
        SwingUtilities.invokeAndWait(p::connect);
        waitFor(p, waitText);
        return p;
    }

    @Test
    public void registerPendingApproveAndLoginEndToEnd() throws Exception {
        AtomicLong clock = new AtomicLong(1_796_886_000_000L);
        BbsStore store = new BbsStore(tmp.newFolder("bbs").toPath(), clock::get);
        store.registerAccount("Zoe", "小柔", "zoe-password", "seed");
        store.registerAccount("Kai", "阿凱", "kai-password", "seed2");
        store.approveAccount("Kai");
        AdminTestServer.IsolatedAuth auth = AdminTestServer.isolatedAuth();
        app = Javalin.create();
        new BbsRoutes(auth.authService(), store).register(app);
        app.start(0);
        String url = "ws://127.0.0.1:" + app.port() + BbsRoutes.PATH;

        PluginSettings settings = PluginSettings.inDir(tmp.newFolder("plugin").toPath());
        SiteStore sites = new SiteStore(settings, null);
        Site local = sites.add("本機測試站", url, AnsiParser.Encoding.UTF8);
        Path dir = Paths.get("target", "shots-bbs-approval");
        Files.createDirectories(dir);

        // 1. 新使用者：註冊（要設密碼、再輸入一次）
        BbsPanel user = connect(sites, local, "歡迎光臨");
        shot(user, dir, "01-welcome.png");
        send(user, "new\r");
        waitFor(user, "註冊新帳號");
        send(user, "Alice_9\r");
        waitFor(user, "暱稱：");
        send(user, "小愛\r");
        waitFor(user, "設定密碼：");
        send(user, "my-secret-pw");
        waitFor(user, "設定密碼：************");
        assertFalse("密碼不會以明碼顯示", user.buffer().screenText().contains("my-secret-pw"));
        shot(user, dir, "02-register-password.png");
        send(user, "\r");
        waitFor(user, "確認密碼：");
        send(user, "my-secret-pw");
        shot(user, dir, "03-register-password-confirm.png");
        send(user, "\r");
        waitFor(user, "密碼：已設定");
        shot(user, dir, "04-register-confirm.png");
        send(user, "\r");
        waitFor(user, "帳號 Alice_9 審核中");
        shot(user, dir, "05-register-done-pending.png");

        // 2. 審核中登入：密碼正確也只看到審核中訊息，進不了看板
        send(user, "alice_9\r");
        waitFor(user, "密碼：");
        send(user, "my-secret-pw\r");
        waitFor(user, "帳號審核中，請等候管理員核准");
        assertFalse(user.buffer().screenText().contains("【看板列表】"));
        shot(user, dir, "06-pending-login-message.png");

        // 3. 密碼錯誤
        send(user, "Kai\r");
        waitFor(user, "密碼：");
        send(user, "wrong-password\r");
        waitFor(user, "帳號或密碼錯誤");
        shot(user, dir, "07-wrong-password.png");
        send(user, "\u001b");

        // 4. 站長登入：看到待審核提示，帳號名單待審排最前面
        BbsPanel admin = connect(sites, local, "歡迎光臨");
        send(admin, "admin\r");
        waitFor(admin, "站長密碼驗證");
        send(admin, auth.adminPassword() + "\r");
        waitFor(admin, "【看板列表】");
        waitFor(admin, "待審核");
        shot(admin, dir, "08-admin-boards-pending-notice.png");
        send(admin, "l");
        waitFor(admin, "【帳號名單】");
        waitFor(admin, "待審");
        shot(admin, dir, "09-admin-accounts-pending-selected.png");
        send(admin, "\u001b[B"); // 選到下面一列（待審列變成未選取）
        Thread.sleep(300);
        shot(admin, dir, "10-admin-accounts-pending-unselected.png");
        send(admin, "\u001b[A");
        Thread.sleep(200);
        send(admin, "r");
        waitFor(admin, "確定拒絕並移除待審核帳號");
        shot(admin, dir, "11-admin-reject-confirm.png");
        send(admin, "n");
        send(admin, "a");
        waitFor(admin, "已核准 Zoe");
        shot(admin, dir, "12-admin-approved.png");
        assertFalse(store.account("zoe").isPending());

        // 5. 核准後的帳號可登入；站長自己不需要核准、仍用管理密碼
        send(user, "zoe\r");
        waitFor(user, "密碼：");
        send(user, "zoe-password\r");
        waitFor(user, "【看板列表】");
        assertEquals(1, store.account("zoe").loginCount);
        assertNotNull(store.account("alice_9"));
    }

    private static void send(BbsPanel p, String text) throws Exception {
        SwingUtilities.invokeAndWait(() -> p.sendText(text));
        Thread.sleep(120);
    }

    private static void waitFor(BbsPanel p, String text) throws Exception {
        long end = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < end) {
            if (p.buffer().screenText().contains(text)) {
                Thread.sleep(150);
                return;
            }
            Thread.sleep(30);
        }
        throw new AssertionError("等不到：" + text + "\n" + p.buffer().screenText());
    }

    private static void shot(BbsPanel panel, Path dir, String name) throws Exception {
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
        Path keep = Paths.get("/workspace/bbs-approval-shots");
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
