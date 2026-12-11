package com.example.server.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 遊戲 TCP 房間中繼（#1713）的狀態與規則，不碰 Jetty，方便單元測試。
 *
 * <p>房主（host）開房拿到短房號（例如 {@code LF2-7KQ2}），加入者（guest）用房號加入。一位加入者可以開多條 TCP
 * 連線，每條用連線編號區分：加入者端自己的編號（{@code c}）由伺服器換成房間內唯一的編號再轉給房主。
 *
 * <p>協定：文字 frame 是 JSON 控制訊息（{@code open}／{@code close}／{@code data}（base64）／{@code ping}），
 * 二進位 frame 是「4 bytes 連線編號（big-endian）＋資料」。全部只在記憶體，不落盤；房間數、每房人數、
 * 每人連線數、單一 frame 大小、每房頻寬都有上限，房主離線或閒置過久就整房清掉。
 */
public final class GameRelayHub {

    /** 對外送訊息的一端（WebSocket session）；實作要能被多執行緒呼叫。 */
    public interface Peer {
        void sendText(String json);

        void sendBinary(byte[] frame);

        void close(int code, String reason);
    }

    /** 中繼支援的遊戲：代號 → 房號前綴。 */
    static final Map<String, String> GAMES = Map.of("lf2", "LF2");
    static final String CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    static final int CODE_LENGTH = 4;

    public static final int MAX_ROOMS = 100;
    public static final int MAX_ROOMS_PER_IP = 3;
    public static final int MAX_GUESTS_PER_ROOM = 4;
    public static final int MAX_CONNS_PER_GUEST = 4;
    /** 單一資料 frame 的資料上限（不含 4 bytes 編號）。 */
    public static final int MAX_PAYLOAD = 64 * 1024;
    /** 文字 frame 上限（base64 資料或控制訊息）。 */
    public static final int MAX_TEXT = MAX_PAYLOAD * 4 / 3 + 1024;
    /** 每房頻寬：平均每秒位元組數與可以瞬間用掉的額度。 */
    static final long RATE_BYTES_PER_SEC = 512L * 1024;
    static final long RATE_BURST = 2L * 1024 * 1024;
    /** 房間沒有加入者也沒有資料往來超過這個時間就關閉。 */
    static final long ROOM_IDLE_MS = 30L * 60 * 1000;
    /** 房號輸錯太多次就暫時擋這個來源，避免猜房號。 */
    static final int JOIN_FAILS_LIMIT = 20;
    static final long JOIN_FAIL_WINDOW_MS = 10L * 60 * 1000;

    private final SecureRandom random;
    private final Map<String, Room> rooms = new HashMap<>();
    private final Map<String, Member> members = new HashMap<>();
    private final Map<String, int[]> joinFails = new HashMap<>();
    private final Map<String, Long> joinFailStart = new HashMap<>();

    public GameRelayHub() {
        this(new SecureRandom());
    }

    GameRelayHub(SecureRandom random) {
        this.random = random;
    }

    private static final class Room {
        final String code;
        final String hostSid;
        final Peer host;
        final String ip;
        final Map<String, Member> guests = new LinkedHashMap<>();
        /** 房間內連線編號 → 哪位加入者的哪個本地編號。 */
        final Map<Integer, int[]> connLocal = new HashMap<>();
        final Map<Integer, String> connGuest = new HashMap<>();
        int nextConn = 1;
        long lastActive;
        double tokens = RATE_BURST;
        long tokensAt;

        Room(String code, String hostSid, Peer host, String ip, long now) {
            this.code = code;
            this.hostSid = hostSid;
            this.host = host;
            this.ip = ip;
            this.lastActive = now;
            this.tokensAt = now;
        }

        boolean spend(int bytes, long now) {
            tokens = Math.min(RATE_BURST, tokens + (now - tokensAt) * RATE_BYTES_PER_SEC / 1000.0);
            tokensAt = now;
            if (tokens < bytes) {
                return false;
            }
            tokens -= bytes;
            return true;
        }
    }

    private static final class Member {
        final String sid;
        final Peer peer;
        final boolean host;
        final Room room;
        /** 加入者本地編號 → 房間編號。 */
        final Map<Integer, Integer> localToRoom = new HashMap<>();

        Member(String sid, Peer peer, boolean host, Room room) {
            this.sid = sid;
            this.peer = peer;
            this.host = host;
            this.room = room;
        }
    }

    /** 要在鎖外送出的訊息（送出可能阻塞，不能卡住整個中繼）。 */
    private static final class Out {
        final List<Runnable> actions = new ArrayList<>();

        void text(Peer p, JsonObject o) {
            String s = o.toString();
            actions.add(() -> p.sendText(s));
        }

        void binary(Peer p, byte[] frame) {
            actions.add(() -> p.sendBinary(frame));
        }

        void close(Peer p, int code, String reason) {
            actions.add(() -> p.close(code, reason));
        }

        void flush() {
            for (Runnable r : actions) {
                try {
                    r.run();
                } catch (RuntimeException ignored) {
                    // 對方已斷線：之後的 onClose 會清掉
                }
            }
        }
    }

    static JsonObject msg(String type) {
        JsonObject o = new JsonObject();
        o.addProperty("t", type);
        return o;
    }

    static JsonObject error(String text) {
        JsonObject o = msg("error");
        o.addProperty("msg", text);
        return o;
    }

    // ---- 連線 ----

    /** 房主連上：開房並回傳房號；失敗時送錯誤並關閉，回傳 null。 */
    public String host(String sid, Peer peer, String ip, String game, long now) {
        Out out = new Out();
        String code = null;
        synchronized (this) {
            String prefix = game == null ? null : GAMES.get(game.toLowerCase(Locale.ROOT));
            if (prefix == null) {
                out.text(peer, error("不支援的遊戲"));
                out.close(peer, 1008, "game");
            } else if (rooms.size() >= MAX_ROOMS) {
                out.text(peer, error("目前房間已滿，請稍後再試"));
                out.close(peer, 1013, "busy");
            } else if (roomsFrom(ip) >= MAX_ROOMS_PER_IP) {
                out.text(peer, error("同一個網路開的房間太多了，請先關閉其他房間"));
                out.close(peer, 1013, "busy");
            } else {
                code = newCode(prefix);
                Room room = new Room(code, sid, peer, ip, now);
                rooms.put(code, room);
                members.put(sid, new Member(sid, peer, true, room));
                JsonObject o = msg("room");
                o.addProperty("code", code);
                o.addProperty("maxGuests", MAX_GUESTS_PER_ROOM);
                out.text(peer, o);
            }
        }
        out.flush();
        return code;
    }

    /** 加入者連上：成功回傳 true；房號不對時送錯誤並關閉。 */
    public boolean guest(String sid, Peer peer, String ip, String rawCode, long now) {
        Out out = new Out();
        boolean ok = false;
        synchronized (this) {
            String code = normalizeCode(rawCode);
            Room room = code == null ? null : rooms.get(code);
            if (joinLocked(ip, now)) {
                out.text(peer, error("房號輸錯太多次，請過幾分鐘再試"));
                out.close(peer, 1008, "locked");
            } else if (room == null) {
                recordJoinFail(ip, now);
                out.text(peer, error("找不到這個房間，請確認房號"));
                out.close(peer, 1008, "room");
            } else if (room.guests.size() >= MAX_GUESTS_PER_ROOM) {
                out.text(peer, error("房間人數已滿"));
                out.close(peer, 1013, "full");
            } else {
                Member m = new Member(sid, peer, false, room);
                room.guests.put(sid, m);
                members.put(sid, m);
                room.lastActive = now;
                JsonObject o = msg("joined");
                o.addProperty("code", room.code);
                out.text(peer, o);
                out.text(room.host, guestsMsg(room));
                ok = true;
            }
        }
        out.flush();
        return ok;
    }

    /** WebSocket 關閉（或出錯）。 */
    public void closed(String sid) {
        Out out = new Out();
        synchronized (this) {
            Member m = members.remove(sid);
            if (m != null) {
                if (m.host) {
                    closeRoom(m.room, "房主已關閉房間", out, false);
                } else {
                    removeGuest(m, out);
                }
            }
        }
        out.flush();
    }

    // ---- 訊息 ----

    public void text(String sid, String text, long now) {
        Out out = new Out();
        synchronized (this) {
            Member m = members.get(sid);
            if (m == null) {
                return;
            }
            JsonObject o;
            try {
                JsonElement e = text == null || text.length() > MAX_TEXT ? null : JsonParser.parseString(text);
                o = e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
            } catch (RuntimeException e) {
                o = null;
            }
            if (o == null || !o.has("t")) {
                out.text(m.peer, error("看不懂的訊息"));
            } else {
                handle(m, o, now, out);
            }
        }
        out.flush();
    }

    public void binary(String sid, byte[] frame, long now) {
        Out out = new Out();
        synchronized (this) {
            Member m = members.get(sid);
            if (m == null || frame == null || frame.length < 4) {
                return;
            }
            int c = ByteBuffer.wrap(frame, 0, 4).getInt();
            byte[] payload = new byte[frame.length - 4];
            System.arraycopy(frame, 4, payload, 0, payload.length);
            forward(m, c, payload, now, out);
        }
        out.flush();
    }

    private void handle(Member m, JsonObject o, long now, Out out) {
        String t = str(o, "t");
        int c = o.has("c") ? intOr(o, "c", -1) : -1;
        switch (t) {
            case "ping": {
                JsonObject p = msg("pong");
                if (o.has("ts")) {
                    p.add("ts", o.get("ts"));
                }
                out.text(m.peer, p);
                break;
            }
            case "open":
                if (!m.host) {
                    openFromGuest(m, c, now, out);
                }
                break;
            case "close":
                closeConn(m, c, out);
                break;
            case "data": {
                byte[] payload;
                try {
                    payload = Base64.getDecoder().decode(str(o, "b64"));
                } catch (IllegalArgumentException e) {
                    out.text(m.peer, error("資料格式錯誤"));
                    return;
                }
                forward(m, c, payload, now, out);
                break;
            }
            default:
                out.text(m.peer, error("不支援的訊息：" + t));
        }
    }

    private void openFromGuest(Member g, int local, long now, Out out) {
        Room room = g.room;
        if (local < 0) {
            out.text(g.peer, error("連線編號不正確"));
            return;
        }
        if (g.localToRoom.containsKey(local)) {
            return;
        }
        if (g.localToRoom.size() >= MAX_CONNS_PER_GUEST) {
            JsonObject r = msg("close");
            r.addProperty("c", local);
            r.addProperty("msg", "同時連線數已達上限");
            out.text(g.peer, r);
            return;
        }
        int id = room.nextConn++;
        g.localToRoom.put(local, id);
        room.connLocal.put(id, new int[] {local});
        room.connGuest.put(id, g.sid);
        room.lastActive = now;
        JsonObject o = msg("open");
        o.addProperty("c", id);
        out.text(room.host, o);
    }

    /** 任一端要求關閉一條連線：通知另一端並清掉對應。 */
    private void closeConn(Member m, int c, Out out) {
        Room room = m.room;
        if (m.host) {
            String guestSid = room.connGuest.remove(c);
            int[] local = room.connLocal.remove(c);
            Member g = guestSid == null ? null : room.guests.get(guestSid);
            if (g != null && local != null) {
                g.localToRoom.remove(local[0]);
                JsonObject o = msg("close");
                o.addProperty("c", local[0]);
                out.text(g.peer, o);
            }
        } else {
            Integer id = m.localToRoom.remove(c);
            if (id != null) {
                room.connGuest.remove(id);
                room.connLocal.remove(id);
                JsonObject o = msg("close");
                o.addProperty("c", id);
                out.text(room.host, o);
            }
        }
    }

    private void forward(Member m, int c, byte[] payload, long now, Out out) {
        Room room = m.room;
        if (payload.length > MAX_PAYLOAD) {
            out.text(m.peer, error("單次資料太大"));
            closeConn(m, c, out);
            return;
        }
        Peer target;
        int targetId;
        if (m.host) {
            String guestSid = room.connGuest.get(c);
            int[] local = room.connLocal.get(c);
            Member g = guestSid == null ? null : room.guests.get(guestSid);
            if (g == null || local == null) {
                return; // 連線已關：丟掉晚到的資料
            }
            target = g.peer;
            targetId = local[0];
        } else {
            Integer id = m.localToRoom.get(c);
            if (id == null) {
                return;
            }
            target = room.host;
            targetId = id;
        }
        if (!room.spend(payload.length, now)) {
            out.text(m.peer, error("傳輸量超過上限，這條連線已中斷"));
            closeConn(m, c, out);
            // 自己這一端也要知道連線沒了
            JsonObject self = msg("close");
            self.addProperty("c", c);
            out.text(m.peer, self);
            return;
        }
        room.lastActive = now;
        byte[] frame = new byte[payload.length + 4];
        ByteBuffer.wrap(frame).putInt(targetId);
        System.arraycopy(payload, 0, frame, 4, payload.length);
        out.binary(target, frame);
    }

    // ---- 清理 ----

    /** 定期呼叫：關掉閒置太久的房間。回傳關掉的房間數。 */
    public int sweep(long now) {
        Out out = new Out();
        int n = 0;
        synchronized (this) {
            for (Room room : new ArrayList<>(rooms.values())) {
                if (room.guests.isEmpty() && now - room.lastActive > ROOM_IDLE_MS) {
                    members.remove(room.hostSid);
                    closeRoom(room, "房間閒置太久，已自動關閉", out, true);
                    n++;
                }
            }
            Iterator<Map.Entry<String, Long>> it = joinFailStart.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, Long> e = it.next();
                if (now - e.getValue() > JOIN_FAIL_WINDOW_MS) {
                    joinFails.remove(e.getKey());
                    it.remove();
                }
            }
        }
        out.flush();
        return n;
    }

    private void closeRoom(Room room, String reason, Out out, boolean notifyHost) {
        rooms.remove(room.code);
        for (Member g : room.guests.values()) {
            members.remove(g.sid);
            JsonObject o = msg("ended");
            o.addProperty("msg", reason);
            out.text(g.peer, o);
            out.close(g.peer, 1000, "ended");
        }
        room.guests.clear();
        room.connGuest.clear();
        room.connLocal.clear();
        if (notifyHost) {
            // 房主還連著（例如閒置清理）就告訴他
            JsonObject o = msg("ended");
            o.addProperty("msg", reason);
            out.text(room.host, o);
            out.close(room.host, 1000, "ended");
        }
    }

    private void removeGuest(Member g, Out out) {
        Room room = g.room;
        room.guests.remove(g.sid);
        for (Integer id : g.localToRoom.values()) {
            room.connGuest.remove(id);
            room.connLocal.remove(id);
            JsonObject o = msg("close");
            o.addProperty("c", id);
            out.text(room.host, o);
        }
        g.localToRoom.clear();
        if (rooms.containsKey(room.code)) {
            out.text(room.host, guestsMsg(room));
        }
    }

    private static JsonObject guestsMsg(Room room) {
        JsonObject o = msg("guests");
        o.addProperty("n", room.guests.size());
        return o;
    }

    // ---- 房號與防猜 ----

    private String newCode(String prefix) {
        for (;;) {
            StringBuilder b = new StringBuilder(prefix).append('-');
            for (int i = 0; i < CODE_LENGTH; i++) {
                b.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            }
            String code = b.toString();
            if (!rooms.containsKey(code)) {
                return code;
            }
        }
    }

    /** 大小寫、空白、全形破折號都接受；只打四碼時補上 LF2-。 */
    static String normalizeCode(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().toUpperCase(Locale.ROOT).replace('－', '-').replace(" ", "");
        if (s.matches("[A-Z0-9]{" + CODE_LENGTH + "}")) {
            s = "LF2-" + s;
        }
        if (!s.matches("[A-Z0-9]{2,6}-[A-Z0-9]{" + CODE_LENGTH + "}")) {
            return null;
        }
        return s;
    }

    private int roomsFrom(String ip) {
        int n = 0;
        for (Room r : rooms.values()) {
            if (r.ip != null && r.ip.equals(ip)) {
                n++;
            }
        }
        return n;
    }

    private boolean joinLocked(String ip, long now) {
        Long start = joinFailStart.get(ip);
        if (start == null || now - start > JOIN_FAIL_WINDOW_MS) {
            return false;
        }
        int[] n = joinFails.get(ip);
        return n != null && n[0] >= JOIN_FAILS_LIMIT;
    }

    private void recordJoinFail(String ip, long now) {
        Long start = joinFailStart.get(ip);
        if (start == null || now - start > JOIN_FAIL_WINDOW_MS) {
            joinFailStart.put(ip, now);
            joinFails.put(ip, new int[] {0});
        }
        joinFails.get(ip)[0]++;
    }

    // ---- 查詢（測試、狀態用） ----

    public synchronized int rooms() {
        return rooms.size();
    }

    public synchronized int guests(String code) {
        Room r = rooms.get(code);
        return r == null ? -1 : r.guests.size();
    }

    public synchronized int openConnections(String code) {
        Room r = rooms.get(code);
        return r == null ? -1 : r.connGuest.size();
    }

    public synchronized int members() {
        return members.size();
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    private static int intOr(JsonObject o, String k, int def) {
        try {
            return o.get(k).getAsInt();
        } catch (RuntimeException e) {
            return def;
        }
    }
}
