package com.example.server.web;

import com.google.gson.Gson;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/** #1926 WebSocket 推送依帳號過濾裝置清單。 */
public class DashboardBroadcasterViewerTest {

    @Test
    @SuppressWarnings("unchecked")
    public void payloadIsFilteredPerViewer() {
        DashboardBroadcaster b = new DashboardBroadcaster(new Gson());
        b.configureViewers(token -> null, (viewer, clients) -> clients.stream()
                .filter(c -> "admin".equals(viewer) || viewer.equals(c.get("owner")))
                .collect(Collectors.toList()));
        List<Map<String, Object>> clients = new ArrayList<>();
        clients.add(client("office", "admin"));
        clients.add(client("amy-pc", "amy"));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "STATUS_UPDATE");
        payload.put("clients", clients);

        List<Map<String, Object>> forAdmin = (List<Map<String, Object>>) b.viewPayload(payload, "admin").get("clients");
        List<Map<String, Object>> forAmy = (List<Map<String, Object>>) b.viewPayload(payload, "amy").get("clients");
        List<Map<String, Object>> forBob = (List<Map<String, Object>>) b.viewPayload(payload, "bob").get("clients");
        assertEquals(2, forAdmin.size());
        assertEquals(1, forAmy.size());
        assertEquals("amy-pc", forAmy.get(0).get("clientId"));
        assertEquals(0, forBob.size());
        assertEquals("原本的 payload 不被改動", 2, ((List<?>) payload.get("clients")).size());
    }

    @Test
    public void payloadWithoutClientsIsUntouched() {
        DashboardBroadcaster b = new DashboardBroadcaster(new Gson());
        b.configureViewers(token -> null, (viewer, clients) -> List.of());
        Map<String, Object> payload = Map.of("type", "CHECKIN_RESULT", "clientId", "x");
        assertSame(payload, b.viewPayload(payload, "amy"));
    }

    private static Map<String, Object> client(String id, String owner) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("clientId", id);
        c.put("owner", owner);
        return c;
    }
}
