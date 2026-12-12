package com.example.plugin.bbs;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class BbsPanelLifecycleTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 同步背景工作。 */
    static final BbsPanel.Background SYNC = new BbsPanel.Background() {
        @Override
        public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
            T v;
            try {
                v = work.call();
            } catch (Throwable t) {
                if (onError != null) {
                    onError.accept(t);
                }
                return;
            }
            if (onDone != null) {
                onDone.accept(v);
            }
        }
    };

    static final class FakeTransport implements Transport {
        final Listener listener;
        final List<byte[]> sent = new ArrayList<>();
        int keepAlives;
        volatile boolean closed;

        FakeTransport(Listener listener) {
            this.listener = listener;
        }

        @Override
        public synchronized void send(byte[] data) {
            sent.add(data);
        }

        @Override
        public synchronized void keepAlive() {
            keepAlives++;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                listener.onClosed("已中斷連線");
            }
        }

        @Override
        public boolean isOpen() {
            return !closed;
        }
    }

    private BbsPanel panel(AtomicReference<FakeTransport> holder, List<String> logs) throws Exception {
        SiteStore sites = new SiteStore(PluginSettings.inDir(tmp.newFolder().toPath()), null);
        BbsPanel.Connector connector = (site, listener) -> {
            FakeTransport t = new FakeTransport(listener);
            holder.set(t);
            return t;
        };
        AtomicReference<BbsPanel> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> ref.set(new BbsPanel(sites, logs::add, SYNC, connector)));
        return ref.get();
    }

    private static void edt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    @Test
    public void connectRendersSendsKeysAndDisposeCleansUp() throws Exception {
        AtomicReference<FakeTransport> holder = new AtomicReference<>();
        List<String> logs = new ArrayList<>();
        BbsPanel p = panel(holder, logs);
        assertFalse("不會自己連線", p.isConnected());
        assertEquals("自家 BBS 站", p.selectedSite().name);
        edt(p::connect);
        FakeTransport t = holder.get();
        assertNotNull(t);
        assertTrue(p.isConnected());
        assertTrue(p.statusLabel().getText().contains("已連線：自家 BBS 站"));
        t.listener.onText("\u001b[2J\u001b[1;1H\u001b[1;33m歡迎\u001b[m");
        assertEquals("歡迎", p.buffer().rowText(0).trim());

        edt(() -> p.sendText("小明\n"));
        long end = System.currentTimeMillis() + 3000;
        while (t.sent.isEmpty() && System.currentTimeMillis() < end) {
            Thread.sleep(10);
        }
        assertArrayEquals("小明\r".getBytes(StandardCharsets.UTF_8), t.sent.get(0));

        edt(() -> p.setHidden(true));
        assertTrue("分頁隱藏開始倒數斷線", p.hiddenTimerRunning());
        edt(() -> p.setHidden(false));
        assertFalse(p.hiddenTimerRunning());

        edt(p::dispose);
        assertTrue(t.closed);
        assertFalse(p.isConnected());
        assertTrue("背景執行緒結束", p.ioTerminated(3000));
        assertFalse(p.hiddenTimerRunning());
        assertTrue(logs.toString(), logs.get(0).contains("已連線到 自家 BBS 站"));
    }

    @Test
    public void peerCloseUpdatesStatusAndSwitchingSiteSetsEncoding() throws Exception {
        AtomicReference<FakeTransport> holder = new AtomicReference<>();
        BbsPanel p = panel(holder, new ArrayList<>());
        edt(() -> p.selectSite(SiteStore.PTT_ID));
        assertEquals("Big5", p.encodingBox().getSelectedItem());
        assertEquals(AnsiParser.Encoding.BIG5, p.parser().encoding());
        edt(p::connect);
        FakeTransport t = holder.get();
        t.close();
        edt(() -> { });
        edt(() -> { });
        assertFalse(p.isConnected());
        assertEquals("已中斷連線", p.statusLabel().getText());
        edt(() -> p.encodingBox().setSelectedItem("UTF-8"));
        assertEquals(AnsiParser.Encoding.UTF8, p.parser().encoding());
        edt(p::dispose);
    }

    @Test
    public void failedConnectShowsReasonWithoutPopup() throws Exception {
        SiteStore sites = new SiteStore(PluginSettings.inDir(tmp.newFolder().toPath()), null);
        AtomicReference<BbsPanel> ref = new AtomicReference<>();
        edt(() -> ref.set(new BbsPanel(sites, s -> { }, SYNC, (site, l) -> {
            throw new IOException("找不到主機");
        })));
        BbsPanel p = ref.get();
        edt(p::connect);
        assertFalse(p.isConnected());
        assertEquals("連線失敗：找不到主機", p.statusLabel().getText());
        edt(p::dispose);
    }

    @Test
    public void siteManagerAddsAndDeletesCustomSites() throws Exception {
        AtomicReference<FakeTransport> holder = new AtomicReference<>();
        BbsPanel p = panel(holder, new ArrayList<>());
        edt(() -> {
            BbsPanel.SiteManager m = p.manager();
            m.refresh(SiteStore.SELF_ID);
            assertFalse("內建站台不能編輯", m.nameField().isEditable());
            m.startNew();
            m.nameField().setText("測試站");
            m.urlField().setText("http://bad");
            m.save();
            assertTrue(m.noteText(), m.noteText().contains("wss://"));
            m.urlField().setText("telnet://bbs.example.org");
            m.encField().setSelectedItem("Big5");
            m.save();
            assertEquals(3, p.siteBox().getItemCount());
            assertEquals("測試站", p.selectedSite().name);
            assertEquals("Big5", p.encodingBox().getSelectedItem());
            m.delete();
            assertEquals(2, p.siteBox().getItemCount());
        });
        edt(p::dispose);
    }

    @Test
    public void manageButtonTogglesBackToTerminalInPlace() throws Exception {
        AtomicReference<FakeTransport> holder = new AtomicReference<>();
        BbsPanel p = panel(holder, new ArrayList<>());
        edt(() -> {
            p.setSize(640, 420);
            p.doLayout();
            assertEquals(BbsPanel.MANAGE_TEXT, p.manageButton().getText());
            assertFalse(p.isManagerShown());
            int manageWidth = p.manageButton().getPreferredSize().width;

            p.manageButton().doClick();
            assertTrue("進入站台管理", p.isManagerShown());
            assertTrue(p.manager().isVisible());
            assertEquals("上方原本的「站台管理」原地變成返回鈕", BbsPanel.BACK_TEXT, p.manageButton().getText());
            layoutTree(p);
            assertTrue("返回鈕要夠寬，文字不會被截掉",
                    p.manageButton().getWidth() >= p.manageButton().getPreferredSize().width);
            assertTrue(p.manageButton().getPreferredSize().width > manageWidth);

            // 表單按鈕列不再有「回到終端機」，只剩新增站台／儲存／刪除
            assertFalse(hasButtonText(p.manager(), "回到終端機"));
            assertFalse(hasButtonText(p.manager(), BbsPanel.BACK_TEXT));
            assertTrue(hasButtonText(p.manager(), "新增站台"));
            assertTrue(hasButtonText(p.manager(), "儲存"));
            assertTrue(hasButtonText(p.manager(), "刪除"));

            p.manageButton().doClick();
            assertFalse("再按一次回到終端機", p.isManagerShown());
            assertFalse(p.manager().isVisible());
            assertEquals(BbsPanel.MANAGE_TEXT, p.manageButton().getText());
            p.doLayout();
            assertEquals("回到原本寬度", manageWidth, p.manageButton().getPreferredSize().width);

            // 在站台管理畫面按「連線」：自動回終端機並連線
            p.manageButton().doClick();
            assertTrue(p.isManagerShown());
            p.connectButton().doClick();
            assertFalse(p.isManagerShown());
            assertFalse(p.manager().isVisible());
            assertEquals(BbsPanel.MANAGE_TEXT, p.manageButton().getText());
            assertTrue(p.isConnected());

            // 已連線時在站台管理按「中斷」：斷線並回終端機
            p.manageButton().doClick();
            assertTrue(p.isManagerShown());
            p.connectButton().doClick();
            assertFalse(p.isManagerShown());
            assertFalse(p.isConnected());
            assertEquals(BbsPanel.MANAGE_TEXT, p.manageButton().getText());
        });
        edt(p::dispose);
    }

    private static void layoutTree(java.awt.Container c) {
        c.doLayout();
        for (java.awt.Component child : c.getComponents()) {
            if (child instanceof java.awt.Container) {
                layoutTree((java.awt.Container) child);
            }
        }
    }

    private static boolean hasButtonText(java.awt.Container c, String text) {
        for (java.awt.Component child : c.getComponents()) {
            if (child instanceof javax.swing.AbstractButton
                    && text.equals(((javax.swing.AbstractButton) child).getText())) {
                return true;
            }
            if (child instanceof java.awt.Container && hasButtonText((java.awt.Container) child, text)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void telnetTransportNegotiatesAndCloseEndsReaderThread() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            CountDownLatch got = new CountDownLatch(1);
            AtomicReference<byte[]> fromClient = new AtomicReference<>();
            Thread srv = new Thread(() -> {
                try (Socket s = server.accept()) {
                    s.getOutputStream().write(new byte[] {(byte) 255, (byte) 253, 31});
                    s.getOutputStream().write("hello\r\n".getBytes(StandardCharsets.US_ASCII));
                    s.getOutputStream().flush();
                    InputStream in = s.getInputStream();
                    byte[] buf = new byte[64];
                    int n = 0;
                    long end = System.currentTimeMillis() + 3000;
                    while (n < 13 && System.currentTimeMillis() < end) {
                        int r = in.read(buf, n, buf.length - n);
                        if (r < 0) {
                            break;
                        }
                        n += r;
                    }
                    byte[] copy = new byte[n];
                    System.arraycopy(buf, 0, copy, 0, n);
                    fromClient.set(copy);
                    got.countDown();
                    in.read();
                } catch (IOException ignored) {
                    got.countDown();
                }
            });
            srv.setDaemon(true);
            srv.start();
            StringBuilder received = new StringBuilder();
            CountDownLatch closed = new CountDownLatch(1);
            TelnetTransport t = TelnetTransport.open("telnet://127.0.0.1:" + server.getLocalPort(),
                    new Transport.Listener() {
                        @Override
                        public void onBytes(byte[] data) {
                            synchronized (received) {
                                received.append(new String(data, StandardCharsets.US_ASCII));
                            }
                        }

                        @Override
                        public void onText(String text) {
                        }

                        @Override
                        public void onClosed(String reason) {
                            closed.countDown();
                        }
                    });
            long until = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < until) {
                synchronized (received) {
                    if (received.toString().startsWith("hello")) {
                        break;
                    }
                }
                Thread.sleep(10);
            }
            // 協商回覆已送出後才送資料
            t.send("x".getBytes(StandardCharsets.US_ASCII));
            assertTrue(got.await(5, TimeUnit.SECONDS));
            byte[] c = fromClient.get();
            // WILL NAWS + NAWS 80x24，然後是送出的 x
            assertEquals(255, c[0] & 0xff);
            assertEquals(251, c[1] & 0xff);
            assertEquals(31, c[2]);
            assertEquals('x', c[c.length - 1]);
            synchronized (received) {
                assertTrue(received.toString(), received.toString().startsWith("hello"));
            }
            t.close();
            assertTrue(closed.await(3, TimeUnit.SECONDS));
            t.joinReader(3000);
            assertFalse("讀取執行緒結束", t.readerAlive());
            assertFalse(t.isOpen());
        }
    }
}
