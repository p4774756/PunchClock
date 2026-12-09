package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1605 放魚列物種介紹小卡。 */
public class Issue1605SpeciesCardTest {

    private static AquariumState tank(int fish, int cleaners, int cap, int cleanerCap) {
        List<AquariumState.Creature> l = new ArrayList<>();
        String[] kinds = {"tetra", "clown", "angelfish", "tang", "puffer", "shrimp"};
        for (int i = 0; i < fish; i++) {
            l.add(new AquariumState.Creature("f" + i, kinds[i % kinds.length], "adult", 0.4, false, false, i,
                    System.currentTimeMillis() - 3_600_000L, 120, null, 0L));
        }
        String[] ck = {"pleco", "nerite", "amano", "cory"};
        for (int i = 0; i < cleaners; i++) {
            l.add(new AquariumState.Creature("k" + i, ck[i % ck.length], "adult", 0.4, false, false, i,
                    System.currentTimeMillis() - 3_600_000L, 120, null, 0L));
        }
        return new AquariumState(l, false, cap, 61, 0L, cleanerCap);
    }

    @Test
    public void everyReleaseSpeciesHasAnIntro() {
        Set<String> ids = new HashSet<>();
        for (String[] sp : AquariumPanel.RELEASE_SPECIES) {
            AquariumSpeciesGuide.Entry e = AquariumSpeciesGuide.get(sp[0]);
            assertNotNull("缺介紹：" + sp[0], e);
            assertEquals(sp[1], e.name);
            assertFalse(e.intro.isBlank());
            ids.add(sp[0]);
        }
        for (AquariumSpeciesGuide.Entry e : AquariumSpeciesGuide.all()) {
            assertTrue("多餘的介紹：" + e.id, ids.contains(e.id));
        }
    }

    @Test
    public void cleanersCarryCleanerBadgeAndOrdinaryFishDoNot() {
        AquariumState s = tank(3, 1, 14, 6);
        for (String[] sp : AquariumPanel.RELEASE_SPECIES) {
            AquariumSpeciesGuide.Card c = AquariumSpeciesGuide.card(sp[0], s, true);
            if (AquariumState.isCleaner(sp[0])) {
                assertEquals("清潔 +1，上限 6", c.cleanerBadge);
                assertTrue(c.role.startsWith("清潔生物"));
                assertEquals(AquariumSpeciesGuide.Layer.BOTTOM, AquariumSpeciesGuide.get(sp[0]).layer);
            } else {
                assertEquals(null, c.cleanerBadge);
                assertEquals("一般觀賞魚", c.role);
            }
            assertEquals(AquariumSpeciesGuide.HINT_RELEASE, c.hint);
            assertFalse(c.blocked);
        }
        assertEquals("活動層：表層", AquariumSpeciesGuide.card("jelly", s, true).layer);
        assertEquals("活動層：中層", AquariumSpeciesGuide.card("tetra", s, true).layer);
        assertEquals("活動層：底層", AquariumSpeciesGuide.card("cory", s, true).layer);
    }

    @Test
    public void fullTankAndOfflineShowTheReason() {
        AquariumState full = tank(14, 2, 14, 6);
        AquariumSpeciesGuide.Card fish = AquariumSpeciesGuide.card("clown", full, true);
        assertTrue(fish.blocked);
        assertEquals("魚缸滿了（14/14），等有空位再放", fish.hint);
        // 一般魚滿了不影響清潔生物
        assertEquals(AquariumSpeciesGuide.HINT_RELEASE, AquariumSpeciesGuide.card("pleco", full, true).hint);

        AquariumState cleanersFull = tank(2, 6, 14, 6);
        AquariumSpeciesGuide.Card k = AquariumSpeciesGuide.card("nerite", cleanersFull, true);
        assertTrue(k.blocked);
        assertEquals("清潔生物滿了（6/6），等有空位再放", k.hint);
        assertEquals(AquariumSpeciesGuide.HINT_RELEASE, AquariumSpeciesGuide.card("clown", cleanersFull, true).hint);

        AquariumSpeciesGuide.Card off = AquariumSpeciesGuide.card("tetra", tank(2, 0, 14, 6), false);
        assertEquals(AquariumSpeciesGuide.HINT_OFFLINE, off.hint);
    }

    @Test
    public void cardTextIsNeutralAndHasNoEmoji() {
        for (String[] sp : AquariumPanel.RELEASE_SPECIES) {
            for (boolean live : new boolean[] {true, false}) {
                for (String line : AquariumSpeciesGuide.card(sp[0], tank(14, 6, 14, 6), live).lines()) {
                    for (String bad : new String[] {"打卡", "出勤", "punch", "attendance", "新光", "小寶貝"}) {
                        assertFalse(line, line.toLowerCase().contains(bad));
                    }
                    assertFalse(line, line.codePoints().anyMatch(cp -> cp >= 0x1F000));
                }
            }
        }
    }

    @Test
    public void placementStaysInsideTheViewAndTailPointsAtTheCell() {
        // 中間
        Rectangle mid = AquariumSpeciesCard.placement(new Rectangle(300, 0, 40, 30), 220, 120, 700, 400);
        assertEquals(300 + 20 - 110, mid.x);
        assertEquals(400 - 120 - AquariumSpeciesCard.GAP, mid.y);
        // 左邊緣
        Rectangle left = AquariumSpeciesCard.placement(new Rectangle(0, 0, 40, 30), 220, 120, 700, 400);
        assertEquals(AquariumSpeciesCard.MARGIN, left.x);
        // 右邊緣
        Rectangle right = AquariumSpeciesCard.placement(new Rectangle(670, 0, 40, 30), 220, 120, 700, 400);
        assertEquals(700 - 220 - AquariumSpeciesCard.MARGIN, right.x);
        // 缸太矮
        Rectangle low = AquariumSpeciesCard.placement(new Rectangle(300, 0, 40, 30), 220, 120, 700, 100);
        assertTrue(low.y >= 0);
        assertTrue(low.y >= 0);
    }

    @Test
    public void hoverShowsCardAndLeavingHidesIt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 520, null);
            p.toggleReleaseModeForTests();
            List<com.example.ui.CandyButton> bs = p.releaseSpeciesButtonsForTests();
            AquariumSpeciesCard card = p.speciesCardViewForTests();
            assertFalse(card.showingForTests());
            card.hover(bs.get(0));
            assertFalse("停留時間到之前不出現", card.showingForTests());
            card.fireDelayForTests();
            assertTrue(card.showingForTests());
            assertEquals("燈魚", card.cardForTests().name);
            Rectangle v = new Rectangle(0, 0, card.getParent().getWidth(), card.getParent().getHeight());
            assertTrue(v.contains(card.getBounds()));
            // 換到另一格：直接換內容（清潔生物在右邊，先捲出來）
            while (p.releaseStripForTests().scrollBy(1)) {
                // 捲到最右
            }
            // 捲到最右時燈魚那格被捲出去，小卡跟著收起
            assertFalse(card.showingForTests());
            card.hover(bs.get(10));
            card.fireDelayForTests();
            assertTrue(card.showingForTests());
            assertEquals("清道夫", card.cardForTests().name);
            card.hideCard();
            assertFalse(card.showingForTests());
            // 離開放魚模式也收起
            p.releaseStripForTests().reveal(3);
            card.hover(bs.get(3));
            card.fireDelayForTests();
            assertTrue(card.showingForTests());
            p.toggleReleaseModeForTests();
            assertFalse(card.showingForTests());
            // 小卡不吃滑鼠
            assertFalse(card.contains(2, 2));
            assertFalse(card.isFocusable());
            p.dispose();
        });
    }

    @Test
    public void scrollingTheStripMovesTheCardAndHidesItWhenTheCellLeaves() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 520, null);
            p.toggleReleaseModeForTests();
            List<com.example.ui.CandyButton> bs = p.releaseSpeciesButtonsForTests();
            AquariumSpeciesCard card = p.speciesCardViewForTests();
            AquariumReleaseStrip st = p.releaseStripForTests();
            assertTrue("760 寬時放魚列放不下，有箭頭", st.overflowing());
            // 停在目前露出的第一格；往右捲幾格後它會被捲出去
            int k = st.firstIndex() + 1;
            card.hover(bs.get(k));
            card.fireDelayForTests();
            assertTrue(card.showingForTests());
            int before = card.getX() + card.tailXForTests();
            assertTrue(st.scrollBy(1));
            int after = card.getX() + card.tailXForTests();
            assertTrue("往右捲一格，小卡跟著那一格往左", card.showingForTests() && after < before);
            // 繼續往右捲，那一格被捲出去後小卡收起
            while (st.scrollBy(1)) {
                // 捲到最右
            }
            assertFalse(card.showingForTests());
            p.dispose();
        });
    }

    // ---------------------------------------------------------------- 截圖

    private static BufferedImage upscale(BufferedImage src, int k) {
        BufferedImage out = new BufferedImage(src.getWidth() * k, src.getHeight() * k, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, out.getWidth(), out.getHeight(), null);
        g.dispose();
        return out;
    }

    private static void shot(Path dir, AquariumPanel p, String name) {
        BufferedImage full = AqShots.paintPanel(p);
        AqShots.write(dir, name + ".png", full);
        // 小卡附近放大 2 倍，方便看字
        AquariumSpeciesCard c = p.speciesCardViewForTests();
        if (c.isVisible()) {
            java.awt.Point o = SwingUtilities.convertPoint(c.getParent(), c.getLocation(), p);
            int x = Math.max(0, o.x - 40);
            int y = Math.max(0, o.y - 20);
            int w = Math.min(full.getWidth() - x, c.getWidth() + 80);
            int h = Math.min(full.getHeight() - y, c.getHeight() + 20 + 70);
            AqShots.write(dir, name + "-zoom.png", upscale(full.getSubimage(x, y, w, h), 2));
        }
    }

    @Test
    public void writesSpeciesCardScreenshots() throws Exception {
        Path dir = AqShots.dir("1605");
        if (dir == null) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 520, null);
            p.applyStateForTests(tank(6, 2, 14, 6));
            p.toggleReleaseModeForTests();
            for (int k = 0; k < 8; k++) {
                p.advance(0.1);
            }
            List<com.example.ui.CandyButton> bs = p.releaseSpeciesButtonsForTests();
            AquariumSpeciesCard card = p.speciesCardViewForTests();

            card.hover(bs.get(0));
            card.fireDelayForTests();
            shot(dir, p, "01-day-tetra");

            p.releaseStripForTests().reveal(13);
            card.hover(bs.get(10));
            card.fireDelayForTests();
            shot(dir, p, "02-day-pleco-cleaner");

            card.hover(bs.get(13));
            card.fireDelayForTests();
            shot(dir, p, "03-day-cory-right-edge");

            card.hover(bs.get(0));
            card.fireDelayForTests();
            shot(dir, p, "04-day-tetra-left-edge");

            p.setHourForTests(22);
            for (int k = 0; k < 4; k++) {
                p.advance(0.1);
            }
            card.hover(bs.get(6));
            card.fireDelayForTests();
            shot(dir, p, "05-night-jelly");
            p.releaseStripForTests().reveal(11);
            card.hover(bs.get(11));
            card.fireDelayForTests();
            shot(dir, p, "06-night-nerite-cleaner");

            p.setHourForTests(12);
            p.applyStateForTests(tank(14, 6, 14, 6));
            p.releaseStripForTests().reveal(1);
            card.hover(bs.get(1));
            card.fireDelayForTests();
            shot(dir, p, "07-day-clown-tank-full");
            p.releaseStripForTests().reveal(12);
            card.hover(bs.get(12));
            card.fireDelayForTests();
            shot(dir, p, "08-day-amano-cleaners-full");
            p.dispose();

            // 窄視窗：放魚列有左右箭頭，捲到右邊再停在鼠魚
            AquariumPanel n = AqShots.panel(520, 420, null);
            n.applyStateForTests(tank(6, 2, 14, 6));
            n.toggleReleaseModeForTests();
            while (n.releaseStripForTests().scrollBy(1)) {
                // 捲到最右
            }
            List<com.example.ui.CandyButton> nb = n.releaseSpeciesButtonsForTests();
            AquariumSpeciesCard nc = n.speciesCardViewForTests();
            nc.hover(nb.get(13));
            nc.fireDelayForTests();
            shot(dir, n, "09-narrow-cory-after-scroll");
            n.dispose();

            // 矮視窗
            AquariumPanel s = AqShots.panel(900, 260, null);
            s.applyStateForTests(tank(6, 2, 14, 6));
            s.toggleReleaseModeForTests();
            AquariumSpeciesCard sc = s.speciesCardViewForTests();
            sc.hover(s.releaseSpeciesButtonsForTests().get(5));
            sc.fireDelayForTests();
            shot(dir, s, "10-short-puffer");
            s.dispose();
        });
    }
}
