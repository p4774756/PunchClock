package com.example.server.store;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OkiDirectStoreTest {

    @Test
    public void acceptsIssueTitleNotesWithChinesePunctuation() {
        String note = "#960 二樓穴位改下拉選單，可照經絡或講義 12 區看";
        assertTrue(OkiDirectStore.isAllowedNote(note));
        AtomicLong clock = new AtomicLong(1_000L);
        OkiDirectStore store = new OkiDirectStore(clock::get);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat(note));
        assertEquals(note, store.note());
    }

    @Test
    public void acceptsMaxLengthAndRejectsLonger() {
        String ok = repeat("字", OkiDirectStore.MAX_NOTE_CHARS);
        String tooLong = ok + "多";
        assertTrue(OkiDirectStore.isAllowedNote(ok));
        assertFalse(OkiDirectStore.isAllowedNote(tooLong));
        OkiDirectStore store = new OkiDirectStore(() -> 1L);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat(ok));
        assertEquals(OkiDirectStore.BeatResult.BAD_NOTE, store.beat(tooLong));
        assertEquals(ok, store.note());
    }

    @Test
    public void rejectsPathsSecretsAndControlChars() {
        assertFalse(OkiDirectStore.isAllowedNote("/Users/x"));
        assertFalse(OkiDirectStore.isAllowedNote("見 PunchClock-oki/wt-960"));
        assertFalse(OkiDirectStore.isAllowedNote("branch ai/issue-960"));
        assertFalse(OkiDirectStore.isAllowedNote("DEV_STATUS_TOKEN=abc"));
        assertFalse(OkiDirectStore.isAllowedNote("Bearer abc"));
        assertFalse(OkiDirectStore.isAllowedNote("password=secret"));
        assertFalse(OkiDirectStore.isAllowedNote("第一行\n第二行"));
        OkiDirectStore store = new OkiDirectStore(() -> 1L);
        assertEquals(OkiDirectStore.BeatResult.BAD_NOTE, store.beat("修燈\u0007"));
        assertEquals(OkiDirectStore.BeatResult.BAD_NOTE, store.beat("修\n燈"));
    }

    @Test
    public void emptyNoteIsAllowed() {
        assertTrue(OkiDirectStore.isAllowedNote(""));
        OkiDirectStore store = new OkiDirectStore(() -> 1L);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat(null));
        assertEquals("", store.note());
    }

    private static String repeat(String unit, int times) {
        StringBuilder sb = new StringBuilder(times);
        for (int i = 0; i < times; i++) {
            sb.append(unit);
        }
        return sb.toString();
    }
}
