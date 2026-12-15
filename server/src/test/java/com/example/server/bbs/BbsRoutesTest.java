package com.example.server.bbs;

import com.example.server.AdminTestServer;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 真的開 Javalin，用 WebSocket 連 {@code /ws/bbs}：歡迎畫面、線上人數、文字與二進位輸入、站長登入。 */
public class BbsRoutesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Javalin app;
    private AdminTestServer server;

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
        if (server != null) {
            server.stop();
        }
    }

    static final class Client implements WebSocket.Listener {
        final LinkedBlockingQueue<String> frames = new LinkedBlockingQueue<>();
        final StringBuilder part = new StringBuilder();
        WebSocket ws;

        static Client connect(String url) throws Exception {
            Client c = new Client();
            c.ws = HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create(url), c)
                    .get(10, TimeUnit.SECONDS);
            return c;
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            part.append(data);
            if (last) {
                frames.add(part.toString());
                part.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        /** 等到某個畫面包含 {@code text}。 */
        String await(String text) throws InterruptedException {
            long end = System.currentTimeMillis() + 10_000;
            while (System.currentTimeMillis() < end) {
                String f = frames.poll(200, TimeUnit.MILLISECONDS);
                if (f != null && String.join("\n", BbsTestSupport.rows(f)).contains(text)) {
                    return f;
                }
            }
            throw new AssertionError("等不到畫面：" + text);
        }

        void text(String s) {
            ws.sendText(s, true).join();
        }

        void binary(String s) {
            ws.sendBinary(ByteBuffer.wrap(s.getBytes(StandardCharsets.UTF_8)), true).join();
        }
    }

    @Test
    public void welcomeBoardsAndOnlineCountOverWebSocket() throws Exception {
        AdminTestServer.IsolatedAuth auth = AdminTestServer.isolatedAuth();
        BbsStore store = new BbsStore(tmp.newFolder("bbs").toPath(), null);
        BbsTestSupport.seed(store, "Ming", "小明");
        BbsRoutes routes = new BbsRoutes(auth.authService(), store);
        app = Javalin.create();
        routes.register(app);
        app.start(0);
        String url = "ws://127.0.0.1:" + app.port() + BbsRoutes.PATH;

        Client a = Client.connect(url);
        String welcome = a.await("歡迎光臨");
        assertTrue(welcome.contains("\u001b[1;36m"));
        assertTrue(String.join("\n", BbsTestSupport.rows(welcome)).contains("目前線上 1 人"));
        Client b = Client.connect(url);
        b.await("目前線上 2 人");
        assertEquals(2, routes.online());

        a.text(BbsTestSupport.loginKeys("Ming"));
        a.await("【看板列表】");
        b.binary(BbsTestSupport.loginKeys("Ming"));
        b.await("【看板列表】");

        a.text("\r\u0010測試標題\r內容\u0018");
        a.await("發文成功");
        assertEquals(1, routes.store().posts("Talk").size());

        b.ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").join();
        long end = System.currentTimeMillis() + 5000;
        while (routes.online() != 1 && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
        assertEquals(1, routes.online());
        a.ws.abort();
    }

    @Test
    public void serverAppRegistersBbsAndAdminUsesSamePassword() throws Exception {
        server = AdminTestServer.builder().start();
        String url = server.baseUrl().replace("http://", "ws://") + "/ws/bbs";
        Client c = Client.connect(url);
        c.await("歡迎光臨");
        c.text("admin\r");
        c.await("站長密碼驗證");
        c.text(server.adminPassword() + "\r");
        String boards = c.await("站長登入成功");
        assertNotNull(boards);
        assertTrue(String.join("\n", BbsTestSupport.rows(boards)).contains("(a)新增 (e)編輯 (d)刪除 (u/j)排序"));
        c.ws.abort();
    }
}
