package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** #1515 上排只留「放魚」「音效」、魚雷只在駕駛時出現、省電移到下方小字並記住、看不到就暫停。 */
public class Issue1515ToolbarTest {

    @Test
    public void topBarHasOnlyReleaseAndSoundUntilDriving() throws Exception {
        Path shots = AqShots.dir("1515");
        Preferences prefs = Preferences.userRoot().node("aq-test-1515-" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(900, 420, prefs);
                AtomicLong clock = new AtomicLong(10_000);
                p.setClockForTests(clock::get);
                p.advance(0.1);
                List<String> texts = p.buttonTextsForTests();
                List<String> food = Arrays.asList("薄片", "豐年蝦", "海藻錠");
                texts.removeAll(food);
                assertEquals(texts.toString(), Arrays.asList("放魚", "音效"), texts);
                assertFalse(p.torpedoButtonVisibleForTests());
                AqShots.write(shots, "toolbar-idle.png", AqShots.paintPanel(p));

                p.handleKeyForTests(KeyEvent.VK_D, true);
                p.advance(0.1);
                assertTrue(p.isDrivingForTests());
                assertTrue("駕駛時多出「魚雷」", p.torpedoButtonVisibleForTests());
                assertTrue(p.buttonTextsForTests().contains("泡泡槍"));
                for (int i = 0; i < 6; i++) {
                    p.advance(0.05);
                }
                AqShots.write(shots, "toolbar-driving.png", AqShots.paintPanel(p));

                p.focusLostForTests();
                assertFalse("離開駕駛就收起「魚雷」", p.torpedoButtonVisibleForTests());
                p.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void lowPowerLivesInTheBottomLineAndIsRemembered() throws Exception {
        Path shots = AqShots.dir("1515");
        Preferences prefs = Preferences.userRoot().node("aq-test-1515-lp-" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(900, 420, prefs);
                assertEquals("省電畫面：關", p.lowPowerTextForTests());
                p.clickLowPowerForTests();
                assertTrue(p.isLowPower());
                assertEquals("省電畫面：開", p.lowPowerTextForTests());
                assertEquals(AquariumPanel.LOW_POWER_FRAME_MS, p.frameDelayForTests());
                p.advance(0.1);
                AqShots.write(shots, "lowpower-on.png", AqShots.paintPanel(p));
                p.dispose();
                AquariumPanel q = AqShots.panel(900, 420, prefs);
                assertTrue("重開後記得", q.isLowPower());
                assertEquals("省電畫面：開", q.lowPowerTextForTests());
                q.clickLowPowerForTests();
                assertFalse(prefs.getBoolean(AquariumPanel.PREF_LOW_POWER, true));
                q.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void minimizingPausesAnimationAndRestoringResumes() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicBoolean iconified = new AtomicBoolean(false);
        AquariumPanel[] holder = new AquariumPanel[1];
        JFrame[] frame = new JFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            frame[0] = new JFrame("aq-1515");
            frame[0].setFocusableWindowState(false);
            AquariumPanel p = new AquariumPanel(() -> null, null);
            p.setIconifiedForTests(iconified::get);
            frame[0].add(p);
            frame[0].setSize(640, 420);
            frame[0].setVisible(true);
            holder[0] = p;
        });
        try {
            SwingUtilities.invokeAndWait(() -> assertTrue("看得到就跑動畫", holder[0].isAnimatingForTests()));
            iconified.set(true);
            SwingUtilities.invokeAndWait(() -> {
                holder[0].syncRunningForTests();
                assertFalse("縮小就暫停", holder[0].isAnimatingForTests());
            });
            iconified.set(false);
            SwingUtilities.invokeAndWait(() -> {
                holder[0].syncRunningForTests();
                assertTrue("還原就恢復", holder[0].isAnimatingForTests());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                holder[0].dispose();
                frame[0].dispose();
            });
        }
    }

    @Test
    public void hiddenPanelDoesNotAnimate() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null, null);
            p.syncRunningForTests();
            assertFalse(p.visibleNow());
            assertFalse(p.isAnimatingForTests());
            p.dispose();
        });
    }
}
