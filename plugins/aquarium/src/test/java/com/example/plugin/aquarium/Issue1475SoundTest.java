package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1475 合成音效：預設靜音、手動打開才出聲、看不到就安靜並釋放、短音節流。 */
public class Issue1475SoundTest {

    /** 假輸出：記錄開關與寫出的最大音量。 */
    static final class FakeOutput implements AquariumSound.Output {
        final AtomicInteger opens = new AtomicInteger();
        final AtomicInteger closes = new AtomicInteger();
        final AtomicInteger writes = new AtomicInteger();
        volatile int peak;

        @Override
        public boolean open(int rate) {
            opens.incrementAndGet();
            return true;
        }

        @Override
        public void write(byte[] pcm, int len) {
            writes.incrementAndGet();
            for (int i = 0; i + 1 < len; i += 2) {
                int v = Math.abs((short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8)));
                if (v > peak) {
                    peak = v;
                }
            }
            try {
                Thread.sleep(2);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void close() {
            closes.incrementAndGet();
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier ok) throws InterruptedException {
        for (int i = 0; i < 400 && !ok.getAsBoolean(); i++) {
            Thread.sleep(5);
        }
    }

    @Test
    public void silentByDefaultNothingOpensNothingQueues() {
        FakeOutput out = new FakeOutput();
        AquariumSound s = new AquariumSound(() -> out, System::currentTimeMillis);
        s.setShown(true);
        s.playFeed();
        s.playBubble();
        s.playPoke();
        s.playScrub();
        s.playTorpedo();
        assertFalse(s.isEnabled());
        assertFalse(s.isRunning());
        assertTrue(s.played.isEmpty());
        assertEquals(0, out.opens.get());
        s.close();
    }

    @Test
    public void enabledAndShownPlaysThenHidingReleases() throws Exception {
        FakeOutput out = new FakeOutput();
        AquariumSound s = new AquariumSound(() -> out, System::currentTimeMillis);
        s.setEnabled(true);
        assertFalse("看不到時不開輸出", s.isRunning());
        s.setShown(true);
        waitFor(() -> out.writes.get() > 3);
        assertEquals(1, out.opens.get());
        s.playFeed();
        assertEquals(List.of("feed"), s.played);
        s.setShown(false);
        waitFor(() -> !s.isRunning());
        assertFalse("看不到就停掉背景執行緒", s.isRunning());
        assertEquals("並釋放輸出", 1, out.closes.get());
        s.playBubble();
        assertEquals("看不到時不再排音", 1, s.played.size());
        s.setShown(true);
        waitFor(() -> out.opens.get() == 2);
        s.close();
        waitFor(() -> !s.isRunning());
        assertFalse(s.isRunning());
        assertEquals(2, out.closes.get());
        s.playPoke();
        assertEquals(1, s.played.size());
    }

    @Test
    public void ambientIsQuietAndFadesIn() throws Exception {
        FakeOutput out = new FakeOutput();
        AquariumSound s = new AquariumSound(() -> out, System::currentTimeMillis);
        s.setEnabled(true);
        s.setShown(true);
        waitFor(() -> out.writes.get() > 30);
        s.close();
        waitFor(() -> !s.isRunning());
        assertTrue("背景水聲很小聲：" + out.peak, out.peak < 32767 * 0.12);
    }

    @Test
    public void shortSoundsAreThrottled() {
        AtomicLong now = new AtomicLong(10_000);
        AquariumSound s = new AquariumSound(() -> null, now::get);
        s.setEnabled(true);
        s.setShown(true);
        s.playBubble();
        now.addAndGet(50);
        s.playBubble();
        now.addAndGet(80);
        s.playBubble();
        s.playScrub();
        now.addAndGet(100);
        s.playScrub();
        now.addAndGet(50);
        s.playScrub();
        s.playFeed();
        now.addAndGet(60);
        s.playFeed();
        now.addAndGet(40);
        s.playFeed();
        s.playPoke();
        now.addAndGet(70);
        s.playPoke();
        now.addAndGet(20);
        s.playPoke();
        assertEquals(List.of("bubble", "bubble", "scrub", "scrub", "feed", "feed", "poke", "poke"), s.played);
        s.close();
    }

    @Test
    public void synthesizedVoicesAreShortAndSoft() {
        Random r = new Random(1);
        float[][] all = {AquariumSound.renderFeed(r), AquariumSound.renderBubble(r), AquariumSound.renderPoke(),
                AquariumSound.renderScrub(r), AquariumSound.renderTorpedo(r), AquariumSound.renderPlink(r)};
        for (float[] v : all) {
            assertTrue(v.length > 0 && v.length <= AquariumSound.RATE / 2);
            float peak = 0;
            for (float f : v) {
                peak = Math.max(peak, Math.abs(f));
            }
            assertTrue("有聲音", peak > 0.005);
            assertTrue("不刺耳：" + peak, peak < 0.25);
            assertTrue("尾巴收乾淨", Math.abs(v[v.length - 1]) < 0.01);
        }
    }

    @Test
    public void panelDefaultsOffRemembersChoiceAndStaysSilentWhenOff() throws Exception {
        Preferences prefs = Preferences.userRoot().node("aq-test-1475-" + UUID.randomUUID());
        try {
            List<String> labels = new ArrayList<>();
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(640, 400, prefs);
                AquariumSound quiet = new AquariumSound(() -> null, System::currentTimeMillis);
                p.setSoundForTests(quiet);
                assertFalse("預設靜音", p.isSoundOn());
                assertTrue(p.buttonTextsForTests().contains("音效"));
                p.dropFood(80, 40);
                p.tapAt(200, 30);
                p.fireTorpedo();
                assertTrue("沒打開就完全無聲（含魚雷）", quiet.played.isEmpty());
                p.setSoundOn(true);
                labels.addAll(p.buttonTextsForTests());
                p.dispose();
            });
            assertTrue(labels.contains("音效開"));
            assertTrue("記住打開", prefs.getBoolean(AquariumPanel.PREF_SOUND, false));
            FakeOutput out = new FakeOutput();
            AquariumSound[] held = new AquariumSound[1];
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel q = AqShots.panel(640, 400, prefs);
                assertTrue("重開仍記得", q.isSoundOn());
                held[0] = new AquariumSound(() -> out, System::currentTimeMillis);
                q.setSoundForTests(held[0]);
                assertTrue(held[0].isEnabled());
                held[0].setShown(true);
                q.setSoundOn(false);
                assertFalse("記住關閉", prefs.getBoolean(AquariumPanel.PREF_SOUND, true));
                assertFalse(q.isSoundOn());
                assertTrue(q.buttonTextsForTests().contains("音效"));
                q.dispose();
            });
            waitFor(() -> !held[0].isRunning());
            assertFalse("關掉外掛不留背景聲音", held[0].isRunning());
            assertEquals(out.opens.get(), out.closes.get());
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void torpedoPlaysOnlyWhenSoundIsOn() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(640, 400, null);
            AquariumSound s = new AquariumSound(() -> null, System::currentTimeMillis);
            p.setSoundForTests(s);
            s.setShown(true);
            p.setSoundOn(true);
            assertTrue(p.fireTorpedo());
            assertTrue(s.played.contains("torpedo"));
            p.dispose();
        });
    }

    @Test
    public void writesScreenshots() throws Exception {
        java.nio.file.Path dir = AqShots.dir("1475");
        if (dir == null) {
            return;
        }
        Preferences prefs = Preferences.userRoot().node("aq-test-1475-shot-" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(640, 400, prefs);
                p.setSoundForTests(new AquariumSound(() -> null, System::currentTimeMillis));
                p.advance(0.1);
                java.awt.image.BufferedImage off = AqShots.paintPanel(p);
                AqShots.write(dir, "toolbar-sound-off.png", off.getSubimage(0, 0, 640, 120));
                p.setSoundOn(true);
                java.awt.image.BufferedImage on = AqShots.paintPanel(p);
                AqShots.write(dir, "toolbar-sound-on.png", on.getSubimage(0, 0, 640, 120));
                AquariumPanel narrow = AqShots.panel(380, 300, prefs);
                narrow.setSoundForTests(new AquariumSound(() -> null, System::currentTimeMillis));
                narrow.advance(0.1);
                AqShots.write(dir, "narrow-380.png", AqShots.paintPanel(narrow));
                p.dispose();
                narrow.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }
}
