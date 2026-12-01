package com.example.server.web;

import com.example.server.store.AquariumStore;
import com.example.server.util.IpResolver;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.javalin.Javalin;
import io.javalin.http.Context;

import java.util.Collections;
import java.util.Map;

/** 像素水族箱佛系養成 API（#1214）。讀寫都不必登入，但有輕量節流。 */
public final class AquariumRoutes {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final AquariumStore store;

    public AquariumRoutes(AquariumStore store) {
        this.store = store;
    }

    public void register(Javalin app) {
        app.get("/api/aquarium", this::get);
        app.post("/api/aquarium/action", this::action);
    }

    private void get(Context ctx) {
        ctx.json(store.snapshot());
    }

    private void action(Context ctx) {
        Map<String, Object> payload = readPayload(ctx);
        Object rawAction = payload.get("action");
        String action = rawAction == null ? "" : String.valueOf(rawAction);
        AquariumStore.Result result = store.apply(action, payload, IpResolver.clientIp(ctx));
        ctx.status(result.status).json(result.body);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readPayload(Context ctx) {
        String raw = ctx.body();
        if (raw == null || raw.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            Map<?, ?> parsed = GSON.fromJson(raw, Map.class);
            if (parsed == null) {
                return Collections.emptyMap();
            }
            return (Map<String, Object>) parsed;
        } catch (RuntimeException ex) {
            return Collections.emptyMap();
        }
    }
}
