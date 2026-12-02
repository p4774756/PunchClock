package com.example;

import com.example.service.HeartbeatService.UpdateNotice;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 檢查更新通知套用條件，以及「這次修改」跨版本說明的整理。 */
public class AppClientUpdateUiTest {

    private static final String SHA =
            "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final String PATH =
            "https://github.com/p4774756/PunchClock/releases/download/v4.4.16/SysHelper.jar";

    @Test
    public void backgroundHeartbeatNoticeIsIgnoredUnlessManual() {
        assertFalse(AppClientUpdateUi.acceptServerUpdateNotice(false, false));
        assertFalse(AppClientUpdateUi.acceptServerUpdateNotice(false, true));
        assertFalse(AppClientUpdateUi.acceptServerUpdateNotice(true, true));
        assertTrue(AppClientUpdateUi.acceptServerUpdateNotice(true, false));
    }

    @Test
    public void notesSectionPrefersAggregatedReleaseNotesWithoutEllipsis() {
        String aggregated = "v4.4.16\n・好友訊息、傳檔改走 SSE 即時推送（#1267）\n\n"
                + "v4.4.15\n・新增「臺灣身分證產生器」外掛（#1266）";
        UpdateNotice notice = new UpdateNotice("4.4.16", "", "2026-12-03T00:00:00Z", SHA, 30_000L, PATH,
                List.of("只會在沒有 releaseNotes 時用到"), 9, aggregated);
        String text = AppClientUpdateUi.notesSection(notice);
        assertTrue(text.startsWith("這次修改：\n" + aggregated));
        assertFalse(text.contains("…"));
        assertFalse(text.contains("還有"));
        assertFalse(text.contains("只會在沒有 releaseNotes 時用到"));
    }

    @Test
    public void notesSectionFallsBackToChangeLinesAndStripsBoilerplate() {
        UpdateNotice notice = new UpdateNotice("4.4.16", "", "2026-12-03T00:00:00Z", SHA, 30_000L, PATH,
                List.of("SysHelper.jar（需先安裝 Java 11 或以上）。",
                        "相對 v4.4.15 的變更：",
                        "- 好友訊息、傳檔改走 SSE 即時推送（#1267）",
                        "- 內建斷線自動重連與公司 proxy 偵測（#1267）"),
                0, "");
        String text = AppClientUpdateUi.notesSection(notice);
        assertEquals("這次修改：\n・好友訊息、傳檔改走 SSE 即時推送（#1267）\n"
                + "・內建斷線自動重連與公司 proxy 偵測（#1267）", text);
        assertFalse(text.contains("…"));
    }

    @Test
    public void notesSectionKeepsEveryBulletWhenManyChangesExist() {
        List<String> changes = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            changes.add("- 項目 " + i);
        }
        UpdateNotice notice = new UpdateNotice("4.4.16", "", "", SHA, 1L, PATH, changes, 3, "");
        String text = AppClientUpdateUi.notesSection(notice);
        assertTrue(text.startsWith("這次修改：\n・項目 1"));
        assertTrue(text.contains("・項目 20"));
        assertFalse(text.contains("…"));
        assertFalse(text.contains("還有"));
    }
}
