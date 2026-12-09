package com.example.plugin.aquarium;

import com.google.gson.JsonObject;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1513 潛水艇對戰（客戶端演出）：血量與和平狀態照伺服器快照、命中震開、擊沉下沉、重生、計分板、魚只嚇散。 */
public class Issue1513BattleTest {

    private final AtomicLong clock = new AtomicLong(5_000_000);

    private String snap(String role, long seq, String subs) {
        long now = clock.get();
        return "{\"role\":\"" + role + "\",\"seq\":" + seq + ",\"hasPose\":true,\"nx\":0.3,\"u\":0.5,\"vx\":0,\"vy\":0,"
                + "\"dir\":1,\"at\":" + now + ",\"releasedAt\":0,\"now\":" + now + ",\"idleMs\":25000,\"max\":4,"
                + "\"maxHp\":6,\"subs\":[" + subs + "]}";
    }

    private String boat(String id, int slot, boolean mine, double nx, double u, int hp, boolean peace, boolean sunk,
                        int sinks) {
        return "{\"id\":\"" + id + "\",\"slot\":" + slot + ",\"label\":\"" + (slot + 1) + " 號艇\",\"mine\":" + mine
                + ",\"hasPose\":true,\"nx\":" + nx + ",\"u\":" + u + ",\"vx\":0,\"vy\":0,\"dir\":" + (mine ? 1 : -1)
                + ",\"at\":" + clock.get() + ",\"hp\":" + hp + ",\"maxHp\":6,\"peace\":" + peace + ",\"sunk\":" + sunk
                + ",\"invul\":false,\"respawnMs\":0,\"sinks\":" + sinks + "}";
    }

    @Test
    public void parsesBattleFieldsAndOldServersHaveNone() {
        AquariumSubSync.Snap s = AquariumSubSync.parse(snap("me", 3,
                boat("aaa111", 0, true, 0.3, 0.5, 4, false, false, 2) + "," + boat("bbb222", 1, false, 0.6, 0.5, 0, true, true, 0)));
        assertTrue(s.battle);
        assertEquals(4, s.subs.get(0).hp);
        assertEquals(2, s.subs.get(0).sinks);
        assertTrue(s.subs.get(1).peace);
        assertTrue(s.subs.get(1).sunk);
        AquariumSubSync.Snap old = AquariumSubSync.parse("{\"role\":\"free\",\"seq\":1,\"subs\":[{\"id\":\"x1\",\"slot\":0}]}");
        assertFalse(old.battle);
        assertEquals(-1, old.subs.get(0).hp);
    }

    @Test
    public void torpedoesPassThroughFishInBattleAndOnlyScareThem() {
        AquariumSim sim = new AquariumSim(3);
        sim.sync(AquariumState.demo());
        sim.step(0.01);
        sim.setBattle(true);
        AquariumSim.Swimmer fish = sim.swimmers().get(0);
        int n = sim.swimmers().size();
        AquariumTorpedo t = sim.launchTorpedo(fish.x - 4, fish.y, 1, null);
        assertNotNull(t);
        t.age = AquariumTorpedo.ARM_S;
        sim.step(0.05);
        assertEquals("魚不會少", n, sim.swimmers().size());
        assertTrue("穿過魚繼續飛", sim.torpedoes().contains(t));
        assertTrue(t.scared);
        assertEquals(1, sim.torpedoFishHits);
        assertEquals("不撞艇（交給伺服器）", 0, sim.torpedoSubHits);
    }

    @Test
    public void panelFollowsServerHpPeaceSinkAndRespawn() throws Exception {
        Path shots = AqShots.dir("1513");
        Preferences prefs = Preferences.userRoot().node("aq-test-1513-" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(900, 420, prefs);
                p.setClockForTests(clock::get);
                List<JsonObject> peaceSent = new ArrayList<>();
                p.setPeaceProbeForTests(peaceSent::add);
                p.handleKeyForTests(KeyEvent.VK_D, true);
                p.advance(0.05);
                p.handleKeyForTests(KeyEvent.VK_D, false);
                assertTrue(p.isDrivingForTests());
                p.handleStreamEvent("sub", snap("me", 10,
                        boat("aaa111", 0, true, 0.3, 0.5, 6, false, false, 1)
                                + "," + boat("bbb222", 1, false, 0.55, 0.5, 4, false, false, 0)
                                + "," + boat("ccc333", 2, false, 0.75, 0.3, 6, true, false, 0)));
                for (int i = 0; i < 4; i++) {
                    p.advance(0.05);
                }
                AquariumSim sim = p.simForTests();
                assertTrue(sim.battle());
                assertEquals(6, sim.sub().hp);
                AquariumSubmarine bob = null;
                AquariumSubmarine carol = null;
                for (AquariumSubmarine m : sim.remoteSubs()) {
                    if ("bbb222".equals(m.remoteId)) {
                        bob = m;
                    } else if ("ccc333".equals(m.remoteId)) {
                        carol = m;
                    }
                }
                assertNotNull(bob);
                assertEquals(4, bob.hp);
                assertTrue(carol.peace);
                assertTrue("伺服器支援對戰才出現和平模式開關", p.peaceToggleVisibleForTests());
                List<AquariumBattleView.Row> rows = p.scoreboardForTests();
                assertEquals(3, rows.size());
                assertTrue(rows.get(0).mine);
                assertEquals(1, rows.get(0).sinks);
                AqShots.write(shots, "battle-hearts.png", AqShots.paintPanel(p));

                // 伺服器說打中了 Bob：震開、扣血
                double kick = Math.abs(bob.kickVx);
                p.handleStreamEvent("battle", "{\"type\":\"hit\",\"id\":\"bbb222\",\"by\":\"aaa111\",\"dir\":1,"
                        + "\"damaged\":true,\"hp\":2,\"sunk\":false}");
                assertEquals(2, bob.hp);
                assertTrue(Math.abs(bob.kickVx) > kick);

                // 自己被擊沉：不能射、提示重生、慢慢往下沉
                p.handleStreamEvent("sub", snap("me", 11,
                        boat("aaa111", 0, true, 0.3, 0.5, 0, false, true, 1)
                                + "," + boat("bbb222", 1, false, 0.55, 0.5, 2, false, false, 1)
                                + "," + boat("ccc333", 2, false, 0.75, 0.3, 6, true, false, 0)));
                p.advance(0.05);
                assertTrue(sim.sub().sunk);
                assertFalse(p.fireTorpedo());
                assertEquals(AquariumPanel.NOTE_SUNK, p.noteTextForTests());
                double y0 = sim.sub().y;
                for (int i = 0; i < 20; i++) {
                    clock.addAndGet(50);
                    p.advance(0.05);
                }
                assertTrue("#1573 潛水員往上飄", sim.sub().y < y0);
                assertTrue("沉沒中不會被當成閒置交還", p.isDrivingForTests());
                AqShots.write(shots, "battle-sunk.png", AqShots.paintPanel(p));

                // 重生：回到缸邊、補滿
                p.handleStreamEvent("battle", "{\"type\":\"respawn\",\"id\":\"aaa111\",\"hp\":6}");
                p.handleStreamEvent("sub", snap("me", 12,
                        boat("aaa111", 0, true, 0.05, 0.45, 6, false, false, 1)
                                + "," + boat("bbb222", 1, false, 0.55, 0.5, 2, false, false, 1)));
                p.advance(0.05);
                assertFalse(sim.sub().sunk);
                assertTrue(sim.sub().x < 40 || sim.sub().x > sim.width() - 40);
                assertEquals(6, sim.sub().hp);

                // 和平模式：本機記住，跟伺服器不同時送一次
                p.setPeace(true);
                assertEquals(1, peaceSent.size());
                assertTrue(peaceSent.get(0).get("on").getAsBoolean());
                assertEquals("和平模式：開", p.peaceTextForTests());
                assertTrue(prefs.getBoolean(AquariumPanel.PREF_PEACE, false));
                p.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void heartsShowHalfAndEmpty() {
        BufferedImage img = new BufferedImage(60, 40, BufferedImage.TYPE_INT_ARGB);
        AquariumSubmarine m = new AquariumSubmarine();
        m.placeAt(30, 25, 1);
        m.hp = 3;
        java.awt.Graphics2D g = img.createGraphics();
        AquariumBattleArt.drawHearts(g, m, 0);
        g.dispose();
        int full = 0;
        int empty = 0;
        for (int y = 0; y < 40; y++) {
            for (int x = 0; x < 60; x++) {
                int rgb = img.getRGB(x, y) & 0xFFFFFF;
                if (rgb == (AquariumBattleArt.HEART.getRGB() & 0xFFFFFF)) {
                    full++;
                } else if (rgb == (AquariumBattleArt.HEART_EMPTY.getRGB() & 0xFFFFFF)) {
                    empty++;
                }
            }
        }
        assertTrue("一顆半有紅色", full > 5);
        assertTrue("剩下的是空心", empty > 5);
        m.hp = -1;
        BufferedImage none = new BufferedImage(60, 40, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g2 = none.createGraphics();
        AquariumBattleArt.drawHearts(g2, m, 0);
        g2.dispose();
        assertEquals("沒有對戰資訊不畫", 0, none.getRGB(30, 15));
    }
}
