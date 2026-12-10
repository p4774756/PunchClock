package com.example.server.games;

import com.example.server.auth.AuthService;
import com.example.server.web.RouteSupport;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 私人雲端遊戲庫 API（#1665，DOS 與 GB／GBC 共用）。只接受桌面端的心跳密鑰（{@code Authorization: Bearer}），
 * 不吃瀏覽器 cookie、從不公開；沒帶密鑰一律 401。
 *
 * <ul>
 *   <li>{@code GET /api/cloud-games/{platform}}：列出遊戲（id、name、ext、sizeBytes、sha256、updatedAt）與容量。</li>
 *   <li>{@code GET /api/cloud-games/{platform}/{id}}：串流下載（{@code ETag} 為 sha256、{@code X-Game-Name} 為 URL 編碼的名稱）。</li>
 *   <li>{@code PUT /api/cloud-games/{platform}/{id}}：串流上傳覆蓋；名稱用 {@code X-Game-Name} 標頭或 {@code name} 參數（URL 編碼）。</li>
 *   <li>{@code DELETE /api/cloud-games/{platform}/{id}}：刪除。</li>
 * </ul>
 */
public final class CloudGameRoutes {

    public static final String PATH = "/api/cloud-games";
    public static final String NAME_HEADER = "X-Game-Name";
    public static final String EXT_HEADER = "X-Game-Ext";
    private static final Logger LOG = Logger.getLogger(CloudGameRoutes.class.getName());

    private final AuthService authService;
    private final CloudGameStore store;

    public CloudGameRoutes(AuthService authService, CloudGameStore store) {
        this.authService = authService;
        this.store = store;
    }

    public void register(Javalin app) {
        app.get(PATH + "/{platform}", this::list);
        app.get(PATH + "/{platform}/{id}", this::get);
        app.put(PATH + "/{platform}/{id}", this::put);
        app.delete(PATH + "/{platform}/{id}", this::delete);
    }

    private boolean authorized(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        if (authService.isHeartbeatAuthorized(ctx)) {
            return true;
        }
        ctx.status(HttpStatus.UNAUTHORIZED).json(RouteSupport.unauthorized());
        return false;
    }

    private void list(Context ctx) {
        if (!authorized(ctx)) {
            return;
        }
        handle(ctx, () -> {
            String platform = ctx.pathParam("platform");
            List<Map<String, Object>> games = new ArrayList<>();
            for (CloudGameStore.Info i : store.list(platform)) {
                games.add(i.toMap());
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", true);
            body.put("platform", platform);
            body.put("games", games);
            body.put("usedBytes", store.usedBytes());
            body.put("maxTotalBytes", store.maxTotalBytes());
            body.put("maxGameBytes", store.maxGameBytes());
            ctx.json(body);
        });
    }

    private void get(Context ctx) {
        if (!authorized(ctx)) {
            return;
        }
        handle(ctx, () -> {
            CloudGameStore.Blob blob = store.get(ctx.pathParam("platform"), ctx.pathParam("id"));
            if (blob == null) {
                ctx.status(HttpStatus.NOT_FOUND).json(Map.of("success", false, "message", "雲端沒有這款遊戲"));
                return;
            }
            InputStream in;
            try {
                in = Files.newInputStream(blob.file);
            } catch (java.nio.file.NoSuchFileException e) {
                ctx.status(HttpStatus.NOT_FOUND).json(Map.of("success", false, "message", "雲端沒有這款遊戲"));
                return;
            }
            ctx.header("ETag", "\"" + blob.info.sha256 + "\"");
            ctx.header("X-Game-Sha256", blob.info.sha256);
            ctx.header(NAME_HEADER, encode(blob.info.name));
            ctx.header(EXT_HEADER, blob.info.ext);
            ctx.header("X-Game-Updated-At", Long.toString(blob.info.updatedAt));
            ctx.header("Content-Length", Long.toString(blob.info.sizeBytes));
            ctx.contentType("zip".equals(blob.info.ext) ? "application/zip" : "application/octet-stream");
            ctx.result(in);
        });
    }

    private void put(Context ctx) {
        if (!authorized(ctx)) {
            return;
        }
        handle(ctx, () -> {
            String platform = ctx.pathParam("platform");
            String id = ctx.pathParam("id");
            String name = decode(ctx.header(NAME_HEADER));
            if (name == null || name.isBlank()) {
                name = ctx.queryParam("name");
            }
            String ext = ctx.header(EXT_HEADER);
            if (ext == null || ext.isBlank()) {
                ext = ctx.queryParam("ext");
            }
            long declared = -1;
            String len = ctx.header("Content-Length");
            if (len != null) {
                try {
                    declared = Long.parseLong(len.trim());
                } catch (NumberFormatException ignored) {
                    // 交給串流時的大小檢查
                }
            }
            CloudGameStore.Info info;
            try (InputStream in = ctx.req().getInputStream()) {
                info = store.put(platform, id, name, ext, in, declared);
            }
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
            boolean removed = store.delete(ctx.pathParam("platform"), ctx.pathParam("id"));
            if (!removed) {
                ctx.status(HttpStatus.NOT_FOUND).json(Map.of("success", false, "message", "雲端沒有這款遊戲"));
                return;
            }
            ctx.json(Map.of("success", true));
        });
    }

    /** 標頭只放 ASCII：名稱用 UTF-8 URL 編碼（空白為 %20）。 */
    static String encode(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static String decode(String s) {
        if (s == null) {
            return null;
        }
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    private interface Action {
        void run() throws CloudGameStore.Rejected, IOException;
    }

    private void handle(Context ctx, Action action) {
        try {
            action.run();
        } catch (CloudGameStore.Rejected r) {
            ctx.status(r.status).json(Map.of("success", false, "message", r.getMessage()));
        } catch (IOException e) {
            LOG.log(Level.WARNING, "雲端遊戲庫讀寫失敗", e);
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).json(Map.of("success", false, "message", "雲端遊戲庫讀寫失敗"));
        }
    }
}
