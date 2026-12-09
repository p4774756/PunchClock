package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1573 潛水艇換成潛水員：精靈、呼吸泡泡、被擊中往上飄、文案，以及魚閃避要看深度。 */
public class Issue1573DiverTest {

    private static final String STATE_JSON = "{\"success\":true,\"now\":1,\"cap\":14,\"count\":1,"
            + "\"water\":{\"clarity\":90.0,\"clear\":true},\"creatures\":["
            + "{\"id\":\"c1\",\"species\":\"clown\",\"stage\":\"adult\",\"age\":0.4,\"shiny\":false,\"visitor\":false,\"variantSeed\":7}"
            + "],\"species\":[]}";

    private final AtomicLong clock = new AtomicLong(9_000_000);

    private static AquariumSim oneFish() {
        AquariumSim sim = new AquariumSim(4);
        sim.sync(AquariumState.parse(STATE_JSON));
        sim.step(0.01);
        return sim;
    }

    @Test
    public void fishIgnoresADiverAtAVeryDifferentDepth() {
        AquariumSim sim = oneFish();
        AquariumSubmarine diver = sim.sub();
        diver.placeAt(100, 60, 1);
        diver.z = 0.1;
        diver.wobble = 0;
        AquariumSim.Swimmer fish = sim.swimmers().get(0);
        fish.z = 0.1 + AquariumZ.HIT_GATE + 0.2;
        fish.x = 103;
        fish.y = 61;
        fish.vx = 0;
        fish.vy = 0;
        double x0 = fish.x;
        double y0 = fish.y;
        int bubbles = sim.bubbles().size();
        assertEquals("深度差太多：直接從前面／後面游過去", 0, sim.dodgeFish(fish, diver, 0.05));
        assertEquals("不被推開", x0, fish.x, 1e-9);
        assertEquals(y0, fish.y, 1e-9);
        assertEquals("不加速", 0, fish.vx, 1e-9);
        assertEquals("不冒泡", bubbles, sim.bubbles().size());
        assertEquals("潛水員不晃", 0, diver.wobble, 1e-9);
        assertEquals(0, sim.subBumps);
        assertEquals(0, sim.subDodges);
        // 同一層就照舊會碰到
        fish.z = 0.1 + AquariumZ.HIT_GATE * 0.5;
        assertEquals(2, sim.dodgeFish(fish, diver, 0.05));
        // 閃避也一樣看深度
        fish.x = 125;
        fish.y = 60;
        fish.z = 0.95;
        assertEquals(0, sim.dodgeFish(fish, diver, 0.05));
        fish.z = 0.15;
        assertEquals(1, sim.dodgeFish(fish, diver, 0.05));
    }

    @Test
    public void diverSpritesAreLoadedWithKickFramesAndTint() {
        BufferedImage a = AquariumSprites.sub(0, 1);
        BufferedImage b = AquariumSprites.sub(2, 1);
        assertNotNull("潛水員精靈要讀得到", a);
        assertEquals(AquariumSubmarine.W, a.getWidth(), 0.01);
        assertEquals(AquariumSubmarine.H, a.getHeight(), 0.01);
        assertFalse("踢腳的影格不一樣", sameImage(a, b));
        BufferedImage left = AquariumSprites.sub(0, -1);
        assertEquals("往左是鏡像", a.getRGB(0, 5), left.getRGB(a.getWidth() - 1, 5));
        BufferedImage red = AquariumSubTint.sprite(0, 1, 1);
        assertFalse("換色號會改潛水衣顏色", sameImage(a, red));
        // 面鏡與皮膚不被換色
        int maskX = 19;
        int maskY = 6;
        assertEquals(a.getRGB(maskX, maskY), red.getRGB(maskX, maskY));
        assertEquals(a.getRGB(17, 7), red.getRGB(17, 7));
    }

    @Test
    public void hitDiverTurnsHeadUp() {
        BufferedImage right = AquariumSprites.sub(1, 1);
        BufferedImage up = AquariumBattleArt.floatingUp(right, 1);
        assertEquals(right.getHeight(), up.getWidth());
        assertEquals(right.getWidth(), up.getHeight());
        assertTrue("頭（面鏡那一端）在上半", opaqueRows(up, 0, up.getHeight() / 3) > 0);
        // 面鏡在原圖右邊 → 轉完在上方
        assertEquals(right.getRGB(19, 6), up.getRGB(6, right.getWidth() - 1 - 19));
        BufferedImage left = AquariumSprites.sub(1, -1);
        BufferedImage up2 = AquariumBattleArt.floatingUp(left, -1);
        assertEquals(left.getRGB(2, 6), up2.getRGB(left.getHeight() - 1 - 6, 2));
        assertTrue(AquariumBattleArt.floatingUp(right, 1) == up);
    }

    @Test
    public void diversBreatheBubblesEvenWhenIdle() {
        AquariumSim sim = oneFish();
        sim.sub().placeAt(80, 50, 1);
        int before = sim.bubbles().size();
        for (int i = 0; i < 20; i++) {
            sim.step(0.05);
        }
        assertTrue("停著也一直冒小泡泡", sim.bubbles().size() > before);
    }

    @Test
    public void hitDiverBurstsBubblesFromTheTank() {
        AquariumSim calm = oneFish();
        AquariumSim hit = oneFish();
        calm.sub().placeAt(80, 60, 1);
        hit.sub().placeAt(80, 60, 1);
        hit.sub().sunk = true;
        for (int i = 0; i < 10; i++) {
            calm.step(0.05);
            hit.step(0.05);
        }
        assertTrue("被擊中時噴出一大串", hit.bubbles().size() >= calm.bubbles().size() + 6);
    }

    @Test
    public void visibleTextSaysDiverNotSubmarine() throws Exception {
        for (Field f : AquariumPanel.class.getDeclaredFields()) {
            if (f.getType() == String.class && Modifier.isStatic(f.getModifiers())) {
                f.setAccessible(true);
                String s = (String) f.get(null);
                if (s == null) {
                    continue;
                }
                assertFalse(f.getName() + "：" + s, s.contains("潛水艇"));
                assertFalse(f.getName() + "：" + s, s.contains("魚雷"));
                for (String banned : new String[] {"打卡", "新光", "小寶貝"}) {
                    assertFalse(s.contains(banned));
                }
            }
        }
        assertTrue(AquariumPanel.TORPEDO_TIP.contains("泡泡槍"));
        assertTrue(AquariumPanel.NOTE_SUNK.contains("潛水員"));
    }

    private String snap(long seq, String subs) {
        long now = clock.get();
        return "{\"role\":\"me\",\"seq\":" + seq + ",\"hasPose\":true,\"nx\":0.3,\"u\":0.5,\"vx\":0,\"vy\":0,"
                + "\"dir\":1,\"at\":" + now + ",\"releasedAt\":0,\"now\":" + now + ",\"idleMs\":25000,\"max\":4,"
                + "\"maxHp\":6,\"subs\":[" + subs + "],\"objects\":{\"items\":["
                + "{\"id\":\"i1\",\"kind\":\"laser\",\"nx\":0.45,\"u\":0.2},{\"id\":\"i2\",\"kind\":\"shield\",\"nx\":0.55,\"u\":0.2},"
                + "{\"id\":\"i3\",\"kind\":\"homing\",\"nx\":0.65,\"u\":0.2},{\"id\":\"i4\",\"kind\":\"mine\",\"nx\":0.75,\"u\":0.2},"
                + "{\"id\":\"i5\",\"kind\":\"sonar\",\"nx\":0.85,\"u\":0.2}],\"mines\":[],\"homing\":[]}}";
    }

    private String boat(String id, int slot, boolean mine, double nx, double u, int hp, boolean sunk, boolean shield,
                        boolean charging, double z) {
        return "{\"id\":\"" + id + "\",\"slot\":" + slot + ",\"label\":\"" + (slot + 1) + " 號\",\"mine\":" + mine
                + ",\"hasPose\":true,\"nx\":" + nx + ",\"u\":" + u + ",\"vx\":0,\"vy\":0,\"dir\":" + (slot % 2 == 0 ? 1 : -1)
                + ",\"z\":" + z + ",\"at\":" + clock.get() + ",\"hp\":" + hp + ",\"maxHp\":6,\"peace\":false,\"sunk\":" + sunk
                + ",\"invul\":false,\"respawnMs\":0,\"sinks\":0,\"charging\":" + charging + ",\"shield\":" + shield
                + ",\"stunned\":false}";
    }

    @Test
    public void battleScreenshotsWithDivers() throws Exception {
        Path shots = AqShots.dir("1573");
        Preferences prefs = Preferences.userRoot().node("aq-test-1573-" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(900, 420, prefs);
                p.setClockForTests(clock::get);
                p.handleKeyForTests(KeyEvent.VK_D, true);
                p.advance(0.05);
                p.handleKeyForTests(KeyEvent.VK_D, false);
                assertTrue(p.isDrivingForTests());
                assertTrue(p.buttonTextsForTests().contains("泡泡槍"));
                p.handleStreamEvent("sub", snap(5,
                        boat("aaa111", 0, true, 0.3, 0.5, 6, false, false, true, 0.15)
                                + "," + boat("bbb222", 1, false, 0.6, 0.5, 4, false, true, false, 0.15)
                                + "," + boat("ccc333", 2, false, 0.45, 0.75, 6, false, false, false, 0.15)
                                + "," + boat("ddd444", 3, false, 0.8, 0.7, 2, true, false, false, 0.15)));
                for (int i = 0; i < 12; i++) {
                    clock.addAndGet(50);
                    p.advance(0.05);
                }
                AquariumSim sim = p.simForTests();
                assertEquals(3, sim.remoteSubs().size());
                AqShots.write(shots, "divers-battle.png", AqShots.paintPanel(p));
                AqShots.write(shots, "divers-battle-zoom.png", zoom(AqShots.paintPanel(p), 160, 120, 600, 260, 2));
                p.fireTorpedo();
                for (int i = 0; i < 3; i++) {
                    p.advance(0.05);
                }
                assertFalse("泡泡槍射出一顆", sim.torpedoes().isEmpty());
                AqShots.write(shots, "bubble-gun.png", zoom(AqShots.paintPanel(p), 200, 140, 420, 200, 3));
                p.handleStreamEvent("battle", "{\"type\":\"laser\",\"id\":\"aaa111\",\"nx\":0.3,\"u\":0.5,\"dir\":1}");
                p.advance(0.02);
                AqShots.write(shots, "flashlight-beam.png", AqShots.paintPanel(p));
                // 自己被擊中：往上飄、噴泡
                p.handleStreamEvent("sub", snap(6,
                        boat("aaa111", 0, true, 0.3, 0.6, 0, true, false, false, 0.15)
                                + "," + boat("bbb222", 1, false, 0.6, 0.5, 4, false, true, false, 0.15)));
                p.handleStreamEvent("battle", "{\"type\":\"hit\",\"id\":\"aaa111\",\"by\":\"bbb222\",\"dir\":-1,"
                        + "\"damaged\":true,\"hp\":0,\"sunk\":true,\"nx\":0.3,\"u\":0.6}");
                double y0 = sim.sub().y;
                for (int i = 0; i < 16; i++) {
                    clock.addAndGet(50);
                    p.advance(0.05);
                }
                assertTrue(sim.sub().sunk);
                assertTrue("往上飄", sim.sub().y < y0);
                assertEquals(AquariumPanel.NOTE_SUNK, p.noteTextForTests());
                BufferedImage sunk = AqShots.paintPanel(p);
                AqShots.write(shots, "diver-hit-float.png", sunk);
                AqShots.write(shots, "diver-hit-float-zoom.png", zoom(sunk, 150, 20, 420, 300, 2));
                p.dispose();
            });
        } finally {
            prefs.removeNode();
        }
        // 精靈表：四個色號 × 四個影格＋被擊中
        BufferedImage sheet = new BufferedImage(6 * 26, 4 * 26, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new java.awt.Color(0x1E5A8C));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        for (int slot = 0; slot < 4; slot++) {
            for (int f = 0; f < 4; f++) {
                g.drawImage(AquariumSubTint.sprite(f, 1, slot), f * 26 + 2, slot * 26 + 6, null);
            }
            g.drawImage(AquariumBattleArt.floatingUp(AquariumSubTint.sprite(1, 1, slot), 1), 4 * 26 + 6, slot * 26 + 2, null);
            g.drawImage(AquariumSubTint.sprite(0, -1, slot), 5 * 26 + 2, slot * 26 + 6, null);
        }
        BufferedImage icons = new BufferedImage(5 * 8, 8, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gi = icons.createGraphics();
        String[] kinds = {"laser", "shield", "homing", "mine", "sonar"};
        for (int i = 0; i < kinds.length; i++) {
            AquariumBattleArt.drawIcon(gi, kinds[i], i * 8 + 1, 1);
        }
        gi.dispose();
        g.dispose();
        AqShots.write(shots, "diver-sheet.png", zoom(sheet, 0, 0, sheet.getWidth(), sheet.getHeight(), 6));
        AqShots.write(shots, "item-icons.png", zoom(icons, 0, 0, icons.getWidth(), icons.getHeight(), 12));
    }

    private static BufferedImage zoom(BufferedImage src, int x, int y, int w, int h, int k) {
        x = Math.max(0, Math.min(x, src.getWidth() - 1));
        y = Math.max(0, Math.min(y, src.getHeight() - 1));
        w = Math.min(w, src.getWidth() - x);
        h = Math.min(h, src.getHeight() - y);
        BufferedImage out = new BufferedImage(w * k, h * k, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(src.getSubimage(x, y, w, h), 0, 0, w * k, h * k, null);
        g.dispose();
        return out;
    }

    private static boolean sameImage(BufferedImage a, BufferedImage b) {
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int opaqueRows(BufferedImage img, int y0, int y1) {
        int n = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) > 0) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }
}
