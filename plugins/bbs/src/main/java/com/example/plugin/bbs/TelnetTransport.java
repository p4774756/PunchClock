package com.example.plugin.bbs;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;

/** Telnet 連線（#1656）：{@code telnet://host[:port]}，預設連接埠 23。 */
final class TelnetTransport implements Transport {

    static final int CONNECT_TIMEOUT_MS = 15_000;

    private final Socket socket;
    private final OutputStream out;
    private final Listener listener;
    private final TelnetFilter filter = new TelnetFilter();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Thread reader;

    private TelnetTransport(Socket socket, Listener listener) throws IOException {
        this.socket = socket;
        this.out = socket.getOutputStream();
        this.listener = listener;
        InputStream in = socket.getInputStream();
        reader = new Thread(() -> readLoop(in), "bbs-telnet");
        reader.setDaemon(true);
    }

    static TelnetTransport open(String url, Listener listener) throws IOException {
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new IOException("網址格式不正確");
        }
        String host = uri.getHost();
        if (host == null) {
            throw new IOException("網址缺少主機名稱");
        }
        int port = uri.getPort() > 0 ? uri.getPort() : 23;
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setTcpNoDelay(true);
            s.setKeepAlive(true);
        } catch (IOException e) {
            s.close();
            throw new IOException(WebSocketTransport.friendly(e), e);
        }
        TelnetTransport t = new TelnetTransport(s, listener);
        t.reader.start();
        return t;
    }

    private void readLoop(InputStream in) {
        byte[] buf = new byte[8192];
        String reason = "對方結束連線";
        try {
            int n;
            while (!closed.get() && (n = in.read(buf)) >= 0) {
                ByteArrayOutputStream reply = new ByteArrayOutputStream();
                byte[] data = filter.filter(buf, 0, n, reply);
                if (reply.size() > 0) {
                    synchronized (this) {
                        out.write(reply.toByteArray());
                        out.flush();
                    }
                }
                if (data.length > 0 && !closed.get()) {
                    listener.onBytes(data);
                }
            }
        } catch (IOException e) {
            reason = closed.get() ? "已中斷連線" : "連線中斷（" + WebSocketTransport.friendly(e) + "）";
        }
        finish(reason);
    }

    @Override
    public void send(byte[] data) throws IOException {
        if (closed.get()) {
            throw new IOException("尚未連線");
        }
        synchronized (this) {
            out.write(TelnetFilter.escape(data));
            out.flush();
        }
    }

    @Override
    public void keepAlive() {
        if (closed.get()) {
            return;
        }
        try {
            synchronized (this) {
                out.write(new byte[] {(byte) TelnetFilter.IAC, (byte) TelnetFilter.NOP});
                out.flush();
            }
        } catch (IOException ignored) {
            // 讀取端會發現斷線
        }
    }

    @Override
    public void close() {
        finish("已中斷連線");
    }

    @Override
    public boolean isOpen() {
        return !closed.get() && !socket.isClosed();
    }

    boolean readerAlive() {
        return reader.isAlive();
    }

    void joinReader(long millis) throws InterruptedException {
        reader.join(millis);
    }

    private void finish(String reason) {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            // 已關
        }
        listener.onClosed(reason);
    }
}
