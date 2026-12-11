package com.example.plugin.classicgames;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * 免裝其他軟體的好友連線（#1713）：透過 PunchClock 伺服器的 {@code /ws/game-relay} 中繼 TCP。
 *
 * <ul>
 *   <li>房主（{@link #host}）：開房拿房號；好友每開一條連線，就在本機連到遊戲的 {@code 127.0.0.1:<埠>}，雙向轉發。</li>
 *   <li>加入者（{@link #guest}）：在本機開 {@code 127.0.0.1:<埠>} 等遊戲連進來，每條連線經中繼轉給房主。</li>
 * </ul>
 *
 * <p>協定與伺服器 {@code GameRelayHub} 相同：文字 frame 是 JSON 控制訊息，二進位 frame 是「4 bytes 連線編號＋資料」。
 * 每 3 秒送一次 ping 量延遲。全部背景執行緒都是 daemon，{@link #close()} 會關掉所有 socket 與 WebSocket。
 */
final class GameRelay implements AutoCloseable {

    static final String PATH = "/ws/game-relay";
    static final String GAME_LF2 = "lf2";
    static final int MAX_PAYLOAD = 16 * 1024;
    static final long PING_SECONDS = 3;
    static final int CONNECT_GAME_TIMEOUT_MS = 3000;
    static final long JOIN_TIMEOUT_SECONDS = 15;

    enum Role { HOST, GUEST }

    /** 畫面顯示用的狀態快照（不可變）。 */
    static final class Status {
        final Role role;
        /** 已開房／已加入（還在連線中為 false）。 */
        final boolean ready;
        /** 房間已結束（自己關閉、房主離開、斷線）。 */
        final boolean ended;
        final String code;
        final int guests;
        final int connections;
        /** 最近一次 ping 的往返毫秒；還沒量到為 -1。 */
        final long pingMs;
        final int port;
        final String message;

        Status(Role role, boolean ready, boolean ended, String code, int guests, int connections, long pingMs, int port,
               String message) {
            this.role = role;
            this.ready = ready;
            this.ended = ended;
            this.code = code;
            this.guests = guests;
            this.connections = connections;
            this.pingMs = pingMs;
            this.port = port;
            this.message = message == null ? "" : message;
        }

        @Override
        public String toString() {
            return role + (ready ? " ready" : "") + (ended ? " ended" : "") + " " + code + " guests=" + guests
                    + " conns=" + connections + " ping=" + pingMs + " " + message;
        }
    }

    private final Role role;
    private final int port;
    private final Consumer<Status> onStatus;
    private final LongSupplier clock;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Map<Integer, Conn> conns = new ConcurrentHashMap<>();
    private final AtomicInteger nextLocal = new AtomicInteger(1);
    private final CountDownLatch ready = new CountDownLatch(1);
    private volatile RelayLink link;
    private volatile ServerSocket listener;
    private volatile ScheduledExecutorService pinger;
    private volatile String code = "";
    private volatile int guests;
    private volatile long pingMs = -1;
    private volatile boolean isReady;
    private volatile String message = "";
    private volatile String error;
    /** 全部收尾完成（socket、監聽、WebSocket 都關了）。 */
    private volatile boolean finished;

    private GameRelay(Role role, int port, Consumer<Status> onStatus, LongSupplier clock) {
        this.role = role;
        this.port = port;
        this.onStatus = onStatus == null ? s -> { } : onStatus;
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    /** 伺服器網址（http/https）→ 中繼的 ws/wss 網址；沒有伺服器回傳 null。 */
    static String relayUrl(String serverUrl, String query) {
        if (serverUrl == null || serverUrl.trim().isEmpty()) {
            return null;
        }
        String s = serverUrl.trim();
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://")) {
            s = "wss://" + s.substring(8);
        } else if (lower.startsWith("http://")) {
            s = "ws://" + s.substring(7);
        } else if (!lower.startsWith("ws://") && !lower.startsWith("wss://")) {
            s = "wss://" + s;
        }
        return s + PATH + "?" + query;
    }

    /** 開房（阻塞到拿到房號或失敗）。 */
    static GameRelay host(RelayLink.Connector connector, String serverUrl, String game, int gamePort,
                          Consumer<Status> onStatus) throws IOException {
        GameRelay r = new GameRelay(Role.HOST, gamePort, onStatus, null);
        String url = relayUrl(serverUrl, "role=host&game=" + enc(game));
        if (url == null) {
            throw new IOException("尚未設定雲端伺服器");
        }
        r.message = "正在建立房間…";
        r.link = connector.connect(url, r.new Handler());
        r.awaitReady("建立房間");
        return r;
    }

    /** 加入房間：先開本機監聽（埠被佔用就直接失敗），再連中繼（阻塞到加入成功或失敗）。 */
    static GameRelay guest(RelayLink.Connector connector, String serverUrl, String roomCode, int localPort,
                           Consumer<Status> onStatus) throws IOException {
        String code = roomCode == null ? "" : roomCode.trim().toUpperCase(Locale.ROOT);
        if (code.isEmpty()) {
            throw new IOException("請先輸入房號");
        }
        String url = relayUrl(serverUrl, "role=guest&room=" + enc(code));
        if (url == null) {
            throw new IOException("尚未設定雲端伺服器");
        }
        GameRelay r = new GameRelay(Role.GUEST, localPort, onStatus, null);
        ServerSocket ss = new ServerSocket();
        try {
            // Windows 的 SO_REUSEADDR 會讓兩個程式搶同一個埠，所以只在 macOS／Linux 打開（剛離開又馬上加入時，
            // 舊連線還在 TIME_WAIT 也能重新監聽）
            ss.setReuseAddress(!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"));
            ss.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), localPort), 8);
        } catch (IOException e) {
            ss.close();
            throw new IOException("本機連接埠 " + localPort + " 已被其他程式使用，請換一個埠", e);
        }
        r.listener = ss;
        r.code = code;
        r.message = "正在加入房間…";
        try {
            r.link = connector.connect(url, r.new Handler());
            r.awaitReady("加入房間");
        } catch (IOException e) {
            r.close();
            throw e;
        }
        Thread t = new Thread(r::acceptLoop, "classicgames-relay-accept");
        t.setDaemon(true);
        t.start();
        return r;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private void awaitReady(String what) throws IOException {
        boolean got;
        try {
            got = ready.await(JOIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            got = false;
        }
        if (!got || !isReady) {
            String why = error != null ? error : got ? message : what + "逾時";
            closeQuietly();
            throw new IOException(why);
        }
        pinger = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "classicgames-relay-ping");
            t.setDaemon(true);
            return t;
        });
        pinger.scheduleWithFixedDelay(this::ping, 0, PING_SECONDS, TimeUnit.SECONDS);
    }

    Role role() {
        return role;
    }

    String code() {
        return code;
    }

    int port() {
        return port;
    }

    boolean isClosed() {
        return closed.get();
    }

    Status status() {
        return new Status(role, isReady && !closed.get(), finished, code, guests, conns.size(), pingMs, port,
                message);
    }

    private void publish() {
        try {
            onStatus.accept(status());
        } catch (RuntimeException ignored) {
            // 畫面更新失敗不影響連線
        }
    }

    private void ping() {
        JsonObject o = msg("ping");
        o.addProperty("ts", clock.getAsLong());
        send(o);
    }

    // ---- 加入者：本機監聽 ----

    private void acceptLoop() {
        ServerSocket ss = listener;
        while (!closed.get() && ss != null && !ss.isClosed()) {
            Socket s;
            try {
                s = ss.accept();
            } catch (IOException e) {
                break;
            }
            int id = nextLocal.getAndIncrement();
            Conn c = new Conn(id, s);
            conns.put(id, c);
            JsonObject o = msg("open");
            o.addProperty("c", id);
            send(o);
            message = "遊戲已連上，正在轉發";
            publish();
            c.startPump();
        }
    }

    // ---- 房主：好友開新連線時連到本機遊戲 ----

    private void openToGame(int id) {
        Conn c = new Conn(id, null);
        conns.put(id, c);
        Thread t = new Thread(() -> {
            Socket s = new Socket();
            try {
                s.setTcpNoDelay(true);
                s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), CONNECT_GAME_TIMEOUT_MS);
            } catch (IOException e) {
                try {
                    s.close();
                } catch (IOException ignored) {
                    // 沒差
                }
                conns.remove(id);
                sendClose(id);
                message = "好友連進來了，但本機遊戲沒有在 127.0.0.1:" + port
                        + " 等待連線：請先在 OpenLF2 選「Network Game」→「Host」";
                publish();
                return;
            }
            if (!c.attach(s)) {
                return;
            }
            message = "好友已連上遊戲";
            publish();
            c.startPump();
        }, "classicgames-relay-dial");
        t.setDaemon(true);
        t.start();
    }

    /** 一條轉發中的 TCP 連線。房主端在 socket 連上前收到的資料先暫存。 */
    private final class Conn {
        final int id;
        private Socket socket;
        private OutputStream out;
        private ByteArrayOutputStream pending = new ByteArrayOutputStream();
        private boolean done;

        Conn(int id, Socket socket) {
            this.id = id;
            if (socket != null) {
                attachNow(socket);
            }
        }

        private void attachNow(Socket s) {
            try {
                s.setTcpNoDelay(true);
                this.out = s.getOutputStream();
            } catch (IOException e) {
                this.out = null;
            }
            this.socket = s;
            this.pending = null;
        }

        synchronized boolean attach(Socket s) {
            if (done) {
                try {
                    s.close();
                } catch (IOException ignored) {
                    // 沒差
                }
                return false;
            }
            byte[] early = pending == null ? new byte[0] : pending.toByteArray();
            attachNow(s);
            if (early.length > 0) {
                write(early);
            }
            return true;
        }

        synchronized void write(byte[] data) {
            if (done) {
                return;
            }
            if (socket == null) {
                if (pending.size() + data.length > 1024 * 1024) {
                    shutdown(true);
                    return;
                }
                pending.write(data, 0, data.length);
                return;
            }
            try {
                out.write(data);
                out.flush();
            } catch (IOException | NullPointerException e) {
                shutdown(true);
            }
        }

        void startPump() {
            Thread t = new Thread(this::pump, "classicgames-relay-pump-" + id);
            t.setDaemon(true);
            t.start();
        }

        private void pump() {
            byte[] buf = new byte[MAX_PAYLOAD];
            try {
                InputStream in = socket.getInputStream();
                int n;
                while ((n = in.read(buf)) > 0) {
                    byte[] frame = new byte[n + 4];
                    ByteBuffer.wrap(frame).putInt(id);
                    System.arraycopy(buf, 0, frame, 4, n);
                    RelayLink l = link;
                    if (l == null) {
                        break;
                    }
                    l.sendBinary(frame);
                }
            } catch (IOException ignored) {
                // 遊戲關掉連線或中繼斷了
            }
            shutdown(true);
        }

        /** 關閉這條連線；{@code tellPeer} 為 true 時通知另一端。 */
        void shutdown(boolean tellPeer) {
            Socket s;
            synchronized (this) {
                if (done) {
                    return;
                }
                done = true;
                s = socket;
            }
            conns.remove(id);
            if (s != null) {
                try {
                    s.close();
                } catch (IOException ignored) {
                    // 沒差
                }
            }
            if (tellPeer && !closed.get()) {
                sendClose(id);
            }
            publish();
        }
    }

    // ---- 中繼訊息 ----

    private final class Handler implements RelayLink.Listener {
        @Override
        public void onText(String text) {
            JsonObject o;
            try {
                JsonElement e = JsonParser.parseString(text);
                o = e.isJsonObject() ? e.getAsJsonObject() : null;
            } catch (RuntimeException e) {
                o = null;
            }
            if (o == null || !o.has("t")) {
                return;
            }
            String t = o.get("t").getAsString();
            switch (t) {
                case "room":
                    code = str(o, "code");
                    isReady = true;
                    message = "房間已建立，等好友加入";
                    ready.countDown();
                    break;
                case "joined":
                    code = str(o, "code");
                    isReady = true;
                    message = "已加入房間";
                    ready.countDown();
                    break;
                case "guests":
                    guests = num(o, "n");
                    message = guests > 0 ? "好友已加入" : "好友已離開，等好友加入";
                    break;
                case "open":
                    if (role == Role.HOST) {
                        openToGame(num(o, "c"));
                    }
                    break;
                case "close": {
                    Conn c = conns.get(num(o, "c"));
                    if (c != null) {
                        c.shutdown(false);
                    }
                    if (o.has("msg")) {
                        message = str(o, "msg");
                    }
                    break;
                }
                case "pong":
                    if (o.has("ts")) {
                        pingMs = Math.max(0, clock.getAsLong() - o.get("ts").getAsLong());
                    }
                    break;
                case "error":
                    error = str(o, "msg");
                    message = error;
                    ready.countDown();
                    break;
                case "ended":
                    message = str(o, "msg");
                    closeQuietly();
                    break;
                default:
                    return;
            }
            publish();
        }

        @Override
        public void onBinary(byte[] frame) {
            if (frame.length < 4) {
                return;
            }
            int id = ByteBuffer.wrap(frame, 0, 4).getInt();
            Conn c = conns.get(id);
            if (c == null) {
                return;
            }
            byte[] data = new byte[frame.length - 4];
            System.arraycopy(frame, 4, data, 0, data.length);
            c.write(data);
        }

        @Override
        public void onClosed(String reason) {
            if (!closed.get()) {
                message = error != null ? error : isReady ? "與伺服器的連線中斷（" + reason + "）" : reason;
            }
            ready.countDown();
            closeQuietly();
        }
    }

    private void sendClose(int id) {
        JsonObject o = msg("close");
        o.addProperty("c", id);
        send(o);
    }

    private void send(JsonObject o) {
        RelayLink l = link;
        if (l == null || closed.get()) {
            return;
        }
        try {
            l.sendText(o.toString());
        } catch (IOException ignored) {
            // 斷線時由 onClosed 收尾
        }
    }

    private static JsonObject msg(String t) {
        JsonObject o = new JsonObject();
        o.addProperty("t", t);
        return o;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    private static int num(JsonObject o, String k) {
        try {
            return o.get(k).getAsInt();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    // ---- 收尾 ----

    private void closeListener() {
        ServerSocket ss = listener;
        if (ss != null) {
            try {
                ss.close();
            } catch (IOException ignored) {
                // 沒差
            }
        }
    }

    /** 使用者關閉房間／離開房間、切換遊戲或外掛停止。 */
    @Override
    public void close() {
        if (!closed.get()) {
            message = role == Role.HOST ? "已關閉房間" : "已離開房間";
        }
        closeQuietly();
    }

    private void closeQuietly() {
        if (!closed.compareAndSet(false, true)) {
            // 另一條執行緒正在收尾：呼叫端（例如加入失敗）要求的是「回來時本機埠已釋放」，這裡也關一次（可重複關）
            closeListener();
            return;
        }
        ScheduledExecutorService p = pinger;
        if (p != null) {
            p.shutdownNow();
        }
        closeListener();
        List<Conn> all = new ArrayList<>(conns.values());
        for (Conn c : all) {
            c.shutdown(false);
        }
        conns.clear();
        RelayLink l = link;
        if (l != null) {
            l.close();
        }
        ready.countDown();
        finished = true;
        publish();
    }
}
