package com.example.server.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 中繼規則：開房、加入、多客端多連線轉發、關閉通知、限制與閒置清理（不開伺服器）。 */
public class GameRelayHubTest {

    static final class FakePeer implements GameRelayHub.Peer {
        final List<JsonObject> texts = new ArrayList<>();
        final List<byte[]> binaries = new ArrayList<>();
        int closedCode = -1;

        @Override
        public void sendText(String json) {
            texts.add(JsonParser.parseString(json).getAsJsonObject());
        }

        @Override
        public void sendBinary(byte[] frame) {
            binaries.add(frame);
        }

        @Override
        public void close(int code, String reason) {
            closedCode = code;
        }

        JsonObject last(String type) {
            for (int i = texts.size() - 1; i >= 0; i--) {
                if (texts.get(i).get("t").getAsString().equals(type)) {
                    return texts.get(i);
                }
            }
            return null;
        }

        int count(String type) {
            int n = 0;
            for (JsonObject o : texts) {
                if (o.get("t").getAsString().equals(type)) {
                    n++;
                }
            }
            return n;
        }
    }

    static byte[] frame(int c, String s) {
        byte[] p = s.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(4 + p.length).putInt(c).put(p).array();
    }

    static int conn(byte[] f) {
        return ByteBuffer.wrap(f, 0, 4).getInt();
    }

    static String payload(byte[] f) {
        return new String(f, 4, f.length - 4, StandardCharsets.UTF_8);
    }

    private final GameRelayHub hub = new GameRelayHub(new SecureRandom(new byte[] {1}));

    @Test
    public void hostGetsShortRoomCode() {
        FakePeer h = new FakePeer();
        String code = hub.host("h", h, "1.1.1.1", "lf2", 0);
        assertNotNull(code);
        assertTrue(code, code.matches("LF2-[" + GameRelayHub.CODE_ALPHABET + "]{4}"));
        assertEquals(code, h.last("room").get("code").getAsString());
        assertEquals(1, hub.rooms());
    }

    @Test
    public void unknownGameAndMissingRoomAreRejected() {
        FakePeer h = new FakePeer();
        assertNull(hub.host("h", h, "ip", "doom", 0));
        assertEquals(1008, h.closedCode);
        FakePeer g = new FakePeer();
        assertFalse(hub.guest("g", g, "ip", "LF2-ZZZZ", 0));
        assertEquals("找不到這個房間，請確認房號", g.last("error").get("msg").getAsString());
        assertEquals(0, hub.members());
    }

    @Test
    public void guestDataIsMultiplexedPerConnectionBothWays() {
        FakePeer h = new FakePeer();
        String code = hub.host("h", h, "ip-h", "lf2", 0);
        FakePeer a = new FakePeer();
        FakePeer b = new FakePeer();
        assertTrue(hub.guest("a", a, "ip-a", code.toLowerCase(), 0));
        assertTrue(hub.guest("b", b, "ip-b", code.substring(4), 0)); // 只打四碼也行
        assertEquals(2, h.last("guests").get("n").getAsInt());

        hub.text("a", "{\"t\":\"open\",\"c\":7}", 1);
        hub.text("b", "{\"t\":\"open\",\"c\":7}", 1); // 不同加入者用同一個本地編號
        assertEquals(2, h.count("open"));
        int ca = h.texts.get(h.texts.size() - 2).get("c").getAsInt();
        int cb = h.last("open").get("c").getAsInt();
        assertTrue(ca != cb);
        assertEquals(2, hub.openConnections(code));

        hub.binary("a", frame(7, "hello-from-a"), 2);
        hub.binary("b", frame(7, "hello-from-b"), 2);
        assertEquals(ca, conn(h.binaries.get(0)));
        assertEquals("hello-from-a", payload(h.binaries.get(0)));
        assertEquals(cb, conn(h.binaries.get(1)));

        hub.binary("h", frame(cb, "to-b"), 3);
        assertEquals(0, a.binaries.size());
        assertEquals(7, conn(b.binaries.get(0)));
        assertEquals("to-b", payload(b.binaries.get(0)));

        // base64 文字資料也可以
        hub.text("h", "{\"t\":\"data\",\"c\":" + ca + ",\"b64\":\""
                + Base64.getEncoder().encodeToString("txt".getBytes()) + "\"}", 4);
        assertEquals("txt", payload(a.binaries.get(0)));
    }

    @Test
    public void closingConnectionNotifiesOtherSide() {
        FakePeer h = new FakePeer();
        String code = hub.host("h", h, "ip", "lf2", 0);
        FakePeer g = new FakePeer();
        hub.guest("g", g, "ip2", code, 0);
        hub.text("g", "{\"t\":\"open\",\"c\":1}", 0);
        hub.text("g", "{\"t\":\"open\",\"c\":2}", 0);
        int c2 = h.last("open").get("c").getAsInt();
        hub.text("h", "{\"t\":\"close\",\"c\":" + c2 + "}", 0);
        assertEquals(2, g.last("close").get("c").getAsInt());
        hub.text("g", "{\"t\":\"close\",\"c\":1}", 0);
        assertEquals(1, h.count("close"));
        assertEquals(0, hub.openConnections(code));
        // 已關閉的連線資料丟掉
        hub.binary("g", frame(1, "late"), 0);
        assertEquals(0, h.binaries.size());
    }

    @Test
    public void guestLeavingClosesItsConnectionsAndHostLeavingEndsRoom() {
        FakePeer h = new FakePeer();
        String code = hub.host("h", h, "ip", "lf2", 0);
        FakePeer g1 = new FakePeer();
        FakePeer g2 = new FakePeer();
        hub.guest("g1", g1, "x", code, 0);
        hub.guest("g2", g2, "y", code, 0);
        hub.text("g1", "{\"t\":\"open\",\"c\":1}", 0);
        hub.closed("g1");
        assertEquals(1, h.count("close"));
        assertEquals(1, h.last("guests").get("n").getAsInt());
        hub.closed("h");
        assertEquals(0, hub.rooms());
        assertEquals("房主已關閉房間", g2.last("ended").get("msg").getAsString());
        assertEquals(1000, g2.closedCode);
        assertEquals(0, hub.members());
    }

    @Test
    public void pingIsEchoedForLatency() {
        FakePeer h = new FakePeer();
        hub.host("h", h, "ip", "lf2", 0);
        hub.text("h", "{\"t\":\"ping\",\"ts\":12345}", 0);
        assertEquals(12345L, h.last("pong").get("ts").getAsLong());
        hub.text("h", "not json", 0);
        assertNotNull(h.last("error"));
    }

    @Test
    public void limitsOnGuestsConnectionsRoomsAndFrameSize() {
        FakePeer h = new FakePeer();
        String code = hub.host("h", h, "ip", "lf2", 0);
        for (int i = 0; i < GameRelayHub.MAX_GUESTS_PER_ROOM; i++) {
            assertTrue(hub.guest("g" + i, new FakePeer(), "g", code, 0));
        }
        FakePeer extra = new FakePeer();
        assertFalse(hub.guest("gx", extra, "g", code, 0));
        assertEquals("房間人數已滿", extra.last("error").get("msg").getAsString());

        FakePeer g0 = new FakePeer();
        GameRelayHub hub2 = new GameRelayHub();
        String c2 = hub2.host("h", new FakePeer(), "ip", "lf2", 0);
        hub2.guest("g", g0, "ip", c2, 0);
        for (int i = 0; i < GameRelayHub.MAX_CONNS_PER_GUEST + 1; i++) {
            hub2.text("g", "{\"t\":\"open\",\"c\":" + i + "}", 0);
        }
        assertEquals(GameRelayHub.MAX_CONNS_PER_GUEST, hub2.openConnections(c2));
        assertEquals("同時連線數已達上限", g0.last("close").get("msg").getAsString());

        byte[] big = new byte[GameRelayHub.MAX_PAYLOAD + 5];
        hub2.binary("g", big, 0);
        assertEquals("單次資料太大", g0.last("error").get("msg").getAsString());

        // 同一來源開房數
        GameRelayHub hub3 = new GameRelayHub();
        for (int i = 0; i < GameRelayHub.MAX_ROOMS_PER_IP; i++) {
            assertNotNull(hub3.host("h" + i, new FakePeer(), "same", "lf2", 0));
        }
        assertNull(hub3.host("hx", new FakePeer(), "same", "lf2", 0));
        assertNotNull(hub3.host("hy", new FakePeer(), "other", "lf2", 0));
        // 全站房間數
        GameRelayHub hub4 = new GameRelayHub();
        for (int i = 0; i < GameRelayHub.MAX_ROOMS; i++) {
            assertNotNull(hub4.host("h" + i, new FakePeer(), "ip" + i, "lf2", 0));
        }
        assertNull(hub4.host("full", new FakePeer(), "new", "lf2", 0));
    }

    @Test
    public void bandwidthCapClosesTheConnection() {
        FakePeer h = new FakePeer();
        String code = hub.host("h", h, "ip", "lf2", 0);
        FakePeer g = new FakePeer();
        hub.guest("g", g, "x", code, 0);
        hub.text("g", "{\"t\":\"open\",\"c\":1}", 0);
        byte[] chunk = new byte[GameRelayHub.MAX_PAYLOAD + 4];
        chunk[3] = 1; // 連線編號 1
        int sent = 0;
        for (int i = 0; i < 100 && g.last("error") == null; i++) {
            hub.binary("g", chunk, 0); // 同一毫秒狂送，超過瞬間額度
            sent++;
        }
        assertTrue(sent < 100);
        assertEquals("傳輸量超過上限，這條連線已中斷", g.last("error").get("msg").getAsString());
        assertEquals(0, hub.openConnections(code));
        assertEquals(1, h.count("close"));
    }

    @Test
    public void wrongCodesLockOutGuessing() {
        for (int i = 0; i < GameRelayHub.JOIN_FAILS_LIMIT; i++) {
            hub.guest("g" + i, new FakePeer(), "bad", "LF2-AAAA", 1000);
        }
        FakePeer h = new FakePeer();
        String code = hub.host("h", h, "ip", "lf2", 1000);
        FakePeer g = new FakePeer();
        assertFalse(hub.guest("g", g, "bad", code, 2000));
        assertEquals("房號輸錯太多次，請過幾分鐘再試", g.last("error").get("msg").getAsString());
        assertTrue("其他來源不受影響", hub.guest("ok", new FakePeer(), "good", code, 2000));
        hub.sweep(1000 + GameRelayHub.JOIN_FAIL_WINDOW_MS + 1);
        assertTrue("時間過了就解鎖", hub.guest("g2", new FakePeer(), "bad", code, 1000 + GameRelayHub.JOIN_FAIL_WINDOW_MS + 2));
    }

    @Test
    public void idleEmptyRoomsAreSweptButActiveOnesStay() {
        FakePeer idle = new FakePeer();
        hub.host("idle", idle, "a", "lf2", 0);
        FakePeer busy = new FakePeer();
        String busyCode = hub.host("busy", busy, "b", "lf2", 0);
        hub.guest("g", new FakePeer(), "c", busyCode, 0);
        assertEquals(0, hub.sweep(GameRelayHub.ROOM_IDLE_MS));
        assertEquals(1, hub.sweep(GameRelayHub.ROOM_IDLE_MS + 1));
        assertEquals("房間閒置太久，已自動關閉", idle.last("ended").get("msg").getAsString());
        assertEquals(1000, idle.closedCode);
        assertEquals(1, hub.rooms());
        hub.closed("idle"); // 之後的 onClose 不出錯
        assertEquals(2, hub.members());
    }

    @Test
    public void normalizeCodeAcceptsCommonTypos() {
        assertEquals("LF2-AB12", GameRelayHub.normalizeCode(" lf2-ab12 "));
        assertEquals("LF2-AB12", GameRelayHub.normalizeCode("ab12"));
        assertEquals("LF2-AB12", GameRelayHub.normalizeCode("LF2－AB12"));
        assertNull(GameRelayHub.normalizeCode("../etc"));
        assertNull(GameRelayHub.normalizeCode(null));
    }
}
