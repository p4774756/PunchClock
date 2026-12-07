package com.example.plugin.aquarium;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.function.LongSupplier;

/**
 * #1405 潛水艇全站同步（對應網頁 {@code pixel-aquarium-subsync.js}，#1360）。純邏輯、不碰 Swing 與網路。
 * 伺服器為準：駕駛節流上傳位置，其他人跟著看。
 * <p>#1466 一人一台：新伺服器的快照帶 {@code subs}（每台的短代號、色號、位置）；此時別人在開不會擋住自己開，
 * 滿了（409 reason=full）才擋一下。舊伺服器沒有 {@code subs} 時維持單艇（別人在開只能看）。
 * 座標一律用相對值：nx＝x／缸寬，u＝(y－水面)／(沙地頂－水面)。
 * <p>#1516 另帶深度 {@code z}（0 最前、1 最深）；舊伺服器或網頁沒送 z 時當作 0。
 * <p>所有方法都在 Swing 事件緒呼叫；送出動作由 {@link Sender} 非同步處理，回應再交給 {@link #handleResponse}。
 */
final class AquariumSubSync {

    /** 有別人同缸時的位置上傳間隔（約 8 Hz）。 */
    static final long POSE_INTERVAL_MS = 125;
    /** 只有自己時降到 1 Hz（只為了讓之後才進來的人知道位置）。 */
    static final long POSE_INTERVAL_ALONE_MS = 1000;
    /** 樂觀領取後等伺服器確認的最長時間。 */
    static final long CLAIM_PENDING_MS = 3000;
    /** 外插位置時最多信任多久的速度。 */
    static final double EXTRAPOLATE_MAX_S = 0.25;
    /** #1466 潛水艇滿了之後，多久才再試著開。 */
    static final long FULL_RETRY_MS = 5_000;

    static final String LOCAL = "local";
    static final String FREE = "free";
    static final String ME = "me";
    static final String OTHER = "other";

    /** 送出 claim／pose／release；實作要非同步，不可卡住事件緒。 */
    interface Sender {
        void send(String action, JsonObject payload);
    }

    interface RoleListener {
        void onRole(String next, String prev);
    }

    /** 伺服器快照。 */
    static final class Snap {
        String role = FREE;
        long seq;
        boolean hasPose;
        double nx;
        double u;
        double vx;
        double vy;
        int dir = 1;
        double z;
        long at;
        long releasedAt;
        long now;
        long idleMs = 25_000L;
        /** #1466 所有艇；舊伺服器沒有這個欄位時為 null。 */
        java.util.List<Boat> subs;
        int max;
        /** #1513 伺服器支援對戰（快照帶 maxHp）。 */
        boolean battle;
        int maxHp = 6;
        /** #1517 場上物件：道具泡泡、水雷、追蹤泡泡。 */
        java.util.List<Obj> items = new java.util.ArrayList<>();
        java.util.List<Obj> mines = new java.util.ArrayList<>();
        java.util.List<Obj> homing = new java.util.ArrayList<>();
    }

    /** #1517 場上的一個物件（相對座標）。 */
    static final class Obj {
        String id;
        String kind;
        String by;
        double nx;
        double u;
        double dx;
        double du;
    }

    /** #1466 快照裡的一台潛水艇（不含任何 clientId）。 */
    static final class Boat {
        String id;
        int slot;
        String label;
        boolean mine;
        boolean hasPose;
        double nx;
        double u;
        double vx;
        double vy;
        int dir = 1;
        double z;
        long at;
        /** #1513 對戰：血量（半格）、和平、沉沒、無敵、今天擊沉次數；舊伺服器 hp 為 -1。 */
        int hp = -1;
        boolean peace;
        boolean sunk;
        boolean invul;
        int sinks;
        /** #1517 手上的道具（null＝沒有）、剩餘次數、蓄力中、護盾、被聲納震到。 */
        String item;
        int charges;
        boolean charging;
        boolean shield;
        boolean stunned;
    }

    /** #1466 別人的一台：外插後的位置與色號。 */
    static final class Remote {
        final String id;
        final int slot;
        final String label;
        final Norm pose;

        Remote(String id, int slot, String label, Norm pose) {
            this.id = id;
            this.slot = slot;
            this.label = label;
            this.pose = pose;
        }
    }

    /** 相對座標。 */
    static final class Norm {
        final double nx;
        final double u;
        final double vx;
        final double vy;
        final int dir;
        /** #1516 深度 0..1。 */
        final double z;

        Norm(double nx, double u, double vx, double vy, int dir) {
            this(nx, u, vx, vy, dir, 0);
        }

        Norm(double nx, double u, double vx, double vy, int dir, double z) {
            this.nx = nx;
            this.u = u;
            this.vx = vx;
            this.vy = vy;
            this.dir = dir;
            this.z = clamp(Double.isFinite(z) ? z : 0, 0, 1);
        }
    }

    private final LongSupplier clock;
    private final Sender sender;
    private final RoleListener listener;
    private Snap snap;
    private String role = LOCAL;
    private long offset;
    private boolean haveOffset;
    private long pendingUntil;
    private long lastSent = Long.MIN_VALUE / 2;
    private boolean lastMoving;
    private int viewers = 1;
    private long fullUntil;
    private int fullNotices;

    AquariumSubSync(LongSupplier clock, Sender sender, RoleListener listener) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.sender = sender == null ? (a, p) -> { } : sender;
        this.listener = listener == null ? (n, p) -> { } : listener;
    }

    // ---------------------------------------------------------------- 座標換算

    static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    /** 本機像素座標 → 相對座標。 */
    static Norm toNorm(double x, double y, double vx, double vy, int dir, int width, int surface, int floor) {
        return toNorm(x, y, vx, vy, dir, 0, width, surface, floor);
    }

    /** #1516 帶深度 z 的版本。 */
    static Norm toNorm(double x, double y, double vx, double vy, int dir, double z, int width, int surface, int floor) {
        double range = Math.max(1, floor - surface);
        double w = Math.max(1, width);
        return new Norm(round4(clamp(x / w, 0, 1)), round4(clamp((y - surface) / range, 0, 1)),
                round4(vx / w), round4(vy / range), dir < 0 ? -1 : 1, round4(AquariumZ.clamp01(z)));
    }

    // ---------------------------------------------------------------- 快照

    /** 解析 SSE／回應裡的快照；不合法回 null。 */
    static Snap parse(JsonElement raw) {
        if (raw == null || !raw.isJsonObject()) {
            return null;
        }
        JsonObject o = raw.getAsJsonObject();
        String r = str(o, "role");
        if (!ME.equals(r) && !OTHER.equals(r) && !FREE.equals(r)) {
            return null;
        }
        JsonElement seq = o.get("seq");
        if (seq == null || !seq.isJsonPrimitive()) {
            return null;
        }
        Snap s = new Snap();
        s.role = r;
        try {
            s.seq = seq.getAsLong();
        } catch (NumberFormatException e) {
            return null;
        }
        JsonElement hp = o.get("hasPose");
        s.hasPose = hp != null && hp.isJsonPrimitive() && hp.getAsBoolean();
        s.nx = clamp(num(o, "nx", 0), 0, 1);
        s.u = clamp(num(o, "u", 0), 0, 1);
        s.vx = clamp(num(o, "vx", 0), -3, 3);
        s.vy = clamp(num(o, "vy", 0), -3, 3);
        s.dir = num(o, "dir", 1) < 0 ? -1 : 1;
        s.z = clamp(num(o, "z", 0), 0, 1);
        s.at = (long) num(o, "at", 0);
        s.releasedAt = (long) num(o, "releasedAt", 0);
        s.now = (long) num(o, "now", 0);
        s.idleMs = (long) num(o, "idleMs", 25_000);
        JsonElement subs = o.get("subs");
        if (subs != null && subs.isJsonArray()) {
            s.subs = new java.util.ArrayList<>();
            s.max = (int) num(o, "max", 4);
            s.battle = o.has("maxHp");
            JsonElement objs = o.get("objects");
            if (objs != null && objs.isJsonObject()) {
                parseObjs(objs.getAsJsonObject().get("items"), s.items, true);
                parseObjs(objs.getAsJsonObject().get("mines"), s.mines, false);
                parseObjs(objs.getAsJsonObject().get("homing"), s.homing, false);
            }
            s.maxHp = Math.max(1, Math.min(12, (int) num(o, "maxHp", 6)));
            for (JsonElement e : subs.getAsJsonArray()) {
                if (!e.isJsonObject() || s.subs.size() >= 16) {
                    continue;
                }
                JsonObject b = e.getAsJsonObject();
                String id = str(b, "id");
                if (id == null || id.isEmpty() || id.length() > 24) {
                    continue;
                }
                Boat boat = new Boat();
                boat.id = id;
                boat.slot = Math.max(0, Math.min(7, (int) num(b, "slot", 0)));
                String label = str(b, "label");
                boat.label = label == null ? (boat.slot + 1) + " 號艇" : (label.length() > 12 ? label.substring(0, 12) : label);
                JsonElement mine = b.get("mine");
                boat.mine = mine != null && mine.isJsonPrimitive() && mine.getAsJsonPrimitive().isBoolean() && mine.getAsBoolean();
                JsonElement bp = b.get("hasPose");
                boat.hasPose = bp != null && bp.isJsonPrimitive() && bp.getAsBoolean();
                boat.nx = clamp(num(b, "nx", 0), 0, 1);
                boat.u = clamp(num(b, "u", 0), 0, 1);
                boat.vx = clamp(num(b, "vx", 0), -3, 3);
                boat.vy = clamp(num(b, "vy", 0), -3, 3);
                boat.dir = num(b, "dir", 1) < 0 ? -1 : 1;
                boat.z = clamp(num(b, "z", 0), 0, 1);
                boat.at = (long) num(b, "at", 0);
                boat.hp = b.has("hp") ? Math.max(0, Math.min(12, (int) num(b, "hp", 0))) : -1;
                boat.peace = bool(b, "peace");
                boat.sunk = bool(b, "sunk");
                boat.invul = bool(b, "invul");
                boat.sinks = Math.max(0, Math.min(9999, (int) num(b, "sinks", 0)));
                String item = str(b, "item");
                boat.item = item != null && KNOWN_ITEMS.contains(item) ? item : null;
                boat.charges = Math.max(0, Math.min(9, (int) num(b, "charges", 0)));
                boat.charging = bool(b, "charging");
                boat.shield = bool(b, "shield");
                boat.stunned = bool(b, "stunned");
                s.subs.add(boat);
            }
        }
        return s;
    }

    static Snap parse(String json) {
        try {
            return parse(JsonParser.parseString(json));
        } catch (RuntimeException e) {
            return null;
        }
    }

    static final java.util.Set<String> KNOWN_ITEMS = new java.util.HashSet<>(
            java.util.Arrays.asList("laser", "homing", "mine", "sonar", "shield"));

    private static void parseObjs(JsonElement arr, java.util.List<Obj> out, boolean needKind) {
        if (arr == null || !arr.isJsonArray()) {
            return;
        }
        for (JsonElement e : arr.getAsJsonArray()) {
            if (!e.isJsonObject() || out.size() >= 32) {
                continue;
            }
            JsonObject o = e.getAsJsonObject();
            String id = str(o, "id");
            if (id == null || id.isEmpty() || id.length() > 24) {
                continue;
            }
            Obj x = new Obj();
            x.id = id;
            x.kind = str(o, "kind");
            if (needKind && (x.kind == null || !KNOWN_ITEMS.contains(x.kind))) {
                continue;
            }
            x.by = str(o, "by");
            x.nx = clamp(num(o, "nx", 0), 0, 1);
            x.u = clamp(num(o, "u", 0), 0, 1);
            x.dx = clamp(num(o, "dx", 1), -1, 1);
            x.du = clamp(num(o, "du", 0), -1, 1);
            out.add(x);
        }
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static double num(JsonObject o, String k, double d) {
        JsonElement e = o.get(k);
        try {
            double v = e != null && e.isJsonPrimitive() ? e.getAsDouble() : d;
            return Double.isNaN(v) || Double.isInfinite(v) ? d : v;
        } catch (NumberFormatException ex) {
            return d;
        }
    }

    // ---------------------------------------------------------------- 狀態機

    private void setRole(String next) {
        if (next.equals(role)) {
            return;
        }
        String prev = role;
        role = next;
        listener.onRole(next, prev);
    }

    /** 套用一份快照（SSE 或 POST 回應）；舊的（seq 較小）會被忽略。 */
    boolean applySnapshot(Snap p) {
        if (p == null) {
            return false;
        }
        if (snap != null && p.seq < snap.seq) {
            return false;
        }
        long now = clock.getAsLong();
        if (p.now != 0) {
            long off = p.now - now;
            offset = haveOffset ? offset + Math.round((off - offset) * 0.2) : off;
            haveOffset = true;
        }
        String eff = p.role;
        if (pendingUntil > now) {
            if (FREE.equals(eff) || (p.subs != null && OTHER.equals(eff))) {
                eff = ME;
            } else {
                pendingUntil = 0;
            }
        }
        snap = p;
        snap.role = eff;
        setRole(eff);
        return true;
    }

    boolean applySnapshot(JsonElement raw) {
        return applySnapshot(parse(raw));
    }

    /** POST 回應：409 代表有人先開了；body.sub 是最新快照。 */
    void handleResponse(int status, JsonObject body) {
        if (status == 409) {
            pendingUntil = 0;
            JsonElement reason = body == null ? null : body.get("reason");
            if (reason != null && reason.isJsonPrimitive() && "full".equals(reason.getAsString())) {
                fullUntil = clock.getAsLong() + FULL_RETRY_MS;
                fullNotices++;
            }
        }
        if (body != null && body.has("sub")) {
            applySnapshot(body.get("sub"));
        }
    }

    boolean hasSnapshot() {
        return snap != null;
    }

    /** #1466 伺服器是一人一台（快照有 subs）。 */
    boolean multi() {
        return snap != null && snap.subs != null;
    }

    /** #1466 被擋下（潛水艇滿了）的次數；面板用來顯示一次安靜提示。 */
    int fullNotices() {
        return fullNotices;
    }

    /** #1513 伺服器支援潛水艇對戰。 */
    boolean battle() {
        return snap != null && snap.subs != null && snap.battle;
    }

    /** #1517 目前快照的場上物件；沒有時回 null。 */
    Snap snapForBattle() {
        return snap != null && snap.battle ? snap : null;
    }

    int maxHp() {
        return snap == null ? 6 : snap.maxHp;
    }

    /** #1513 快照裡所有艇（計分板用）；沒有時回空清單。 */
    java.util.List<Boat> boats() {
        return snap == null || snap.subs == null ? java.util.Collections.emptyList() : snap.subs;
    }

    /** #1466 自己那台在快照裡的樣子（色號、標籤）；沒開或舊伺服器回 null。 */
    Boat mine() {
        if (snap == null || snap.subs == null) {
            return null;
        }
        for (Boat b : snap.subs) {
            if (b.mine) {
                return b;
            }
        }
        return null;
    }

    /** #1466 別人的每一台（最後位置＋短暫外插）；舊伺服器回空清單（改用 {@link #sampleOther}）。 */
    java.util.List<Remote> others() {
        java.util.List<Remote> out = new java.util.ArrayList<>();
        if (snap == null || snap.subs == null) {
            return out;
        }
        long now = serverNow();
        for (Boat b : snap.subs) {
            if (b.mine || !b.hasPose) {
                continue;
            }
            double dt = clamp((now - b.at) / 1000.0, 0, EXTRAPOLATE_MAX_S);
            out.add(new Remote(b.id, b.slot, b.label, new Norm(clamp(b.nx + b.vx * dt, 0, 1),
                    clamp(b.u + b.vy * dt, 0, 1), b.vx, b.vy, b.dir, b.z)));
        }
        return out;
    }

    /** local＝沒有伺服器快照（本機單機）；其餘是 free／me／other。 */
    String status() {
        return snap != null ? role : LOCAL;
    }

    Snap snapshot() {
        return snap;
    }

    void setViewers(int n) {
        viewers = Math.max(1, n);
        if (viewers >= 2) {
            lastSent = Long.MIN_VALUE / 2;
        }
    }

    long serverNow() {
        return clock.getAsLong() + offset;
    }

    /** 要開始駕駛（按方向鍵）：回傳是否允許。別人在開就擋下；沒同步時一律允許（本機駕駛）。 */
    boolean requestDrive(Norm pose) {
        if (snap == null) {
            return true;
        }
        if (snap.subs != null && clock.getAsLong() < fullUntil) {
            return false;
        }
        if (OTHER.equals(role) && snap.subs == null) {
            return false;
        }
        if (ME.equals(role)) {
            return true;
        }
        pendingUntil = clock.getAsLong() + CLAIM_PENDING_MS;
        setRole(ME);
        lastSent = clock.getAsLong();
        sender.send("claim", payload(pose, null));
        return true;
    }

    /** 每個畫面更新呼叫一次：我是駕駛才會送位置（節流）；hasInput 為此刻是否有按鍵。 */
    boolean frame(long nowMs, Norm pose, boolean moving, boolean hasInput) {
        if (snap == null || !ME.equals(role)) {
            return false;
        }
        long gap = viewers >= 2 ? POSE_INTERVAL_MS : POSE_INTERVAL_ALONE_MS;
        boolean want = hasInput || moving || lastMoving;
        lastMoving = moving || hasInput;
        if (!want || nowMs - lastSent < gap) {
            return false;
        }
        lastSent = nowMs;
        sender.send("pose", payload(pose, hasInput));
        return true;
    }

    /** 主動交還（停手一陣子、離開焦點、分頁隱藏）。 */
    boolean release() {
        if (snap == null || !ME.equals(role)) {
            return false;
        }
        pendingUntil = 0;
        setRole(FREE);
        sender.send("release", new JsonObject());
        return true;
    }

    /** 連線斷了或換伺服器：回到本機單機。 */
    void reset() {
        snap = null;
        pendingUntil = 0;
        haveOffset = false;
        offset = 0;
        lastMoving = false;
        viewers = 1;
        fullUntil = 0;
        setRole(LOCAL);
    }

    /**
     * 別人在開時，現在潛水艇該在哪（最後位置＋短暫外插）；不是 other 或還沒有位置回 null。
     */
    Norm sampleOther() {
        if (snap == null || snap.subs != null || !OTHER.equals(role) || !snap.hasPose) {
            return null;
        }
        double dt = clamp((serverNow() - snap.at) / 1000.0, 0, EXTRAPOLATE_MAX_S);
        return new Norm(clamp(snap.nx + snap.vx * dt, 0, 1), clamp(snap.u + snap.vy * dt, 0, 1),
                snap.vx, snap.vy, snap.dir, snap.z);
    }

    private static JsonObject payload(Norm n, Boolean input) {
        JsonObject o = new JsonObject();
        if (n != null) {
            o.addProperty("nx", n.nx);
            o.addProperty("u", n.u);
            o.addProperty("vx", n.vx);
            o.addProperty("vy", n.vy);
            o.addProperty("dir", n.dir);
            o.addProperty("z", n.z);
        }
        if (input != null) {
            o.addProperty("input", input);
        }
        return o;
    }
}
