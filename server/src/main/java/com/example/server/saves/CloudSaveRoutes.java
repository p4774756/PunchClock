package com.example.server.saves;

import com.example.server.auth.AuthService;
import com.example.server.web.RouteSupport;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 遊戲雲端存檔 API（#1661）。只接受桌面端的心跳密鑰（{@code Authorization: Bearer}），不吃瀏覽器 cookie（免 CSRF 風險）。
 *
 * <ul>
 *   <li>{@code GET /api/cloud-saves}：列出槽位（slot、sizeBytes、updatedAt、sha256）。</li>
 *   <li>{@code GET /api/cloud-saves/{slot}}：下載 ZIP（{@code ETag} 為 sha256、{@code X-Save-Updated-At} 為 epoch 毫秒）。</li>
 *   <li>{@code PUT /api/cloud-saves/{slot}}：上傳 ZIP 覆蓋。</li>
 *   <li>{@code DELETE /api/cloud-saves/{slot}}：刪除。</li>
 * </ul>
 * 帳號：{@code X-Cloud-Save-Account} 標頭（同樣白名單），沒帶就用 {@value #DEFAULT_ACCOUNT}，
 * 同一組密鑰的多台電腦預設共用一份存檔，換電腦也能接著玩。
 */
public final class CloudSaveRoutes {

    public static final String PATH = "/api/cloud-saves";
    public static final String ACCOUNT_HEADER = "X-Cloud-Save-Account";
    public static final String DEFAULT_ACCOUNT = "default";
    private static final Logger LOG = Logger.getLogger(CloudSaveRoutes.class.getName());

    private final AuthService authService;
    private final CloudSaveStore store;

    public CloudSaveRoutes(AuthService authService, CloudSaveStore store) {
        this.authService = authService;
        this.store = store;
    }

    public void register(Javalin app) {
        app.get(PATH, this::list);
        app.get(PATH + "/{slot}", this::get);
        app.put(PATH + "/{slot}", this::put);
        app.delete(PATH + "/{slot}", this::delete);
    }

    private boolean authorized(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        if (authService.isHeartbeatAuthorized(ctx)) {
            return true;
        }
        ctx.status(HttpStatus.UNAUTHORIZED).json(RouteSupport.unauthorized());
        return false;
    }

    static String account(Context ctx) {
        String raw = ctx.header(ACCOUNT_HEADER);
        return raw == null || raw.isBlank() ? DEFAULT_ACCOUNT : raw.trim();
    }

    private void list(Context ctx) {
        if (!authorized(ctx)) {
            return;
        }
        handle(ctx, () -> {
            List<Map<String, Object>> slots = new ArrayList<>();
            for (CloudSaveStore.Info i : store.list(account(ctx))) {
                slots.add(i.toMap());
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", true);
            body.put("slots", slots);
            body.put("maxSlotBytes", store.maxSlotBytes());
            ctx.json(body);
        });
    }

    private void get(Context ctx) {
        if (!authorized(ctx)) {
            return;
        }
        handle(ctx, () -> {
            CloudSaveStore.Blob blob = store.get(account(ctx), ctx.pathParam("slot"));
            if (blob == null) {
                ctx.status(HttpStatus.NOT_FOUND).json(Map.of("success", false, "message", "雲端沒有這個存檔"));
                return;
            }
            ctx.header("ETag", "\"" + blob.info.sha256 + "\"");
            ctx.header("X-Save-Updated-At", Long.toString(blob.info.updatedAt));
            ctx.header("X-Save-Sha256", blob.info.sha256);
            ctx.contentType("application/zip");
            ctx.result(blob.bytes);
        });
    }

    private void put(Context ctx) {
        if (!authorized(ctx)) {
            return;
        }
        handle(ctx, () -> {
            String slot = ctx.pathParam("slot");
            String type = ctx.contentType() == null ? "" : ctx.contentType().toLowerCase(java.util.Locale.ROOT);
            if (!type.isEmpty() && !type.startsWith("application/zip") && !type.startsWith("application/octet-stream")
                    && !type.startsWith("application/x-zip")) {
                ctx.status(415).json(Map.of("success", false, "message", "請上傳 ZIP"));
                return;
            }
            String len = ctx.header("Content-Length");
            if (len != null) {
                try {
                    if (Long.parseLong(len.trim()) > store.maxSlotBytes()) {
                        ctx.status(413).json(Map.of("success", false,
                                "message", "存檔超過單一槽位上限"));
                        return;
                    }
                } catch (NumberFormatException ignored) {
                    // 交給讀完後的大小檢查
                }
            }
            CloudSaveStore.Info info = store.put(account(ctx), slot, ctx.bodyAsBytes());
            Map<String, Object> body = new LinkedHashMap<>(info.toMap());
            body.put("success", true);
            ctx.json(body);
        });
    }

    private void delete(Context ctx) {
        if (!authorized(ctx)) {
            return;
        }
        handle(ctx, () -> {
            boolean removed = store.delete(account(ctx), ctx.pathParam("slot"));
            if (!removed) {
                ctx.status(HttpStatus.NOT_FOUND).json(Map.of("success", false, "message", "雲端沒有這個存檔"));
                return;
            }
            ctx.json(Map.of("success", true));
        });
    }

    private interface Action {
        void run() throws CloudSaveStore.Rejected, IOException;
    }

    private void handle(Context ctx, Action action) {
        try {
            action.run();
        } catch (CloudSaveStore.Rejected r) {
            ctx.status(r.status).json(Map.of("success", false, "message", r.getMessage()));
        } catch (IOException e) {
            LOG.log(Level.WARNING, "雲端存檔讀寫失敗", e);
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).json(Map.of("success", false, "message", "雲端存檔讀寫失敗"));
        }
    }
}
