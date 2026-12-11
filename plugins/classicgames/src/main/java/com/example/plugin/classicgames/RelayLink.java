package com.example.plugin.classicgames;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 到伺服器遊戲中繼（{@code /ws/game-relay}）的一條 WebSocket（#1713）。用 JDK 內建 {@code java.net.http}，走系統 Proxy。
 * 送出會依序排隊（JDK WebSocket 不允許同時送兩個 frame），收到的訊息在單一背景執行緒依序交給 {@link Listener}。
 */
interface RelayLink {

    interface Listener {
        void onText(String text);

        void onBinary(byte[] frame);

        /** 連線結束（對方關閉、網路斷線或自己呼叫 close），只會呼叫一次。 */
        void onClosed(String reason);
    }

    /** 建立連線（阻塞到連上或失敗，請在背景執行緒呼叫）。 */
    interface Connector {
        RelayLink connect(String url, Listener listener) throws IOException;
    }

    void sendText(String text) throws IOException;

    void sendBinary(byte[] frame) throws IOException;

    void close();

    Connector WEBSOCKET = WsRelayLink::open;

    /** JDK WebSocket 實作。 */
    final class WsRelayLink implements RelayLink {
        static final int CONNECT_TIMEOUT_SECONDS = 15;

        private final Listener listener;
        private final ExecutorService executor;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final ByteArrayOutputStream binaryParts = new ByteArrayOutputStream();
        private final StringBuilder textParts = new StringBuilder();
        private volatile WebSocket socket;

        private WsRelayLink(Listener listener) {
            this.listener = listener;
            this.executor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "classicgames-relay-ws");
                t.setDaemon(true);
                return t;
            });
        }

        static RelayLink open(String url, Listener listener) throws IOException {
            WsRelayLink l = new WsRelayLink(listener);
            try {
                HttpClient client = HttpClient.newBuilder()
                        .executor(l.executor)
                        .proxy(ProxySelector.getDefault())
                        .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
                        .build();
                l.socket = client.newWebSocketBuilder()
                        .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
                        .buildAsync(URI.create(url), l.new Handler())
                        .get(CONNECT_TIMEOUT_SECONDS + 5L, TimeUnit.SECONDS);
                return l;
            } catch (Exception e) {
                l.executor.shutdownNow();
                Throwable c = e.getCause() != null ? e.getCause() : e;
                throw new IOException(friendly(c), c);
            }
        }

        static String friendly(Throwable t) {
            if (t instanceof java.net.http.HttpTimeoutException || t instanceof java.util.concurrent.TimeoutException) {
                return "連線逾時";
            }
            if (t instanceof java.net.UnknownHostException) {
                return "找不到伺服器";
            }
            if (t instanceof java.net.ConnectException) {
                return "無法連上伺服器";
            }
            if (t instanceof java.net.http.WebSocketHandshakeException) {
                return "伺服器還不支援好友連線，請等伺服器更新";
            }
            String m = t.getMessage();
            return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
        }

        @Override
        public synchronized void sendText(String text) throws IOException {
            WebSocket ws = socket;
            if (ws == null || closed.get()) {
                throw new IOException("尚未連線");
            }
            try {
                ws.sendText(text, true).get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IOException("送出失敗", e);
            }
        }

        @Override
        public synchronized void sendBinary(byte[] frame) throws IOException {
            WebSocket ws = socket;
            if (ws == null || closed.get()) {
                throw new IOException("尚未連線");
            }
            try {
                ws.sendBinary(ByteBuffer.wrap(frame), true).get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IOException("送出失敗", e);
            }
        }

        @Override
        public void close() {
            finish("已中斷連線");
        }

        private void finish(String reason) {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            WebSocket ws = socket;
            if (ws != null) {
                try {
                    ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").orTimeout(2, TimeUnit.SECONDS);
                } catch (RuntimeException ignored) {
                    // 已經斷了
                }
                ws.abort();
            }
            try {
                listener.onClosed(reason);
            } finally {
                executor.shutdownNow();
            }
        }

        private final class Handler implements WebSocket.Listener {
            @Override
            public void onOpen(WebSocket webSocket) {
                webSocket.request(1);
            }

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                textParts.append(data);
                if (last) {
                    String s = textParts.toString();
                    textParts.setLength(0);
                    if (!closed.get()) {
                        listener.onText(s);
                    }
                }
                webSocket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
                byte[] b = new byte[data.remaining()];
                data.get(b);
                binaryParts.write(b, 0, b.length);
                if (last) {
                    byte[] all = binaryParts.toByteArray();
                    binaryParts.reset();
                    if (!closed.get()) {
                        listener.onBinary(all);
                    }
                }
                webSocket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                finish("伺服器結束連線");
                return null;
            }

            @Override
            public void onError(WebSocket webSocket, Throwable error) {
                finish("連線中斷：" + friendly(error));
            }
        }
    }
}
