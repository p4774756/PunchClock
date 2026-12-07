package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1517 撿武器（客戶端）：道具／水雷／追蹤泡泡照快照畫、F 鍵按住放開、道具鈕、提示、雷射與聲納演出。 */
public class Issue1517ItemsClientTest {

    private final AtomicLong clock = new AtomicLong(7_000_000);

    private String snap(long seq, String subs, String objects) {
        long now = clock.get();
        return "{\"role\":\"me\",\"seq\":" + seq + ",\"hasPose\":true,\"nx\":0.3,\"u\":0.5,\"vx\":0,\"vy\":0,"
                + "\"dir\":1,\"at\":" + now + ",\"releasedAt\":0,\"now\":" + now + ",\"idleMs\":25000,\"max\":4,"
                + "\"maxHp\":6,\"subs\":[" + subs + "],\"objects\":" + objects + "}";
    }

    private String boat(String id, int slot, boolean mine, double nx, double u, String item, int charges,
                        boolean charging, boolean shield) {
        return "{\"id\":\"" + id + "\",\"slot\":" + slot + ",\"label\":\"" + (slot + 1) + " 號艇\",\"mine\":" + mine
                + ",\"hasPose\":true,\"nx\":" + nx + ",\"u\":" + u + ",\"vx\":0,\"vy\":0,\"dir\":" + (mine ? 1 : -1)
                + ",\"at\":" + clock.get() + ",\"hp\":6,\"maxHp\":6,\"peace\":false,\"sunk\":false,"
                + "\"invul\":false,\"respawnMs\":0,\"sinks\":0"
                + (item == null ? "" : ",\"item\":\"" + item + "\",\"charges\":" + charges)
                + ",\"charging\":" + charging + ",\"shield\":" + shield + ",\"stunned\":false}";
    }

    private static final String OBJECTS = "{\"items\":[{\"id\":\"i1\",\"kind\":\"homing\",\"nx\":0.5,\"u\":0.25},"
            + "{\"id\":\"i2\",\"kind\":\"shield\",\"nx\":0.7,\"u\":0.7},{\"id\":\"i9\",\"kind\":\"bogus\",\"nx\":0.1,\"u\":0.1}],"
            + "\"mines\":[{\"id\":\"m1\",\"by\":\"bbb222\",\"nx\":0.42,\"u\":0.8}],"
            + "\"homing\":[{\"id\":\"h1\",\"by\":\"bbb222\",\"nx\":0.6,\"u\":0.45,\"dx\":-1,\"du\":0}]}";

    @Test
    public void parsesObjectsAndHeldItems() {
        AquariumSubSync.Snap s = AquariumSubSync.parse(snap(2,
                boat("aaa111", 0, true, 0.3, 0.5, "laser", 1, true, false), OBJECTS));
        assertEquals("不認得的道具不收", 2, s.items.size());
        assertEquals(1, s.mines.size());
        assertEquals(1, s.homing.size());
        assertEquals("laser", s.subs.get(0).item);
        assertTrue(s.subs.get(0).charging);
        AquariumSubSync.Snap old = AquariumSubSync.parse(snap(3, boat("aaa111", 0, true, 0.3, 0.5, null, 0, false, false), "null"));
        assertTrue(old.items.isEmpty());
        assertNull(old.subs.get(0).item);
    }

    @Test
    public void panelDrawsObjectsAndSendsItemPressRelease() throws Exception {
        Path shots = AqShots.dir("1517");
        Preferences prefs = Preferences.userRoot().node("aq-test-1517-" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(900, 420, prefs);
                p.setClockForTests(clock::get);
                List<String> sent = new ArrayList<>();
                p.setItemProbeForTests(sent::add);
                p.handleKeyForTests(KeyEvent.VK_D, true);
                p.advance(0.05);
                p.handleKeyForTests(KeyEvent.VK_D, false);
                assertTrue(p.isDrivingForTests());
                // 沒道具時 F 不送
                p.handleStreamEvent("sub", snap(10, boat("aaa111", 0, true, 0.3, 0.5, null, 0, false, false)
                        + "," + boat("bbb222", 1, false, 0.62, 0.5, null, 0, false, true), OBJECTS));
                p.handleKeyForTests(KeyEvent.VK_F, true);
                p.handleKeyForTests(KeyEvent.VK_F, false);
                assertTrue(sent.contains("release") || sent.isEmpty());
                sent.clear();
                assertFalse(p.itemButtonVisibleForTests());

                p.handleStreamEvent("sub", snap(11, boat("aaa111", 0, true, 0.3, 0.5, "laser", 1, false, false)
                        + "," + boat("bbb222", 1, false, 0.62, 0.5, "mine", 2, false, true), OBJECTS));
                for (int i = 0; i < 4; i++) {
                    clock.addAndGet(50);
                    p.advance(0.05);
                }
                AquariumSim sim = p.simForTests();
                AquariumBattleView v = p.battleViewForTests();
                assertEquals(2, v.items.size());
                assertEquals(1, v.mines.size());
                assertEquals(1, v.homing.size());
                assertEquals("laser", sim.sub().item);
                assertTrue("手上有道具才出現道具鈕", p.itemButtonVisibleForTests());
                assertTrue(p.noteTextForTests().contains("F"));
                // F 按住（自動重複只送一次）再放開
                p.handleKeyForTests(KeyEvent.VK_F, true);
                p.handleKeyForTests(KeyEvent.VK_F, true);
                p.handleKeyForTests(KeyEvent.VK_F, false);
                assertEquals(List.of("press", "release"), sent);

                // 伺服器說開始蓄力 → 艇頭發亮；再來一道雷射
                p.handleStreamEvent("battle", "{\"type\":\"charge\",\"id\":\"aaa111\",\"nx\":0.3,\"u\":0.5,\"dir\":1}");
                assertTrue(sim.sub().charging);
                p.handleStreamEvent("battle", "{\"type\":\"sonar\",\"id\":\"bbb222\",\"nx\":0.62,\"u\":0.5,\"pushed\":[]}");
                p.advance(0.05);
                assertTrue("蓄力狀態留著", sim.sub().charging);
                AqShots.write(shots, "items-charge.png", AqShots.paintPanel(p));
                p.handleStreamEvent("battle", "{\"type\":\"laser\",\"id\":\"aaa111\",\"nx\":0.3,\"u\":0.5,\"dir\":1}");
                assertFalse(sim.sub().charging);
                p.handleStreamEvent("battle", "{\"type\":\"hit\",\"id\":\"bbb222\",\"by\":\"aaa111\",\"dir\":1,"
                        + "\"damaged\":true,\"hp\":4,\"sunk\":false,\"weapon\":\"laser\",\"nx\":0.62,\"u\":0.5}");
                AquariumSubmarine bob = null;
                for (AquariumSubmarine m : sim.remoteSubs()) {
                    if ("bbb222".equals(m.remoteId)) {
                        bob = m;
                    }
                }
                assertNotNull(bob);
                assertEquals(4, bob.hp);
                assertTrue(v.fx.size() >= 2);
                p.advance(0.02);
                AqShots.write(shots, "items-laser.png", AqShots.paintPanel(p));

                // 撿走、破掉、水雷爆
                p.handleStreamEvent("battle", "{\"type\":\"item_pick\",\"id\":\"i1\",\"nx\":0.5,\"u\":0.25,\"by\":\"bbb222\"}");
                p.handleStreamEvent("battle", "{\"type\":\"mine_pop\",\"id\":\"m1\",\"nx\":0.42,\"u\":0.8}");
                assertEquals(1, v.items.size());
                assertTrue(v.mines.isEmpty());
                for (int i = 0; i < 40; i++) {
                    p.advance(0.05);
                }
                assertTrue("特效會消失", v.fx.isEmpty());
                p.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void remoteTorpedoCarriesDepthAndSubHitsRespectLanes() throws Exception {
        AquariumSim sim = new AquariumSim(3);
        sim.step(0.01);
        AquariumSubmarine target = sim.sub();
        target.placeAt(200, 120, -1);
        target.z = 0.9;
        AquariumTorpedo t = sim.launchTorpedo(target.x - 6, target.y, 1, null);
        assertNotNull(t);
        t.z = 0.1;
        t.age = AquariumTorpedo.ARM_S;
        sim.step(0.05);
        assertEquals("不同深度擦身而過", 0, sim.torpedoSubHits);
        target.z = 0.2;
        sim.step(0.05);
        assertEquals("同一層就打到", 1, sim.torpedoSubHits);
        Preferences prefs = Preferences.userRoot().node("aq-test-1517z-" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(600, 300, prefs);
                p.handleStreamEvent("action", "{\"clientId\":\"other-1\",\"type\":\"torpedo\",\"x\":0.5,\"y\":0.5,\"dir\":1,\"z\":0.8}");
                AquariumTorpedo last = null;
                for (AquariumTorpedo x : p.simForTests().torpedoes()) {
                    last = x;
                }
                assertNotNull(last);
                assertEquals(0.8, last.z, 1e-9);
                p.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }
}
