package com.example.server.relay;

import io.javalin.Javalin;
import io.javalin.websocket.WsConnectContext;
import io.javalin.websocket.WsContext;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * {@code /ws/game-relay}：遊戲 TCP 房間中繼（#1713），讓 SysHelper「經典遊戲」外掛的好友免裝其他軟體、
 * 免設定路由器就能跨網連線對戰。公開端點（跟迷你 BBS 一樣免登入），只轉發位元組、不落盤，限制寫在 {@link GameRelayHub}。
 *
 * <p>連線參數：房主 {@code ?role=host&game=lf2}；加入者 {@code ?role=guest&room=LF2-XXXX}。
 */
public final class GameRelayRoutes {

    private static final Logger LOG = Logger.getLogger(GameRelayRoutes.class.getName());
    public static final String PATH = "/ws/game-relay";
    /** 客戶端每幾秒送一次 ping；超過這個時間完全沒有訊息就斷線。 */
    static final Duration IDLE_TIMEOUT = Duration.ofMinutes(2);
    static final long SWEEP_SECONDS = 30;

    private final GameRelayHub hub;
    private final LongSupplier clock;
    private ScheduledExecutorService sweeper;

    public GameRelayRoutes() {
        this(new GameRelayHub(), System::currentTimeMillis);
    }

    GameRelayRoutes(GameRelayHub hub, LongSupplier clock) {
        this.hub = hub;
        this.clock = clock;
    }

    public GameRelayHub hub() {
        return hub;
    }

    public void register(Javalin app) {
        app.ws(PATH, ws -> {
            ws.onConnect(this::connect);
            ws.onMessage(ctx -> hub.text(ctx.sessionId(), ctx.message(), clock.getAsLong()));
            ws.onBinaryMessage(ctx -> {
                byte[] data = new byte[ctx.length()];
                System.arraycopy(ctx.data(), ctx.offset(), data, 0, ctx.length());
                hub.binary(ctx.sessionId(), data, clock.getAsLong());
            });
            ws.onClose(ctx -> hub.closed(ctx.sessionId()));
            ws.onError(ctx -> hub.closed(ctx.sessionId()));
        });
        sweeper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "game-relay-sweep");
            t.setDaemon(true);
            return t;
        });
        sweeper.scheduleWithFixedDelay(() -> {
            try {
                int n = hub.sweep(clock.getAsLong());
                if (n > 0) {
                    LOG.info("遊戲中繼：清掉閒置房間 " + n + " 間");
                }
            } catch (RuntimeException e) {
                LOG.warning("遊戲中繼清理失敗：" + e);
            }
        }, SWEEP_SECONDS, SWEEP_SECONDS, TimeUnit.SECONDS);
        app.events(e -> e.serverStopping(this::stop));
    }

    void stop() {
        if (sweeper != null) {
            sweeper.shutdownNow();
        }
    }

    private void connect(WsConnectContext ctx) {
        ctx.session.setIdleTimeout(IDLE_TIMEOUT);
        ctx.session.setMaxBinaryMessageSize(GameRelayHub.MAX_PAYLOAD + 4L);
        ctx.session.setMaxTextMessageSize(GameRelayHub.MAX_TEXT);
        GameRelayHub.Peer peer = peer(ctx);
        String role = ctx.queryParam("role");
        String ip = clientIp(ctx);
        long now = clock.getAsLong();
        if ("host".equals(role)) {
            hub.host(ctx.sessionId(), peer, ip, ctx.queryParam("game"), now);
        } else if ("guest".equals(role)) {
            hub.guest(ctx.sessionId(), peer, ip, ctx.queryParam("room"), now);
        } else {
            peer.sendText(GameRelayHub.error("缺少連線角色").toString());
            peer.close(1008, "role");
        }
    }

    static GameRelayHub.Peer peer(WsContext ctx) {
        return new GameRelayHub.Peer() {
            @Override
            public void sendText(String json) {
                synchronized (ctx.session) {
                    if (ctx.session.isOpen()) {
                        ctx.send(json);
                    }
                }
            }

            @Override
            public void sendBinary(byte[] frame) {
                synchronized (ctx.session) {
                    if (ctx.session.isOpen()) {
                        ctx.send(ByteBuffer.wrap(frame));
                    }
                }
            }

            @Override
            public void close(int code, String reason) {
                try {
                    ctx.closeSession(code, reason);
                } catch (RuntimeException e) {
                    LOG.fine("遊戲中繼關閉失敗：" + e);
                }
            }
        };
    }

    /** 跟迷你 BBS 同規則：CF-Connecting-IP、（受信代理時）X-Forwarded-For 最右段、連線位址。 */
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
