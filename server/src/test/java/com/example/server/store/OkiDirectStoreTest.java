package com.example.server.store;

import org.junit.Test;

import java.nio.file.Files;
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

    @Test
    public void ledgerSurvivesStopAndKeepsMultipleIssues() throws Exception {
        AtomicLong clock = new AtomicLong(10_000L);
        java.nio.file.Path file = Files.createTempFile("oki-ledger", ".json");
        file.toFile().deleteOnExit();
        OkiDirectStore store = new OkiDirectStore(clock::get, file);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat("#1076 二樓泳褲剪裁"));
        clock.addAndGet(1_000L);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat("#1078 進行中狀態統一資料源"));
        store.stop();
        assertFalse(store.isActive(clock.get()));
        assertEquals("", store.note());
        assertEquals(0, store.ledgerItems().size());
        assertTrue(store.recentlyFinishedIssues(clock.get()).contains(1076));
        assertTrue(store.recentlyFinishedIssues(clock.get()).contains(1078));

        OkiDirectStore reloaded = new OkiDirectStore(clock::get, file);
        assertEquals(0, reloaded.ledgerItems().size());
    }

    @Test
    public void queueAddRemoveAndPromoteOnBeat() throws Exception {
        AtomicLong clock = new AtomicLong(10_000L);
        java.nio.file.Path file = Files.createTempFile("oki-ledger", ".json");
        file.toFile().deleteOnExit();
        OkiDirectStore store = new OkiDirectStore(clock::get, file);
        assertEquals(OkiDirectStore.QueueResult.OK, store.queueAdd("#1109 Oki狀態多單列表"));
        assertEquals(OkiDirectStore.QueueResult.MISSING, store.queueAdd("沒有單號"));
        assertEquals(1, store.queueItems().size());
        assertEquals(1109, store.queueItems().get(0).issue);
        clock.addAndGet(1_000L);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat("#1109 Oki狀態多單列表"));
        assertEquals(0, store.queueItems().size());
        assertEquals(1, store.ledgerItems().size());
        assertEquals(1109, store.ledgerItems().get(0).issue);

        assertEquals(OkiDirectStore.QueueResult.OK, store.queueAdd("#1110 排隊單"));
        assertEquals(OkiDirectStore.QueueResult.OK, store.queueRemove(1110));
        assertEquals(0, store.queueItems().size());

        OkiDirectStore reloaded = new OkiDirectStore(clock::get, file);
        assertEquals(1, reloaded.ledgerItems().size());
        assertEquals(0, reloaded.queueItems().size());
    }

    @Test
    public void queueAndLedgerExpireAfterTtl() {
        AtomicLong clock = new AtomicLong(10_000L);
        OkiDirectStore store = new OkiDirectStore(clock::get);
        assertEquals(OkiDirectStore.QueueResult.OK, store.queueAdd("#1110 排隊單"));
        clock.addAndGet(OkiDirectStore.QUEUE_TTL_MS);
        store.dropStale(clock.get());
        assertEquals(1, store.queueItems().size());
        clock.addAndGet(1L);
        store.dropStale(clock.get());
        assertEquals(0, store.queueItems().size());

        clock.set(20_000L);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat("#1109 Oki狀態多單列表"));
        clock.addAndGet(OkiDirectStore.ACTIVE_SLOT_TTL_MS + 1L);
        store.dropStale(clock.get());
        assertEquals(0, store.ledgerItems().size());
    }

    @Test
    public void activeSlotDroppedOnLoadWhenStale() throws Exception {
        AtomicLong clock = new AtomicLong(100_000L);
        java.nio.file.Path file = Files.createTempFile("oki-stale-load", ".json");
        file.toFile().deleteOnExit();
        String json = "{\"items\":[{\"issue\":401,\"note\":\"#401 殘留\",\"sinceMs\":1000,\"lastBeatMs\":1000}],\"queue\":[],\"finished\":[]}";
        Files.writeString(file, json);
        clock.set(100_000L + OkiDirectStore.ACTIVE_SLOT_TTL_MS + 1L);
        OkiDirectStore reloaded = new OkiDirectStore(clock::get, file);
        assertEquals(0, reloaded.ledgerItems().size());
    }

    @Test
    public void globalStopClearsAllLedgerSlots() {
        AtomicLong clock = new AtomicLong(10_000L);
        OkiDirectStore store = new OkiDirectStore(clock::get);
        store.beat("#1150 單筆");
        clock.addAndGet(1_000L);
        store.beat("#1154 第二張");
        store.stop();
        assertEquals(0, store.ledgerItems().size());
        assertFalse(store.isActive(clock.get()));
    }

    @Test
    public void stopIssueRemovesOnlyThatSlotAndRemembersGrace() throws Exception {
        AtomicLong clock = new AtomicLong(10_000L);
        java.nio.file.Path file = Files.createTempFile("oki-ledger", ".json");
        file.toFile().deleteOnExit();
        OkiDirectStore store = new OkiDirectStore(clock::get, file);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat("#1150 刪施工進度"));
        clock.addAndGet(1_000L);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat("#1154 整理工作狀態"));
        assertTrue(store.stopIssue(1150));
        assertTrue(store.isActive(clock.get()));
        assertEquals(1, store.ledgerItems().size());
        assertEquals(1154, store.ledgerItems().get(0).issue);
        assertEquals("#1154 整理工作狀態", store.note());
        assertTrue(store.recentlyFinishedIssues(clock.get()).contains(1150));
        assertTrue(store.attributedIssues(clock.get()).contains(1150));
        assertTrue(store.attributedIssues(clock.get()).contains(1154));

        OkiDirectStore reloaded = new OkiDirectStore(clock::get, file);
        assertEquals(1, reloaded.ledgerItems().size());
        assertEquals(1154, reloaded.ledgerItems().get(0).issue);
        assertTrue(reloaded.recentlyFinishedIssues(clock.get()).contains(1150));

        clock.addAndGet(OkiDirectStore.FINISHED_GRACE_MS + 1L);
        assertFalse(store.recentlyFinishedIssues(clock.get()).contains(1150));
        assertFalse(store.attributedIssues(clock.get()).contains(1150));
    }

    @Test
    public void dropFinishedRecordsGraceWindow() {
        AtomicLong clock = new AtomicLong(10_000L);
        OkiDirectStore store = new OkiDirectStore(clock::get);
        assertEquals(OkiDirectStore.BeatResult.OK, store.beat("#1151 合併說明"));
        store.dropFinished(n -> n == 1151);
        assertEquals(0, store.ledgerItems().size());
        assertTrue(store.recentlyFinishedIssues(clock.get()).contains(1151));
        assertTrue(store.attributedIssues(clock.get()).contains(1151));
    }

    private static String repeat(String unit, int times) {
        StringBuilder sb = new StringBuilder(times);
        for (int i = 0; i < times; i++) {
            sb.append(unit);
        }
        return sb.toString();
    }
}
