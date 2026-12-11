package com.example.plugin.classicgames;

import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 好友連線端到端：真的 TCP（假遊戲伺服器 ↔ 房主 SysHelper ↔ 中繼 ↔ 加入者 SysHelper ↔ 遊戲客戶端），
 * 中繼用 {@link FakeRelayServer}（跟伺服器同協定）；設定環境變數 {@code CLASSICGAMES_RELAY_URL} 時另外連真的伺服器跑一次。
 */
public class GameRelayTest {

    private final List<AutoCloseable> cleanup = new ArrayList<>();

    @After
    public void tearDown() throws Exception {
        for (int i = cleanup.size() - 1; i >= 0; i--) {
            try {
                cleanup.get(i).close();
            } catch (Exception ignored) {
                // 已關
            }
        }
    }

    /** 假的 OpenLF2 房主：在 127.0.0.1 監聽，收到的位元組轉大寫回傳。 */
    final class EchoGame implements AutoCloseable {
        final ServerSocket server;
        final List<Socket> accepted = new CopyOnWriteArrayList<>();

        EchoGame() throws IOException {
            server = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
            Thread t = new Thread(() -> {
                while (!server.isClosed()) {
                    try {
                        Socket s = server.accept();
                        accepted.add(s);
                        Thread w = new Thread(() -> echo(s));
                        w.setDaemon(true);
                        w.start();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            cleanup.add(this);
        }

        private void echo(Socket s) {
            try (Socket x = s) {
                InputStream in = x.getInputStream();
                OutputStream out = x.getOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(new String(buf, 0, n, StandardCharsets.UTF_8).toUpperCase().getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            } catch (IOException ignored) {
                // 對方關了
            }
        }

        int port() {
            return server.getLocalPort();
        }

        @Override
        public void close() throws IOException {
            server.close();
            for (Socket s : accepted) {
                s.close();
            }
        }
    }

    /**
     * 本機埠要能重新監聽。JDK 11 關閉正在 accept() 的 ServerSocket 時，真正釋放要等 accept 執行緒醒來，
     * 所以給一點時間重試（CI 用 JDK 11）。
     */
    static void assertPortReleased(int port) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (true) {
            try (ServerSocket again = new ServerSocket()) {
                again.setReuseAddress(true);
                again.bind(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1);
                assertEquals(port, again.getLocalPort());
                return;
            } catch (java.net.BindException e) {
                if (System.currentTimeMillis() > deadline) {
                    throw e;
                }
                Thread.sleep(50);
            }
        }
    }

    static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        }
    }

    static void waitFor(String what, BooleanSupplier cond) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < end) {
            if (cond.getAsBoolean()) {
                return;
            }
            Thread.sleep(20);
        }
        fail("等不到：" + what);
    }

    static String exchange(Socket s, String text) throws IOException {
        s.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
        s.getOutputStream().flush();
        byte[] buf = new byte[text.length()];
        int got = 0;
        InputStream in = s.getInputStream();
        while (got < buf.length) {
            int n = in.read(buf, got, buf.length - got);
            if (n < 0) {
                throw new IOException("連線提早結束");
            }
            got += n;
        }
        return new String(buf, StandardCharsets.UTF_8);
    }

    private Socket client(int port) throws IOException {
        Socket s = new Socket(InetAddress.getLoopbackAddress(), port);
        s.setSoTimeout(10_000);
        cleanup.add(s);
        return s;
    }

    private GameRelay track(GameRelay r) {
        cleanup.add(r);
        return r;
    }

    @Test
    public void relayUrlFollowsServerScheme() {
        assertEquals("wss://punchclock.example/ws/game-relay?role=host&game=lf2",
                GameRelay.relayUrl("https://punchclock.example/", "role=host&game=lf2"));
        assertEquals("ws://127.0.0.1:7070/ws/game-relay?x=1", GameRelay.relayUrl("http://127.0.0.1:7070", "x=1"));
        assertEquals("wss://a.b/ws/game-relay?x=1", GameRelay.relayUrl("a.b", "x=1"));
        assertEquals(null, GameRelay.relayUrl(" ", "x=1"));
        assertEquals(null, GameRelay.relayUrl(null, "x=1"));
    }

    @Test
    public void hostAndGuestForwardTcpBothWaysWithMultipleConnections() throws Exception {
        runEndToEnd(new FakeRelayServer(), "http://relay.test");
    }

    /** 用真的伺服器跑一次（本機開發或部署後驗證時設定 CLASSICGAMES_RELAY_URL）。 */
    @Test
    public void liveServerEndToEndWhenConfigured() throws Exception {
        String url = System.getenv("CLASSICGAMES_RELAY_URL");
        Assume.assumeTrue("沒設定 CLASSICGAMES_RELAY_URL", url != null && !url.isBlank());
        runEndToEnd(RelayLink.WEBSOCKET, url);
    }

    private void runEndToEnd(RelayLink.Connector relay, String serverUrl) throws Exception {
        EchoGame game = new EchoGame();
        AtomicReference<GameRelay.Status> hostStatus = new AtomicReference<>();
        AtomicReference<GameRelay.Status> guestStatus = new AtomicReference<>();
        GameRelay host = track(GameRelay.host(relay, serverUrl, GameRelay.GAME_LF2, game.port(), hostStatus::set));
        assertTrue(host.code(), host.code().startsWith("LF2-"));
        assertTrue(host.status().ready);

        int local = freePort();
        GameRelay guest = track(GameRelay.guest(relay, serverUrl, host.code().toLowerCase(), local, guestStatus::set));
        assertEquals(host.code(), guest.code());
        waitFor("房主看到 1 位好友", () -> host.status().guests == 1);

        Socket a = client(local);
        Socket b = client(local);
        assertEquals("HELLO FROM A", exchange(a, "hello from a"));
        assertEquals("HELLO FROM B", exchange(b, "hello from b"));
        assertEquals("ROUND TWO", exchange(a, "round two"));
        waitFor("兩條連線", () -> host.status().connections == 2 && guest.status().connections == 2);
        assertEquals(2, game.accepted.size());

        // 大一點的資料會被切成多個 frame，順序不能亂
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 4000; i++) {
            big.append("abcdefghij");
        }
        assertEquals(big.toString().toUpperCase(), exchange(b, big.toString()));

        waitFor("量到延遲", () -> host.status().pingMs >= 0 && guest.status().pingMs >= 0);

        // 遊戲客戶端關掉 a：房主那邊連到遊戲的 socket 也要關
        a.close();
        waitFor("房主關掉對應的遊戲連線", () -> host.status().connections == 1);

        // 房主關房：加入者收到結束、本機埠釋放
        host.close();
        waitFor("加入者知道房間結束", () -> guestStatus.get() != null && guestStatus.get().ended);
        assertEquals("房主已關閉房間", guestStatus.get().message);
        assertTrue(guest.isClosed());
        assertPortReleased(local);
        assertEquals(-1, b.getInputStream().read());
    }

    @Test
    public void guestLeavingClosesHostSideGameConnections() throws Exception {
        FakeRelayServer relay = new FakeRelayServer();
        EchoGame game = new EchoGame();
        GameRelay host = track(GameRelay.host(relay, "http://x", "lf2", game.port(), null));
        int local = freePort();
        GameRelay guest = track(GameRelay.guest(relay, "http://x", host.code(), local, null));
        Socket a = client(local);
        assertEquals("PING", exchange(a, "ping"));
        waitFor("連上", () -> host.status().connections == 1);
        guest.close();
        assertEquals("已離開房間", guest.status().message);
        waitFor("房主收到好友離開", () -> host.status().guests == 0 && host.status().connections == 0);
        assertTrue("房主房間還在", host.status().ready);
        assertEquals(-1, a.getInputStream().read());
    }

    @Test
    public void wrongRoomCodeFailsWithServerMessage() throws Exception {
        FakeRelayServer relay = new FakeRelayServer();
        int local = freePort();
        try {
            GameRelay.guest(relay, "http://x", "LF2-NOPE", local, null);
            fail();
        } catch (IOException e) {
            assertEquals("找不到這個房間，請確認房號", e.getMessage());
        }
        // 失敗後本機埠要釋放
        assertPortReleased(local);
        try {
            GameRelay.guest(relay, "http://x", "  ", local, null);
            fail();
        } catch (IOException e) {
            assertEquals("請先輸入房號", e.getMessage());
        }
        try {
            GameRelay.host(relay, null, "lf2", 12345, null);
            fail();
        } catch (IOException e) {
            assertEquals("尚未設定雲端伺服器", e.getMessage());
        }
        relay.down = true;
        try {
            GameRelay.host(relay, "http://x", "lf2", 12345, null);
            fail();
        } catch (IOException e) {
            assertEquals("無法連上伺服器", e.getMessage());
        }
    }

    @Test
    public void busyLocalPortIsReportedBeforeConnecting() throws Exception {
        FakeRelayServer relay = new FakeRelayServer();
        GameRelay host = track(GameRelay.host(relay, "http://x", "lf2", 1, null));
        try (ServerSocket busy = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            int urlsBefore = relay.urls.size();
            try {
                GameRelay.guest(relay, "http://x", host.code(), busy.getLocalPort(), null);
                fail();
            } catch (IOException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("已被其他程式使用"));
            }
            assertEquals("埠被佔用時不連伺服器", urlsBefore, relay.urls.size());
        }
    }

    @Test
    public void hostWithoutRunningGameTellsWhatToDo() throws Exception {
        FakeRelayServer relay = new FakeRelayServer();
        int nobody = freePort();
        AtomicReference<GameRelay.Status> hs = new AtomicReference<>();
        GameRelay host = track(GameRelay.host(relay, "http://x", "lf2", nobody, hs::set));
        int local = freePort();
        track(GameRelay.guest(relay, "http://x", host.code(), local, null));
        Socket a = client(local);
        a.getOutputStream().write("hi".getBytes(StandardCharsets.UTF_8));
        assertEquals("房主連不到遊戲時，加入者的連線被關掉", -1, a.getInputStream().read());
        waitFor("房主狀態提示", () -> hs.get() != null && hs.get().message.contains("Network Game"));
        assertTrue(hs.get().message.contains("127.0.0.1:" + nobody));
    }
}
