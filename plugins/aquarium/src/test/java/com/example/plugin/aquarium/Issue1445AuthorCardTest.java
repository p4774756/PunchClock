package com.example.plugin.aquarium;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1445 App 水族箱外掛：一行低調作者署名＋可複製信箱，不彈窗、不搶焦點、無音效。 */
public class Issue1445AuthorCardTest {

    @Test
    public void authorEmailIsAssembledAndLineIsQuiet() throws Exception {
        assertEquals("p4774756", AquariumPanel.AUTHOR_HANDLE);
        assertEquals("p4774756" + '@' + "gmail.com", AquariumPanel.authorEmail());
        assertEquals("作者 p4774756  " + AquariumPanel.authorEmail(), AquariumPanel.authorLineText(false));
        assertEquals("已複製信箱", AquariumPanel.authorLineText(true));

        List<String> copied = new ArrayList<>();
        Preferences prefs = Preferences.userRoot().node("island-test/aqua-1445/" + UUID.randomUUID());
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null, prefs);
            try {
                assertFalse(p.authorLineTextForTests(), p.authorLineTextForTests().contains("打卡"));
                assertTrue(p.authorLineTextForTests(), p.authorLineTextForTests().contains("作者 p4774756"));
                assertTrue(p.authorLineTextForTests().contains(AquariumPanel.authorEmail()));
                assertFalse("署名行不該搶焦點", p.authorLineFocusableForTests());
                p.setEmailCopierForTests(copied::add);
                p.copyAuthorEmail();
                assertEquals("已複製信箱", p.authorLineTextForTests());
                assertEquals(List.of(AquariumPanel.authorEmail()), copied);
            } finally {
                p.dispose();
            }
        });
    }

    @Test
    public void writesPanelScreenshot() throws Exception {
        Preferences prefs = Preferences.userRoot().node("island-test/aqua-1445/" + UUID.randomUUID());
        Path dir = shotDir();
        Files.createDirectories(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                AquariumPanel p = new AquariumPanel(() -> null, prefs);
                if (!p.isDisplayable()) {
                    p.addNotify();
                }
                p.setSize(700, 480);
                p.validate();
                p.doLayout();
                for (int i = 0; i < 24; i++) {
                    p.advance(0.08);
                }
                p.validate();
                p.doLayout();
                p.fitCanvas();
                BufferedImage img = new BufferedImage(700, 480, BufferedImage.TYPE_INT_RGB);
                p.paint(img.getGraphics());
                assertTrue(ImageIO.write(img, "png", dir.resolve("app-panel.png").toFile()));
                p.dispose();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static Path shotDir() {
        String ov = System.getProperty("issue1445.shots");
        if (ov != null && !ov.isEmpty()) {
            return Paths.get(ov);
        }
        Path extra = Paths.get("/workspace/batch3/shots/1445");
        return Files.isDirectory(extra.getParent()) ? extra : Paths.get("target", "shots-1445");
    }
}
