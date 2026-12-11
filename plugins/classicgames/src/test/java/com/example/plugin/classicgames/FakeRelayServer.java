package com.example.plugin.classicgames;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 測試用的記憶體中繼伺服器：跟伺服器 {@code GameRelayHub} 相同協定（開房、加入、連線編號轉換、close、ping/pong、
 * 房主離開整房結束），每條連線用自己的單執行緒依序送訊息，模擬真的 WebSocket。
 */
final class FakeRelayServer implements RelayLink.Connector {

    final List<String> urls = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Map<String, Room> rooms = new HashMap<>();
    private int roomSeq;
    /** 設成 true：連線時直接丟 IOException（模擬伺服器沒開）。 */
    volatile boolean down;

    private final class Room {
        final String code;
        final Link host;
        final Map<Link, Map<Integer, Integer>> guests = new LinkedHashMap<>();
        final Map<Integer, Link> connGuest = new HashMap<>();
        final Map<Integer, Integer> connLocal = new HashMap<>();
        int next = 1;

        Room(String code, Link host) {
            this.code = code;
            this.host = host;
        }
    }

    final class Link implements RelayLink {
        final RelayLink.Listener listener;
        final ExecutorService out = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "fake-relay");
            t.setDaemon(true);
            return t;
        });
        final AtomicBoolean closed = new AtomicBoolean();
        Room room;
        boolean host;

        Link(RelayLink.Listener listener) {
            this.listener = listener;
        }

        void deliverText(JsonObject o) {
            String s = o.toString();
            if (!closed.get()) {
                out.execute(() -> listener.onText(s));
            }
        }

        void deliverBinary(byte[] b) {
            if (!closed.get()) {
                out.execute(() -> listener.onBinary(b));
            }
        }

        /** 伺服器端關閉這條連線。 */
        void serverClose(String reason) {
            if (closed.compareAndSet(false, true)) {
                out.execute(() -> listener.onClosed(reason));
                out.shutdown();
            }
        }

        @Override
        public void sendText(String text) throws IOException {
            if (closed.get()) {
                throw new IOException("closed");
            }
            onText(this, JsonParser.parseString(text).getAsJsonObject());
        }

        @Override
        public void sendBinary(byte[] frame) throws IOException {
            if (closed.get()) {
                throw new IOException("closed");
            }
            onBinary(this, frame);
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                left(this);
                out.execute(() -> listener.onClosed("已中斷連線"));
                out.shutdown();
            }
        }
    }

    static JsonObject msg(String t) {
        JsonObject o = new JsonObject();
        o.addProperty("t", t);
        return o;
    }

    @Override
    public RelayLink connect(String url, RelayLink.Listener listener) throws IOException {
        urls.add(url);
        if (down) {
            throw new IOException("無法連上伺服器");
        }
        Map<String, String> q = new HashMap<>();
        String query = URI.create(url).getRawQuery();
        for (String kv : query == null ? new String[0] : query.split("&")) {
            int i = kv.indexOf('=');
            q.put(kv.substring(0, i), URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
        }
        Link l = new Link(listener);
        synchronized (this) {
            if ("host".equals(q.get("role"))) {
                String code = "LF2-T" + String.format("%03d", ++roomSeq);
                Room r = new Room(code, l);
                rooms.put(code, r);
                l.room = r;
                l.host = true;
                JsonObject o = msg("room");
                o.addProperty("code", code);
                l.deliverText(o);
            } else {
                String code = q.getOrDefault("room", "").toUpperCase();
                Room r = rooms.get(code);
                if (r == null) {
                    JsonObject e = msg("error");
                    e.addProperty("msg", "找不到這個房間，請確認房號");
                    l.deliverText(e);
                    l.serverClose("伺服器結束連線");
                } else {
                    l.room = r;
                    r.guests.put(l, new HashMap<>());
                    JsonObject o = msg("joined");
                    o.addProperty("code", code);
                    l.deliverText(o);
                    JsonObject n = msg("guests");
                    n.addProperty("n", r.guests.size());
                    r.host.deliverText(n);
                }
            }
        }
        return l;
    }

    private synchronized void onText(Link l, JsonObject o) {
        Room r = l.room;
        if (r == null) {
            return;
        }
        String t = o.get("t").getAsString();
        int c = o.has("c") ? o.get("c").getAsInt() : -1;
        if (t.equals("ping")) {
            JsonObject p = msg("pong");
            p.add("ts", o.get("ts"));
            l.deliverText(p);
        } else if (t.equals("open") && !l.host) {
            int id = r.next++;
            r.guests.get(l).put(c, id);
            r.connGuest.put(id, l);
            r.connLocal.put(id, c);
            JsonObject x = msg("open");
            x.addProperty("c", id);
            r.host.deliverText(x);
        } else if (t.equals("close")) {
            if (l.host) {
                Link g = r.connGuest.remove(c);
                Integer local = r.connLocal.remove(c);
                if (g != null && local != null) {
                    r.guests.get(g).remove(local);
                    JsonObject x = msg("close");
                    x.addProperty("c", local);
                    g.deliverText(x);
                }
            } else {
                Integer id = r.guests.get(l).remove(c);
                if (id != null) {
                    r.connGuest.remove(id);
                    r.connLocal.remove(id);
                    JsonObject x = msg("close");
                    x.addProperty("c", id);
                    r.host.deliverText(x);
                }
            }
        }
    }

    private synchronized void onBinary(Link l, byte[] frame) {
        Room r = l.room;
        if (r == null || frame.length < 4) {
            return;
        }
        int c = ByteBuffer.wrap(frame, 0, 4).getInt();
        Link target;
        int id;
        if (l.host) {
            target = r.connGuest.get(c);
            Integer local = r.connLocal.get(c);
            if (target == null || local == null) {
                return;
            }
            id = local;
        } else {
            Integer x = r.guests.get(l).get(c);
            if (x == null) {
                return;
            }
            target = r.host;
            id = x;
        }
        byte[] out = frame.clone();
        ByteBuffer.wrap(out).putInt(id);
        target.deliverBinary(out);
    }

    private synchronized void left(Link l) {
        Room r = l.room;
        if (r == null) {
            return;
        }
        if (l.host) {
            rooms.remove(r.code);
            for (Link g : r.guests.keySet()) {
                JsonObject e = msg("ended");
                e.addProperty("msg", "房主已關閉房間");
                g.deliverText(e);
                g.serverClose("伺服器結束連線");
            }
            r.guests.clear();
        } else {
            Map<Integer, Integer> mine = r.guests.remove(l);
            if (mine != null) {
                for (Integer id : mine.values()) {
                    r.connGuest.remove(id);
                    r.connLocal.remove(id);
                    JsonObject x = msg("close");
                    x.addProperty("c", id);
                    r.host.deliverText(x);
                }
                JsonObject n = msg("guests");
                n.addProperty("n", r.guests.size());
                r.host.deliverText(n);
            }
        }
    }

    synchronized int rooms() {
        return rooms.size();
    }
}
