package com.example.server.pdftagger;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1251 記憶體工作階段：閒置逾時、份數上限、頁面快取上限。 */
public class PdfTaggerStoreTest {

    @BeforeClass
    public static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void idleSessionsExpireAfterTtl() throws Exception {
        AtomicLong now = new AtomicLong(1_000L);
        PdfTaggerStore store = new PdfTaggerStore(now::get, 3, 15L * 60L * 1000L);
        PdfTaggerStore.Slot slot = store.open("owner", "a.pdf", blankPdf(1));
        now.addAndGet(14L * 60L * 1000L);
        store.require("owner", slot.token());
        now.addAndGet(16L * 60L * 1000L);
        store.evictIdle();
        assertEquals(0, store.activeCount());
        assertTrue(slot.closed);
        expectGone(store, "owner", slot.token());
    }

    @Test
    public void capEvictsLeastRecentlyUsed() throws Exception {
        AtomicLong now = new AtomicLong(1_000L);
        PdfTaggerStore store = new PdfTaggerStore(now::get, 2, 60_000L);
        PdfTaggerStore.Slot a = store.open("owner", "a.pdf", blankPdf(1));
        now.incrementAndGet();
        PdfTaggerStore.Slot b = store.open("owner", "b.pdf", blankPdf(1));
        now.incrementAndGet();
        store.require("owner", a.token());
        now.incrementAndGet();
        PdfTaggerStore.Slot c = store.open("owner", "c.pdf", blankPdf(1));
        assertEquals(2, store.activeCount());
        assertTrue(b.closed);
        assertFalse(a.closed);
        store.require("owner", c.token());
        expectGone(store, "owner", b.token());
    }

    @Test
    public void ownerMismatchIsRejectedAndCloseAllReleases() throws Exception {
        PdfTaggerStore store = new PdfTaggerStore();
        PdfTaggerStore.Slot slot = store.open("owner", "a.pdf", blankPdf(1));
        expectGone(store, "someone-else", slot.token());
        assertFalse(store.close("someone-else", slot.token()));
        store.closeAll();
        assertEquals(0, store.activeCount());
        assertTrue(slot.closed);
    }

    @Test
    public void pagePngCacheIsCapped() throws Exception {
        PdfSession session = PdfSession.open("big.pdf", blankPdf(8), "");
        for (int i = 0; i < 8; i++) {
            session.pagePng(i);
        }
        assertEquals(PdfSession.MAX_CACHED_PAGES, session.cachedPageCount());
        session.close();
        assertEquals(0, session.cachedPageCount());
    }

    private static void expectGone(PdfTaggerStore store, String owner, String token) {
        try {
            store.require(owner, token);
            fail("expected session to be gone");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    private static byte[] blankPdf(int pages) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) {
                doc.addPage(new PDPage(PDRectangle.A6));
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
