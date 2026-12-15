package com.example.server.bbs;

import com.example.server.auth.AuthService;
import io.javalin.Javalin;
import io.javalin.websocket.WsContext;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * {@code /ws/bbs}：迷你 ANSI BBS 的 WebSocket 入口（#1656）。公開註冊（#1721：new 註冊要設密碼並等站長核准、guest 唯讀參觀）；
 * 站長用同一組管理密碼與登入鎖定規則（{@link AuthService}）。
 *
 * <p>伺服器送文字 frame（UTF-8）；客戶端送文字或二進位 frame 都可以（二進位當 UTF-8）。
 */
public final class BbsRoutes {

    private static final Logger LOG = Logger.getLogger(BbsRoutes.class.getName());
    public static final String PATH = "/ws/bbs";
    public static final int MAX_SESSIONS = 200;
    static final Duration IDLE_TIMEOUT = Duration.ofMinutes(30);

    private final BbsStore store;
    private final AuthService authService;
    private final Map<String, BbsSession> sessions = new ConcurrentHashMap<>();
    /** 線上名單／踢人用（#1771）。 */
    private final BbsOnline registry = new BbsOnline();

    public BbsRoutes(AuthService authService, BbsStore store) {
        this.authService = authService;
        this.store = store;
    }

    public BbsStore store() {
        return store;
    }

    BbsOnline registry() {
        return registry;
    }

    public int online() {
        return sessions.size();
    }

    public void register(Javalin app) {
        app.ws(PATH, ws -> {
            ws.onConnect(ctx -> {
                ctx.session.setIdleTimeout(IDLE_TIMEOUT);
                if (sessions.size() >= MAX_SESSIONS) {
                    ctx.send("\u001b[H\u001b[2J\u001b[1;31m目前連線人數已滿，請稍後再試。\u001b[m\r\n");
                    ctx.closeSession(1013, "busy");
                    return;
                }
                BbsSession session = new BbsSession(store, this::online, adminAuth(), clientIp(ctx), sink(ctx),
                        System::currentTimeMillis, registry);
                sessions.put(ctx.sessionId(), session);
                session.start();
            });
            ws.onMessage(ctx -> {
                BbsSession s = sessions.get(ctx.sessionId());
                if (s != null) {
                    s.onText(ctx.message());
                }
            });
            ws.onBinaryMessage(ctx -> {
                BbsSession s = sessions.get(ctx.sessionId());
                if (s != null) {
                    byte[] data = new byte[ctx.length()];
                    System.arraycopy(ctx.data(), ctx.offset(), data, 0, ctx.length());
                    s.onBytes(data);
                }
            });
            ws.onClose(ctx -> drop(ctx.sessionId()));
            ws.onError(ctx -> drop(ctx.sessionId()));
        });
    }

    private void drop(String id) {
        BbsSession s = sessions.remove(id);
        if (s != null) {
            s.closed();
        }
    }

    private BbsSession.AdminAuth adminAuth() {
        return new BbsSession.AdminAuth() {
            @Override
            public int lockedSeconds(String source) {
                AuthService.LoginLockStatus st = authService.getLoginLockStatus(source);
                return st.isLocked() ? Math.max(1, st.remainingSec) : 0;
            }

            @Override
            public boolean check(String password, String source) {
                if (authService.getLoginLockStatus(source).isLocked()) {
                    return false;
                }
                if (authService.checkAdminPassword(password)) {
                    authService.clearLoginAttempt(source);
                    return true;
                }
                authService.recordLoginFailure(source);
                LOG.info("BBS 站長登入失敗");
                return false;
            }
        };
    }

    private static BbsSession.Sink sink(WsContext ctx) {
        return new BbsSession.Sink() {
            @Override
            public void send(String ansi) {
                try {
                    if (ctx.session.isOpen()) {
                        ctx.send(ansi);
                    }
                } catch (RuntimeException e) {
                    LOG.fine("BBS 送出失敗：" + e);
                }
            }

            @Override
            public void close() {
                try {
                    ctx.closeSession(1000, "bye");
                } catch (RuntimeException e) {
                    LOG.fine("BBS 關閉失敗：" + e);
                }
            }
        };
    }

    /** 跟 {@code IpResolver} 同規則：CF-Connecting-IP、（受信代理時）X-Forwarded-For 最右段、連線位址。 */
    static String clientIp(WsContext ctx) {
        String cf = ctx.header("CF-Connecting-IP");
        if (cf != null && !cf.isBlank()) {
            return cf.trim();
        }
        if (Boolean.getBoolean("punchclock.trustProxy")) {
            String forwarded = ctx.header("X-Forwarded-For");
            if (forwarded != null && !forwarded.isEmpty()) {
                String[] parts = forwarded.split(",");
                String last = parts[parts.length - 1].trim();
                if (!last.isEmpty()) {
                    return last;
                }
            }
        }
        SocketAddress addr = ctx.session.getRemoteAddress();
        if (addr instanceof InetSocketAddress) {
            InetSocketAddress in = (InetSocketAddress) addr;
            return in.getAddress() != null ? in.getAddress().getHostAddress() : in.getHostString();
        }
        return "unknown";
    }
}
