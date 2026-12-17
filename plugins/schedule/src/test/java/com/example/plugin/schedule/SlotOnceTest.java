package com.example.plugin.schedule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1717 單次模式的純邏輯：預設日期、過期判斷、設定檔讀寫與舊設定相容（全部用固定時間，不看機器時區）。 */
public class SlotOnceTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 11, 9, 30, 0);

    @Test
    public void defaultDateIsTodayWhenTimeStillAhead() {
        assertEquals(LocalDate.of(2026, 12, 11), SlotOnce.defaultDate(9, 31, NOW));
        assertEquals(LocalDate.of(2026, 12, 11), SlotOnce.defaultDate(23, 59, NOW));
    }

    @Test
    public void defaultDateIsTomorrowWhenTimePassedOrNow() {
        assertEquals(LocalDate.of(2026, 12, 12), SlotOnce.defaultDate(9, 29, NOW));
        assertEquals("剛好現在也算已過", LocalDate.of(2026, 12, 12), SlotOnce.defaultDate(9, 30, NOW));
        assertEquals(LocalDate.of(2027, 1, 1), SlotOnce.defaultDate(8, 0, LocalDateTime.of(2026, 12, 31, 9, 0)));
    }

    @Test
    public void targetUsesChosenDateOrFallsBackToDefault() {
        SlotOnce once = new SlotOnce();
        once.setOnce(true);
        assertEquals(LocalDateTime.of(2026, 12, 12, 8, 0), once.target(8, 0, NOW));
        once.setDate(LocalDate.of(2027, 2, 3));
        assertEquals(LocalDateTime.of(2027, 2, 3, 8, 5), once.target(8, 5, NOW));
    }

    @Test
    public void lateMeansMoreThanGraceAfterTrigger() {
        LocalDateTime trigger = LocalDateTime.of(2026, 12, 11, 10, 0, 0);
        assertFalse(SlotOnce.isLate(trigger, trigger.minusSeconds(1)));
        assertFalse(SlotOnce.isLate(trigger, trigger));
        assertFalse(SlotOnce.isLate(trigger, trigger.plusMinutes(2)));
        assertTrue(SlotOnce.isLate(trigger, trigger.plusMinutes(2).plusSeconds(1)));
        assertFalse(SlotOnce.isLate(null, NOW));
    }

    @Test
    public void parseDateIsStrictIso() {
        assertEquals(LocalDate.of(2026, 12, 31), SlotOnce.parseDate(" 2026-12-31 "));
        assertNull(SlotOnce.parseDate(""));
        assertNull(SlotOnce.parseDate(null));
        assertNull(SlotOnce.parseDate("2026/12/31"));
        assertNull(SlotOnce.parseDate("2026-1-5"));
        assertNull(SlotOnce.parseDate("2026-02-30"));
        assertNull(SlotOnce.parseDate("2026-13-01"));
    }

    @Test
    public void saveAndLoadRoundTrip() throws Exception {
        Path file = tmp.getRoot().toPath().resolve("data").resolve(SlotOnce.FILE_NAME);
        SlotOnce once = new SlotOnce();
        once.setOnce(true);
        once.setDate(LocalDate.of(2027, 3, 4));
        once.setDateManual(true);
        assertTrue(once.save(file));
        assertTrue(Files.readString(file).contains("\"enabled\": false"));
        SlotOnce back = SlotOnce.load(file);
        assertFalse("新格式以 enabled 為準，setOnce 只是舊欄位", back.isEnabled());
        assertEquals(LocalDate.of(2027, 3, 4), back.date());
        assertTrue(back.isDateManual());

        back.setEnabled(true);
        assertTrue(back.save(file));
        assertTrue(SlotOnce.load(file).isEnabled());
        assertTrue("單次啟用中時舊欄位 mode 寫 once，舊版外掛讀得懂", Files.readString(file).contains("\"mode\": \"once\""));
        back.setEnabled(false);
        assertTrue(back.save(file));
        assertFalse(SlotOnce.load(file).isEnabled());
    }

    @Test
    public void legacyOrBrokenFilesDefaultToDaily() throws Exception {
        assertFalse("沒有檔案", SlotOnce.load(tmp.getRoot().toPath().resolve("nope.json")).isOnce());
        assertFalse("null 路徑", SlotOnce.load(null).isOnce());
        Path file = tmp.newFile("once.json").toPath();
        for (String text : new String[] {"", "{}", "null", "[]", "{not json", "{\"mode\":\"weekly\"}",
                "{\"foo\":1,\"date\":\"2026-12-31\"}"}) {
            Files.writeString(file, text);
            SlotOnce loaded = SlotOnce.load(file);
            assertFalse("應預設每日：" + text, loaded.isOnce());
        }
        Files.writeString(file, "{\"mode\":\"once\",\"date\":\"garbage\",\"dateManual\":true}");
        SlotOnce loaded = SlotOnce.load(file);
        assertTrue(loaded.isOnce());
        assertNull("壞日期當作沒選", loaded.date());
        assertFalse(loaded.isDateManual());
    }
}
