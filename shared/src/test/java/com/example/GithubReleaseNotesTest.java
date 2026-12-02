package com.example;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GithubReleaseNotesTest {

    private static final String V16_BODY = "SysHelper.jar（需先安裝 Java 11 或以上）。同時附上相同內容的 SKLbaby.jar，供舊版自動更新使用。\n"
            + "\n"
            + "相對 v4.4.15 的變更：\n"
            + "- 好友訊息、傳檔、遠端動作與在線狀態改走 SSE 即時推送，收到通知幾乎零延遲（#1267）\n"
            + "- 內建斷線自動重連與公司 proxy 偵測，若環境不支援串流會自動退回原本的 30 秒輪詢（#1267）\n";

    private static final String V15_BODY = "SysHelper.jar（需先安裝 Java 11 或以上）。同時附上相同內容的 SKLbaby.jar，供舊版自動更新使用。\n"
            + "\n"
            + "相對 v4.4.14 的變更：\n"
            + "- 新增「臺灣身分證產生器」內建外掛與動態底部導覽分頁，支援產生與驗碼（#1266）\n"
            + "- 重寫 README，讓一般使用者能直接下載並啟動 SysHelper.jar（#1264）\n";

    private static final String BOILERPLATE_ONLY =
            "SysHelper.jar（需先安裝 Java 11 或以上）。同時附上相同內容的 SKLbaby.jar，供舊版自動更新使用。";

    @Test
    public void singleVersionAheadKeepsCleanNotesAndStripsBoilerplate() {
        List<GithubReleaseNotes.Release> releases = List.of(
                GithubReleaseNotes.Release.published("4.4.16", V16_BODY),
                GithubReleaseNotes.Release.published("4.4.15", V15_BODY),
                GithubReleaseNotes.Release.published("4.4.14", "舊版"));
        String text = GithubReleaseNotes.format("4.4.15", "4.4.16", releases);
        assertFalse(text.contains("SysHelper.jar"));
        assertFalse(text.contains("SKLbaby.jar（需先安裝"));
        assertFalse(text.contains("相對 v4.4.15 的變更"));
        assertFalse("單版不加版本標題", text.contains("v4.4.16"));
        assertTrue(text.startsWith("・好友訊息、傳檔、遠端動作與在線狀態改走 SSE"));
        assertTrue(text.contains("・內建斷線自動重連"));
        assertFalse(text.contains("臺灣身分證"));
        assertFalse(text.contains("…"));
        String section = GithubReleaseNotes.dialogSection(text);
        assertTrue(section.startsWith("這次修改：\n・好友訊息"));
    }

    @Test
    public void multiVersionGapAggregatesNewerReleasesAndSkipsCurrentAndOlder() {
        List<GithubReleaseNotes.Release> releases = List.of(
                GithubReleaseNotes.Release.published("4.4.16", V16_BODY),
                new GithubReleaseNotes.Release("4.4.16-rc.1", "不該出現的預覽", false, true),
                new GithubReleaseNotes.Release("4.4.15", V15_BODY, true, false),
                GithubReleaseNotes.Release.published("4.4.15", V15_BODY),
                GithubReleaseNotes.Release.published("4.4.14", "- 這是目前這版，不該列入"),
                GithubReleaseNotes.Release.published("4.4.13", BOILERPLATE_ONLY));
        String text = GithubReleaseNotes.format("4.4.14", "4.4.16", releases);
        assertTrue(text.startsWith("v4.4.16\n・好友訊息"));
        assertTrue(text.contains("\n\nv4.4.15\n・新增「臺灣身分證產生器」"));
        assertFalse(text.contains("v4.4.14"));
        assertFalse(text.contains("v4.4.13"));
        assertFalse(text.contains("不該出現的預覽"));
        assertFalse(text.contains("這是目前這版"));
        assertFalse(text.contains("SysHelper.jar（需先安裝"));
        assertEquals(-1, text.indexOf("…"));
    }

    @Test
    public void boilerplateOnlyReleaseUsesPlaceholder() {
        String text = GithubReleaseNotes.formatSingleBody(BOILERPLATE_ONLY);
        assertEquals(GithubReleaseNotes.EMPTY_NOTES, text);
        String grouped = GithubReleaseNotes.format("4.4.11", "4.4.13", List.of(
                GithubReleaseNotes.Release.published("4.4.13", BOILERPLATE_ONLY),
                GithubReleaseNotes.Release.published("4.4.12", "SKLbaby.jar（需先安裝 Java 11 或以上）。")));
        assertEquals("v4.4.13\n" + GithubReleaseNotes.EMPTY_NOTES
                + "\n\nv4.4.12\n" + GithubReleaseNotes.EMPTY_NOTES, grouped);
    }

    @Test
    public void formatFallsBackToLatestLinesWhenListIsEmpty() {
        String text = GithubReleaseNotes.format("4.4.15", "4.4.16", List.of(),
                List.of("SysHelper.jar（需先安裝 Java 11 或以上）。",
                        "相對 v4.4.15 的變更：",
                        "- 好友訊息、傳檔改走 SSE 即時推送（#1267）"));
        assertEquals("・好友訊息、傳檔改走 SSE 即時推送（#1267）", text);
        assertEquals("", GithubReleaseNotes.format("4.4.15", "4.4.16", List.of(), List.of()));
        assertEquals("", GithubReleaseNotes.dialogSection("  "));
    }

    @Test
    public void selectCapsWhenManyReleasesExist() {
        List<GithubReleaseNotes.Release> releases = new ArrayList<>();
        for (int i = 30; i >= 1; i--) {
            releases.add(GithubReleaseNotes.Release.published("4.5." + i, "- 項目 " + i));
        }
        List<GithubReleaseNotes.Release> selected =
                GithubReleaseNotes.select("4.5.0", "4.5.30", releases);
        assertEquals(GithubReleaseNotes.MAX_RELEASES_SHOWN, selected.size());
        assertEquals("4.5.30", selected.get(0).version);
        assertEquals("4.5.21", selected.get(selected.size() - 1).version);
        String text = GithubReleaseNotes.format("4.5.0", "4.5.30", releases);
        assertTrue(text.startsWith("v4.5.30\n・項目 30"));
        assertTrue(text.contains("v4.5.21\n・項目 21"));
        assertFalse(text.contains("v4.5.20"));
        assertFalse(text.contains("項目 1\n") || text.endsWith("項目 1"));
        assertFalse(text.contains("v4.5.0"));
    }

    @Test
    public void selectIgnoresNewerThanOfferedLatest() {
        List<GithubReleaseNotes.Release> releases = List.of(
                GithubReleaseNotes.Release.published("4.4.17", "- 還沒上架"),
                GithubReleaseNotes.Release.published("4.4.16", "- 最新正式版"));
        List<GithubReleaseNotes.Release> selected =
                GithubReleaseNotes.select("4.4.15", "4.4.16", releases);
        assertEquals(1, selected.size());
        assertEquals("4.4.16", selected.get(0).version);
    }
}
