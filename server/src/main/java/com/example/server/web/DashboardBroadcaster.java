package com.example.server.web;

import com.google.gson.Gson;
import io.javalin.websocket.WsContext;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 裝置主控台的 WebSocket 推送。#1926 起每條連線記住登入的帳號：
 * 推送前依帳號過濾裝置清單（一般帳號只收到自己的裝置），並重新確認 session，
 * 帳號被停用或登出的連線直接關掉。
 */
public final class DashboardBroadcaster {

    public static final String ADMIN = "admin";

    private final Map<WsContext, Viewer> sockets = new ConcurrentHashMap<>();
    private final Gson gson;
    private volatile Function<String, String> sessionResolver;
    private volatile BiFunction<String, List<Map<String, Object>>, List<Map<String, Object>>> clientFilter;

    public DashboardBroadcaster(Gson gson) {
        this.gson = gson;
    }

    /**
     * @param sessionResolver session 票 → 目前有效的帳號（無效回 null）
     * @param clientFilter    (帳號, 完整裝置清單) → 這個帳號看得到的清單
     */
    public void configureViewers(Function<String, String> sessionResolver,
                                 BiFunction<String, List<Map<String, Object>>, List<Map<String, Object>>> clientFilter) {
        this.sessionResolver = sessionResolver;
        this.clientFilter = clientFilter;
    }

    /** 舊介面：視為 admin、不重新驗證 session（只給測試用）。 */
    public void add(WsContext ctx) {
        sockets.put(ctx, new Viewer(ADMIN, null));
    }

    public void add(WsContext ctx, String username, String sessionToken) {
        sockets.put(ctx, new Viewer(username == null ? ADMIN : username, sessionToken));
    }

    public void remove(WsContext ctx) {
        sockets.remove(ctx);
    }

    public int connectionCount() {
        return sockets.size();
    }

    public void broadcast(Map<String, Object> payload) {
        Map<String, String> byUser = new HashMap<>();
        for (Map.Entry<WsContext, Viewer> entry : sockets.entrySet()) {
            WsContext socket = entry.getKey();
            Viewer viewer = entry.getValue();
            if (!stillSignedIn(viewer)) {
                close(socket);
                continue;
            }
            String data = byUser.computeIfAbsent(viewer.username, u -> gson.toJson(viewPayload(payload, u)));
            try {
                socket.send(data);
            } catch (Exception ignored) {
                sockets.remove(socket);
            }
        }
    }

    public void sendInitialSnapshot(WsContext ctx, Supplier<Map<String, Object>> snapshotSupplier) {
        Viewer viewer = sockets.get(ctx);
        String user = viewer != null ? viewer.username : ADMIN;
        ctx.send(gson.toJson(viewPayload(snapshotSupplier.get(), user)));
    }

    /** #1926 帳號被停用或刪除：關掉它所有主控台連線。 */
    public int closeViewer(String username) {
        int closed = 0;
        for (Map.Entry<WsContext, Viewer> entry : sockets.entrySet()) {
            if (entry.getValue().username.equals(username)) {
                close(entry.getKey());
                closed++;
            }
        }
        return closed;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> viewPayload(Map<String, Object> payload, String username) {
        BiFunction<String, List<Map<String, Object>>, List<Map<String, Object>>> filter = clientFilter;
        if (filter == null || payload == null || !(payload.get("clients") instanceof List)) {
            return payload;
        }
        Map<String, Object> copy = new LinkedHashMap<>(payload);
        copy.put("clients", filter.apply(username, (List<Map<String, Object>>) payload.get("clients")));
        if (copy.containsKey("totalClients")) {
            copy.put("totalClients", ((List<?>) copy.get("clients")).size());
        }
        return copy;
    }

    private boolean stillSignedIn(Viewer viewer) {
        Function<String, String> resolver = sessionResolver;
        if (viewer.sessionToken == null || resolver == null) {
            return true;
        }
        String now = resolver.apply(viewer.sessionToken);
        return now != null && now.equals(viewer.username);
    }

    private void close(WsContext socket) {
        sockets.remove(socket);
        try {
            socket.session.close();
        } catch (Exception ignored) {
            // 連線可能早就斷了
        }
    }

    private static final class Viewer {
        final String username;
        final String sessionToken;

        Viewer(String username, String sessionToken) {
            this.username = username;
            this.sessionToken = sessionToken;
        }
    }
}
