package com.example.plugin.bbs;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1780 連線後依畫面提示自動輸入帳號／密碼。 */
public class AutoLoginPanelTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final AtomicReference<BbsPanelLifecycleTest.FakeTransport> holder = new AtomicReference<>();
    private final List<String> logs = new ArrayList<>();

    private BbsPanel panel(String user, String pass) throws Exception {
        SiteStore sites = new SiteStore(PluginSettings.inDir(tmp.newFolder().toPath()), null);
        if (user != null) {
            sites.setBuiltInLogin(SiteStore.SELF_ID, user, pass);
        }
        BbsPanel.Connector connector = (site, listener) -> {
            BbsPanelLifecycleTest.FakeTransport t = new BbsPanelLifecycleTest.FakeTransport(listener);
            holder.set(t);
            return t;
        };
        AtomicReference<BbsPanel> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> ref.set(new BbsPanel(sites, logs::add, BbsPanelLifecycleTest.SYNC, connector)));
        return ref.get();
    }

    private static void waitSent(BbsPanelLifecycleTest.FakeTransport t, int n) throws Exception {
        long end = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < end) {
            synchronized (t) {
                if (t.sent.size() >= n) {
                    return;
                }
            }
            Thread.sleep(10);
        }
    }

    private static List<String> sent(BbsPanelLifecycleTest.FakeTransport t) throws Exception {
        Thread.sleep(150);
        List<String> out = new ArrayList<>();
        synchronized (t) {
            for (byte[] b : t.sent) {
                out.add(new String(b, StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    private static final String LOGIN_SCREEN = "\u001b[2J\u001b[1;1H歡迎光臨\u001b[17;1H   請輸入代號，或以 guest 參觀，或以 new 註冊：";

    @Test
    public void accountThenPasswordEachOnceAndNoPasswordInLog() throws Exception {
        BbsPanel p = panel("admin", "s3cret");
        SwingUtilities.invokeAndWait(p::connect);
        BbsPanelLifecycleTest.FakeTransport t = holder.get();
        t.listener.onText(LOGIN_SCREEN);
        waitSent(t, 1);
        assertEquals(List.of("admin\r"), sent(t));

        // 同一個畫面再來一次（重繪）不會重送
        t.listener.onText(LOGIN_SCREEN);
        assertEquals(1, sent(t).size());

        t.listener.onText("\u001b[2J\u001b[1;1H\u001b[17;1H   站長密碼：");
        waitSent(t, 2);
        assertEquals(List.of("admin\r", "s3cret\r"), sent(t));

        // 密碼錯誤又回到登入畫面：不再重送
        t.listener.onText(LOGIN_SCREEN);
        t.listener.onText("\u001b[2J\u001b[1;1H\u001b[17;1H   站長密碼：");
        assertEquals(2, sent(t).size());
        SwingUtilities.invokeAndWait(() -> { });
        for (String l : logs) {
            assertFalse(l, l.contains("s3cret"));
        }
        SwingUtilities.invokeAndWait(p::dispose);
    }

    @Test
    public void reconnectResetsOneShotFlags() throws Exception {
        BbsPanel p = panel("小明", "");
        SwingUtilities.invokeAndWait(p::connect);
        BbsPanelLifecycleTest.FakeTransport t1 = holder.get();
        t1.listener.onText(LOGIN_SCREEN);
        waitSent(t1, 1);
        assertEquals(List.of("小明\r"), sent(t1));
        SwingUtilities.invokeAndWait(() -> p.disconnect("已中斷連線"));

        SwingUtilities.invokeAndWait(p::connect);
        BbsPanelLifecycleTest.FakeTransport t2 = holder.get();
        t2.listener.onText(LOGIN_SCREEN);
        waitSent(t2, 1);
        assertEquals(List.of("小明\r"), sent(t2));
        SwingUtilities.invokeAndWait(p::dispose);
    }

    @Test
    public void noAccountConfiguredSendsNothing() throws Exception {
        BbsPanel p = panel(null, null);
        SwingUtilities.invokeAndWait(p::connect);
        BbsPanelLifecycleTest.FakeTransport t = holder.get();
        t.listener.onText(LOGIN_SCREEN);
        assertTrue(sent(t).isEmpty());
        SwingUtilities.invokeAndWait(p::dispose);
    }

    @Test
    public void userTypingStopsAutoLogin() throws Exception {
        BbsPanel p = panel("admin", "pw");
        SwingUtilities.invokeAndWait(p::connect);
        BbsPanelLifecycleTest.FakeTransport t = holder.get();
        SwingUtilities.invokeAndWait(() -> p.userInput("n"));
        waitSent(t, 1);
        t.listener.onText(LOGIN_SCREEN);
        assertEquals("只有使用者自己打的字", List.of("n"), sent(t));
        SwingUtilities.invokeAndWait(p::dispose);
    }

    @Test
    public void siteManagerSavesLoginForBuiltInAndMasksPassword() throws Exception {
        BbsPanel p = panel(null, null);
        SwingUtilities.invokeAndWait(() -> {
            BbsPanel.SiteManager m = p.manager();
            m.refresh(SiteStore.SELF_ID);
            assertFalse(m.nameField().isEditable());
            assertTrue(m.loginPassField().getEchoChar() != 0);
            m.loginUserField().setText("小明");
            m.loginPassField().setText("pw");
            m.save();
            assertTrue(m.noteText(), m.noteText().contains("已儲存"));
            assertEquals("小明", p.selectedSite().loginUser);
            assertEquals("pw", p.selectedSite().loginPass);
            m.refresh(SiteStore.PTT_ID);
            assertEquals("", m.loginUserField().getText());
            m.refresh(SiteStore.SELF_ID);
            assertEquals("小明", m.loginUserField().getText());
        });
        SwingUtilities.invokeAndWait(p::dispose);
    }
}
