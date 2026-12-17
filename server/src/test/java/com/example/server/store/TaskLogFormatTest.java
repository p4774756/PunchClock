package com.example.server.store;

import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1925 設備紀錄：新狀態放最前面、沒原因不帶空的「原因：」。 */
public class TaskLogFormatTest {

    @Test
    public void transitionPutsNewStatusFirstWithReason() {
        assertEquals("【成功】任務【發射!】（原：等待中）｜單次已完成 | [成功] 執行成功!",
                ClientStore.formatTaskTransition("發射!", "等待中", "成功", "單次已完成 | [成功] 執行成功!"));
    }

    @Test
    public void transitionWithoutReasonOmitsReasonCompletely() {
        assertEquals("【等待中】任務【發射!】（原：已取消）",
                ClientStore.formatTaskTransition("發射!", "已取消", "等待中", ""));
        assertEquals("【等待中】任務【發射!】（原：已取消）",
                ClientStore.formatTaskTransition("發射!", "已取消", "等待中", null));
        assertEquals("【等待中】任務【發射!】（原：已取消）",
                ClientStore.formatTaskTransition("發射!", "已取消", "等待中", "   "));
    }

    @Test
    public void resultAndReportedAlsoLeadWithStatus() {
        assertEquals("【失敗】任務【a】回報執行結果｜逾時", ClientStore.formatTaskResult("a", "失敗", "逾時"));
        assertEquals("【成功】任務【a】回報執行結果", ClientStore.formatTaskResult("a", "成功", ""));
        assertEquals("【等待中】任務【a】上報狀態（2026-12-17 08:00）",
                ClientStore.formatTaskReported("a", "等待中", "2026-12-17 08:00"));
        assertEquals("【等待中】任務【a】上報狀態", ClientStore.formatTaskReported("a", "等待中", ""));
    }

    @Test
    public void logTaskTransitionsWritesNewFormat() {
        ClientStore store = new ClientStore();
        Map<String, Object> client = store.getOrCreateClient("pc-1");
        List<Map<String, Object>> first = new ArrayList<>();
        first.add(task("t1", "發射!", "CANCELLED", ""));
        client.put("tasks", first);

        List<Map<String, Object>> next = new ArrayList<>();
        next.add(task("t1", "發射!", "SCHEDULED", ""));
        store.logTaskTransitions(client, next);
        client.put("tasks", next);

        List<Map<String, Object>> done = new ArrayList<>();
        done.add(task("t1", "發射!", "SUCCESS", "單次已完成"));
        store.logTaskTransitions(client, done);

        List<String> texts = eventTexts(client);
        assertTrue(texts.toString(), texts.contains("【等待中】任務【發射!】（原：已取消）"));
        assertTrue(texts.toString(), texts.contains("【成功】任務【發射!】（原：等待中）｜單次已完成"));
        for (String t : texts) {
            assertFalse("不再有空的原因：" + t, t.contains("原因："));
            assertFalse("不再有箭頭舊格式：" + t, t.contains("→"));
        }
    }

    private static Map<String, Object> task(String id, String name, String status, String message) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("id", id);
        t.put("name", name);
        t.put("status", status);
        t.put("message", message);
        return t;
    }

    @SuppressWarnings("unchecked")
    private static List<String> eventTexts(Map<String, Object> client) {
        List<String> out = new ArrayList<>();
        Object log = client.get("eventLog");
        if (log instanceof List) {
            for (Object e : (List<Object>) log) {
                out.add(String.valueOf(((Map<String, Object>) e).get("text")));
            }
        }
        return out;
    }
}
