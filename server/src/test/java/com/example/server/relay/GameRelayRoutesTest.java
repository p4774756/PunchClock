package com.example.server.relay;

import com.example.server.AdminTestServer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Test;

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

/** 真的開 Javalin，用兩個 WebSocket 客戶端走一次開房 → 加入 → 開連線 → 雙向轉發 → 房主離開。 */
public class GameRelayRoutesTest {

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
        final LinkedBlockingQueue<JsonObject> texts = new LinkedBlockingQueue<>();
        final LinkedBlockingQueue<byte[]> binaries = new LinkedBlockingQueue<>();
        final StringBuilder part = new StringBuilder();
        java.io.ByteArrayOutputStream bin = new java.io.ByteArrayOutputStream();
        volatile int closeCode = -1;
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
                texts.add(JsonParser.parseString(part.toString()).getAsJsonObject());
                part.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
            byte[] b = new byte[data.remaining()];
            data.get(b);
            bin.write(b, 0, b.length);
            if (last) {
                binaries.add(bin.toByteArray());
                bin = new java.io.ByteArrayOutputStream();
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            closeCode = statusCode;
            return null;
        }

        JsonObject await(String type) throws InterruptedException {
            long end = System.currentTimeMillis() + 10_000;
            while (System.currentTimeMillis() < end) {
                JsonObject o = texts.poll(200, TimeUnit.MILLISECONDS);
                if (o != null && o.get("t").getAsString().equals(type)) {
                    return o;
                }
            }
            throw new AssertionError("等不到訊息：" + type);
        }

        byte[] awaitBinary() throws InterruptedException {
            byte[] b = binaries.poll(10, TimeUnit.SECONDS);
            assertNotNull("等不到資料", b);
            return b;
        }

        void text(String s) {
            ws.sendText(s, true).join();
        }

        void binary(int c, String s) {
            byte[] p = s.getBytes(StandardCharsets.UTF_8);
            ws.sendBinary(ByteBuffer.allocate(4 + p.length).putInt(c).put(p).flip(), true).join();
        }
    }

    private static int conn(byte[] f) {
        return ByteBuffer.wrap(f, 0, 4).getInt();
    }

    private static String payload(byte[] f) {
        return new String(f, 4, f.length - 4, StandardCharsets.UTF_8);
    }

    @Test
    public void hostAndGuestRelayBytesOverWebSocket() throws Exception {
        GameRelayRoutes routes = new GameRelayRoutes();
        app = Javalin.create();
        routes.register(app);
        app.start(0);
        String base = "ws://127.0.0.1:" + app.port() + GameRelayRoutes.PATH;

        Client host = Client.connect(base + "?role=host&game=lf2");
        String code = host.await("room").get("code").getAsString();
        assertTrue(code.startsWith("LF2-"));

        Client guest = Client.connect(base + "?role=guest&room=" + code);
        guest.await("joined");
        assertEquals(1, host.await("guests").get("n").getAsInt());

        guest.text("{\"t\":\"open\",\"c\":3}");
        int c = host.await("open").get("c").getAsInt();
        guest.binary(3, "u can connect");
        byte[] got = host.awaitBinary();
        assertEquals(c, conn(got));
        assertEquals("u can connect", payload(got));
        host.binary(c, "welcome");
        byte[] back = guest.awaitBinary();
        assertEquals(3, conn(back));
        assertEquals("welcome", payload(back));

        guest.text("{\"t\":\"ping\",\"ts\":42}");
        assertEquals(42, guest.await("pong").get("ts").getAsInt());

        host.ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").join();
        assertEquals("房主已關閉房間", guest.await("ended").get("msg").getAsString());
        long end = System.currentTimeMillis() + 5000;
        while (routes.hub().rooms() != 0 && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
        assertEquals(0, routes.hub().rooms());
        routes.stop();
    }

    @Test
    public void wrongRoomAndMissingRoleAreClosed() throws Exception {
        GameRelayRoutes routes = new GameRelayRoutes();
        app = Javalin.create();
        routes.register(app);
        app.start(0);
        String base = "ws://127.0.0.1:" + app.port() + GameRelayRoutes.PATH;
        Client g = Client.connect(base + "?role=guest&room=LF2-QQQQ");
        assertEquals("找不到這個房間，請確認房號", g.await("error").get("msg").getAsString());
        Client n = Client.connect(base);
        assertEquals("缺少連線角色", n.await("error").get("msg").getAsString());
        routes.stop();
    }

    @Test
    public void serverAppRegistersGameRelay() throws Exception {
        server = AdminTestServer.builder().start();
        String url = server.baseUrl().replace("http://", "ws://") + GameRelayRoutes.PATH + "?role=host&game=lf2";
        Client host = Client.connect(url);
        assertTrue(host.await("room").get("code").getAsString().startsWith("LF2-"));
        host.ws.abort();
    }
}
