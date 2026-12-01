package com.example.server.web;

import io.javalin.Javalin;
import io.javalin.http.Context;

import java.io.IOException;
import java.io.InputStream;

/** 站點根路徑 favicon，以及首頁狀態卡的火辣女特助頭像。 */
public final class PublicFaviconRoutes {

    private PublicFaviconRoutes() {
    }

    public static void register(Javalin app) {
        app.get("/favicon.ico", ctx -> send(ctx, "/public/favicon.ico", "image/x-icon"));
        app.get("/favicon.svg", ctx -> send(ctx, "/public/favicon.svg", "image/svg+xml"));
        app.get("/apple-touch-icon.png", ctx -> send(ctx, "/public/apple-touch-icon.png", "image/png"));
        app.get("/icon-192.png", ctx -> send(ctx, "/public/icon-192.png", "image/png"));
        app.get("/icon-512.png", ctx -> send(ctx, "/public/icon-512.png", "image/png"));
        app.get("/img/oki-avatar.webp", ctx -> send(ctx, "/public/img/oki-avatar.webp", "image/webp"));
    }

    private static void send(Context ctx, String path, String contentType) {
        try (InputStream in = PublicFaviconRoutes.class.getResourceAsStream(path)) {
            if (in == null) {
                ctx.status(404);
                return;
            }
            ctx.contentType(contentType);
            ctx.header("Cache-Control", "public, max-age=86400");
            ctx.result(in.readAllBytes());
        } catch (IOException e) {
            ctx.status(500);
        }
    }
}