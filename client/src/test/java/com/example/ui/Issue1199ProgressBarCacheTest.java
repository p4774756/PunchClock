package com.example.ui;

import com.example.pet.DesktopPetSpriteLoader;
import org.junit.Test;

import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.Font;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1199：進度條建立（installUI）不再於 EDT 重複解碼米嚕與跑步影格。 */
public class Issue1199ProgressBarCacheTest {

    @Test
    public void loadRunFramesIsCachedAcrossCalls() {
        BufferedImage[] first = PetWalkerProgressBarUI.loadRunFrames();
        assertNotNull(first);
        assertTrue("跑步影格應有資料", first.length > 0);
        int decodes = PetWalkerProgressBarUI.runDecodeCountForTest();
        for (int i = 0; i < 10; i++) {
            assertSame(first, PetWalkerProgressBarUI.loadRunFrames());
        }
        assertEquals(decodes, PetWalkerProgressBarUI.runDecodeCountForTest());
    }

    @Test
    public void clearingRunFramesCacheDecodesExactlyOnceMore() {
        PetWalkerProgressBarUI.loadRunFrames();
        PetWalkerProgressBarUI.clearRunFramesCacheForTest();
        int before = PetWalkerProgressBarUI.runDecodeCountForTest();
        BufferedImage[] again = PetWalkerProgressBarUI.loadRunFrames();
        PetWalkerProgressBarUI.loadRunFrames();
        assertEquals(before + 1, PetWalkerProgressBarUI.runDecodeCountForTest());
        assertTrue(again.length > 0);
    }

    @Test
    public void creatingProgressBarsAndRelayCardsReusesCaches() throws Exception {
        // 先暖快取（等同 App 啟動後的背景預載）。
        DesktopPetSpriteLoader.Frames warm = DesktopPetSpriteLoader.load();
        PetWalkerProgressBarUI.loadRunFrames();
        int spriteDecodes = DesktopPetSpriteLoader.decodeCountForTest();
        int runDecodes = PetWalkerProgressBarUI.runDecodeCountForTest();

        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < 3; i++) {
                JProgressBar bar = new JProgressBar(0, 100);
                bar.setUI(new PetWalkerProgressBarUI());
                PetWalkerProgressBarUI.stopMotionIfPresent(bar);
            }
            Font font = new Font("SansSerif", Font.PLAIN, 13);
            for (int i = 0; i < 2; i++) {
                PeerChatRelayCard card = new PeerChatRelayCard(font);
                card.showOutboundTransfer("notes-" + i + ".zip", "12 KB");
            }
        });

        assertEquals("按傳送建立進度卡不應再重新解碼米嚕影格",
                spriteDecodes, DesktopPetSpriteLoader.decodeCountForTest());
        assertEquals("進度卡不應再重新解碼跑步影格",
                runDecodes, PetWalkerProgressBarUI.runDecodeCountForTest());
        assertSame(warm, DesktopPetSpriteLoader.load());
    }
}
