package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.FontMetrics;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1514 駕駛提示補上「空白鍵 發射」，窄的時候縮短；「魚雷」鈕 tooltip 註明快捷鍵。 */
public class Issue1514SpaceHintTest {

    static AbstractButton findButton(Container c, String text) {
        for (Component k : c.getComponents()) {
            if (k instanceof AbstractButton && text.equals(((AbstractButton) k).getText())) {
                return (AbstractButton) k;
            }
            if (k instanceof Container) {
                AbstractButton b = findButton((Container) k, text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    @Test
    public void driveNoteMentionsSpaceAndShrinksWhenNarrow() {
        assertTrue(AquariumPanel.NOTE_DRIVE.contains("空白鍵 發射"));
        assertTrue(AquariumPanel.NOTE_DRIVE_SHORT.contains("空白 發射"));
        JLabel probe = new JLabel();
        FontMetrics fm = probe.getFontMetrics(probe.getFont());
        String boat = "（黃色 1 號艇）";
        assertEquals("還沒排版時用完整版", AquariumPanel.NOTE_DRIVE + boat, AquariumPanel.driveNote(boat, 0, fm));
        int full = fm.stringWidth(AquariumPanel.NOTE_DRIVE + boat);
        assertEquals(AquariumPanel.NOTE_DRIVE + boat, AquariumPanel.driveNote(boat, full, fm));
        assertEquals(AquariumPanel.NOTE_DRIVE_SHORT + boat, AquariumPanel.driveNote(boat, full - 1, fm));
        assertTrue(fm.stringWidth(AquariumPanel.NOTE_DRIVE_SHORT) < fm.stringWidth(AquariumPanel.NOTE_DRIVE));
        for (String banned : new String[] {"打卡", "新光", "小寶貝"}) {
            assertFalse(AquariumPanel.NOTE_DRIVE.contains(banned));
            assertFalse(AquariumPanel.TORPEDO_TIP.contains(banned));
        }
    }

    @Test
    public void wideAndNarrowPanelsShowTheRightHint() throws Exception {
        Path shots = AqShots.dir("1514");
        SwingUtilities.invokeAndWait(() -> {
            for (int w : new int[] {900, 260}) {
                Preferences prefs = Preferences.userRoot().node("test-aq-1514-" + w + "-" + System.nanoTime());
                AquariumPanel p = AqShots.panel(w, 420, prefs);
                AtomicLong clock = new AtomicLong(10_000);
                p.setClockForTests(clock::get);
                p.handleKeyForTests(KeyEvent.VK_D, true);
                p.advance(0.1);
                p.validate();
                p.doLayout();
                // 讓底部列排版、提示依寬度重挑
                layoutAll(p);
                assertTrue(p.isDrivingForTests());
                String note = p.noteTextForTests();
                if (w >= 900) {
                    assertEquals(AquariumPanel.NOTE_DRIVE, note);
                } else {
                    assertEquals(AquariumPanel.NOTE_DRIVE_SHORT, note);
                }
                for (int i = 0; i < 8; i++) {
                    p.advance(0.05);
                }
                BufferedImage img = AqShots.paintPanel(p);
                AqShots.write(shots, "drive-hint-" + w + ".png", img);
                p.dispose();
            }
        });
    }

    private static void layoutAll(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layoutAll((Container) k);
            }
        }
    }

    @Test
    public void torpedoButtonTooltipNamesTheShortcut() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null, Preferences.userRoot().node("test-aq-1514-tip-" + System.nanoTime()));
            p.fireTorpedo();
            AbstractButton b = findButton(p, "泡泡槍");
            assertNotNull(b);
            assertTrue(b.getToolTipText(), b.getToolTipText().contains("快捷鍵：空白鍵"));
            assertFalse(b.isFocusable());
            p.dispose();
        });
    }
}
