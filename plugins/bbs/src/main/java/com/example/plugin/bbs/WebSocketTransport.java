package com.example.plugin.bbs;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * WebSocket 連線（#1656），用 JDK 內建 {@code java.net.http}，走系統 Proxy 設定。
 * PTT 的 {@code wss://ws.ptt.cc/bbs} 需要 {@code Origin: https://term.ptt.cc}。
 */
final class WebSocketTransport implements Transport {

    static final int CONNECT_TIMEOUT_SECONDS = 15;

    private final Listener listener;
    private final ExecutorService executor;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ByteArrayOutputStream binaryParts = new ByteArrayOutputStream();
    private final StringBuilder textParts = new StringBuilder();
    private volatile WebSocket socket;

    private WebSocketTransport(Listener listener) {
        this.listener = listener;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "bbs-websocket");
            t.setDaemon(true);
            return t;
        });
    }

    /** 連線（會阻塞到連上或失敗，請在背景執行緒呼叫）。 */
    static WebSocketTransport open(String url, Listener listener) throws IOException {
        WebSocketTransport t = new WebSocketTransport(listener);
        try {
            URI uri = URI.create(url.trim());
            HttpClient client = HttpClient.newBuilder()
                    .executor(t.executor)
                    .proxy(ProxySelector.getDefault())
                    .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
                    .build();
            t.socket = client.newWebSocketBuilder()
                    .header("Origin", originFor(uri))
                    .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
                    .buildAsync(uri, t.new Handler())
                    .get(CONNECT_TIMEOUT_SECONDS + 5L, TimeUnit.SECONDS);
            return t;
        } catch (Exception e) {
            t.shutdownExecutor();
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new IOException(friendly(cause), cause);
        }
    }

    /** PTT 只接受 term.ptt.cc 來源；其他站用自己的 https 網址當來源。 */
    static String originFor(URI uri) {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (host.equals("ws.ptt.cc") || host.endsWith(".ptt.cc")) {
            return "https://term.ptt.cc";
        }
        String scheme = "ws".equalsIgnoreCase(uri.getScheme()) ? "http" : "https";
        return scheme + "://" + uri.getRawAuthority();
    }

    static String friendly(Throwable t) {
        String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        if (t instanceof java.net.http.HttpTimeoutException || t instanceof java.util.concurrent.TimeoutException) {
            return "連線逾時";
        }
        if (t instanceof java.net.UnknownHostException) {
            return "找不到主機";
        }
        if (t instanceof java.net.ConnectException) {
            return "無法連線";
        }
        if (t instanceof javax.net.ssl.SSLException) {
            return "安全連線失敗（" + m + "）";
        }
        return m;
    }

    @Override
    public void send(byte[] data) throws IOException {
        WebSocket ws = socket;
        if (ws == null || closed.get()) {
            throw new IOException("尚未連線");
        }
        synchronized (this) {
            try {
                ws.sendBinary(ByteBuffer.wrap(data), true).get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IOException("送出失敗", e);
            }
        }
    }

    @Override
    public void keepAlive() {
        WebSocket ws = socket;
        if (ws != null && !closed.get()) {
            synchronized (this) {
                try {
                    ws.sendPing(ByteBuffer.allocate(0)).get(10, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                    // 下次送資料時再發現斷線
                }
            }
        }
    }

    @Override
    public void close() {
        finish("已中斷連線");
    }

    @Override
    public boolean isOpen() {
        return socket != null && !closed.get();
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
            shutdownExecutor();
        }
    }

    private void shutdownExecutor() {
        executor.shutdownNow();
    }

    boolean executorTerminated(long millis) throws InterruptedException {
        return executor.awaitTermination(millis, TimeUnit.MILLISECONDS);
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
                    listener.onBytes(all);
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            finish("對方結束連線");
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            finish("連線中斷（" + friendly(error) + "）");
        }
    }
}
