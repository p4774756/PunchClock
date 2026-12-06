package com.example.plugin.aquarium;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1466 一人一台潛水艇：解析 subs、別人在開也能開自己的、滿了擋一下、畫出每一台。 */
public class Issue1466MultiSubTest {

    private final AtomicLong clock = new AtomicLong(5_000_000);
    private final List<String> sent = new ArrayList<>();
    private final AquariumSubSync sync = new AquariumSubSync(clock::get, (a, p) -> sent.add(a), null);

    private String snap(String role, long seq, String subs) {
        long now = clock.get();
        return "{\"role\":\"" + role + "\",\"seq\":" + seq + ",\"hasPose\":true,\"nx\":0.5,\"u\":0.5,\"vx\":0,\"vy\":0,"
                + "\"dir\":1,\"at\":" + now + ",\"releasedAt\":0,\"now\":" + now + ",\"idleMs\":25000,\"max\":4,\"subs\":[" + subs + "]}";
    }

    private String boat(String id, int slot, boolean mine, double nx, double u) {
        return "{\"id\":\"" + id + "\",\"slot\":" + slot + ",\"label\":\"" + (slot + 1) + " 號艇\",\"mine\":" + mine
                + ",\"hasPose\":true,\"nx\":" + nx + ",\"u\":" + u + ",\"vx\":0,\"vy\":0,\"dir\":-1,\"at\":" + clock.get() + "}";
    }

    private static AquariumSubSync.Norm pose() {
        return AquariumSubSync.toNorm(80, 60, 0, 0, 1, 320, 6, 157);
    }

    @Test
    public void parsesSubsWithoutClientIds() {
        AquariumSubSync.Snap s = AquariumSubSync.parse(snap("other", 3, boat("a1b2c3", 0, false, 0.2, 0.3) + "," + boat("d4e5f6", 2, false, 0.8, 0.6)));
        assertNotNull(s.subs);
        assertEquals(2, s.subs.size());
        assertEquals(2, s.subs.get(1).slot);
        assertEquals("3 號艇", s.subs.get(1).label);
        assertEquals(4, s.max);
        assertNull("舊伺服器沒有 subs", AquariumSubSync.parse("{\"role\":\"free\",\"seq\":1}").subs);
    }

    @Test
    public void someoneElseDrivingNoLongerBlocksYourOwnSub() {
        sync.applySnapshot(JsonParser.parseString(snap("other", 3, boat("a1b2c3", 0, false, 0.2, 0.3))));
        assertTrue(sync.multi());
        assertNull("一人一台時不跟著別人的艇", sync.sampleOther());
        assertEquals(1, sync.others().size());
        assertTrue("別人在開也能開自己的", sync.requestDrive(pose()));
        assertEquals("claim", sent.get(0));
        assertEquals(AquariumSubSync.ME, sync.status());
        // 伺服器還沒處理 claim 前的廣播（other）不會把我打回去
        sync.applySnapshot(JsonParser.parseString(snap("other", 4, boat("a1b2c3", 0, false, 0.25, 0.3))));
        assertEquals(AquariumSubSync.ME, sync.status());
        sync.applySnapshot(JsonParser.parseString(snap("me", 5, boat("a1b2c3", 0, false, 0.25, 0.3) + "," + boat("ffeedd", 1, true, 0.25, 0.4))));
        assertEquals(1, sync.mine().slot);
        assertEquals(1, sync.others().size());
        assertEquals("a1b2c3", sync.others().get(0).id);
    }

    @Test
    public void fullServerBlocksForAWhileAndCountsANotice() {
        sync.applySnapshot(JsonParser.parseString(snap("other", 3, boat("a00001", 0, false, 0.1, 0.1))));
        assertTrue(sync.requestDrive(pose()));
        JsonObject body = JsonParser.parseString("{\"success\":false,\"reason\":\"full\",\"message\":\"滿了\",\"sub\":"
                + snap("other", 6, boat("a00001", 0, false, 0.1, 0.1)) + "}").getAsJsonObject();
        sync.handleResponse(409, body);
        assertEquals(1, sync.fullNotices());
        assertEquals(AquariumSubSync.OTHER, sync.status());
        assertFalse("剛被擋下，先不要一直重試", sync.requestDrive(pose()));
        clock.addAndGet(AquariumSubSync.FULL_RETRY_MS + 1);
        assertTrue(sync.requestDrive(pose()));
    }

    @Test
    public void legacyServerStillBlocksWhileSomeoneDrives() {
        sync.applySnapshot(JsonParser.parseString("{\"role\":\"other\",\"seq\":2,\"hasPose\":true,\"nx\":0.3,\"u\":0.3,\"now\":" + clock.get() + ",\"at\":" + clock.get() + "}"));
        assertFalse(sync.multi());
        assertFalse(sync.requestDrive(pose()));
        assertNotNull(sync.sampleOther());
    }

    @Test
    public void simAddsMovesAndRemovesRemoteSubsWithAPuff() {
        AquariumSim sim = new AquariumSim(1);
        List<AquariumSubSync.Remote> list = new ArrayList<>();
        list.add(new AquariumSubSync.Remote("aaa111", 1, "2 號艇", new AquariumSubSync.Norm(0.8, 0.5, 0, 0, -1)));
        list.add(new AquariumSubSync.Remote("bbb222", 3, "4 號艇", new AquariumSubSync.Norm(0.2, 0.2, 0, 0, 1)));
        sim.syncRemoteSubs(list);
        sim.step(0.05);
        assertEquals(2, sim.remoteSubs().size());
        AquariumSubmarine first = sim.remoteSubs().iterator().next();
        assertEquals(0.8 * sim.width(), first.x, 3);
        assertEquals(1, first.slot);
        list.set(0, new AquariumSubSync.Remote("aaa111", 1, "2 號艇", new AquariumSubSync.Norm(0.6, 0.5, 0, 0, -1)));
        sim.syncRemoteSubs(list);
        for (int i = 0; i < 20; i++) {
            sim.step(0.05);
        }
        assertEquals(0.6 * sim.width(), first.x, 3);
        int bubbles = sim.bubbles().size();
        list.remove(1);
        sim.syncRemoteSubs(list);
        assertEquals(1, sim.remoteSubs().size());
        assertTrue("收起的艇冒一團泡泡", sim.bubbles().size() > bubbles);
        assertNotNull(sim.subAt(first.x, first.y, 2));
    }

    @Test
    public void tintedSpritesDifferBySlot() {
        BufferedImage yellow = AquariumSubTint.sprite(0, 1, -1);
        BufferedImage red = AquariumSubTint.sprite(0, 1, 1);
        BufferedImage teal = AquariumSubTint.sprite(0, 1, 2);
        assertNotNull(yellow);
        assertNotEquals(yellow, red);
        int diff = 0;
        for (int y = 0; y < yellow.getHeight(); y++) {
            for (int x = 0; x < yellow.getWidth(); x++) {
                if (yellow.getRGB(x, y) != teal.getRGB(x, y)) {
                    diff++;
                }
            }
        }
        assertTrue("艇身換色", diff > 20);
        assertEquals("快取", red, AquariumSubTint.sprite(0, 1, 1));
    }
}
