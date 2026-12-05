package com.example.plugin.aquarium;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.event.KeyEvent;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1405 潛水艇駕駛、#1407 餵食列。 */
public class AquariumSubTest {

    private static final String STATE_JSON = "{\"success\":true,\"now\":1,\"cap\":14,\"count\":2,"
            + "\"water\":{\"clarity\":40.0,\"clear\":false},\"creatures\":["
            + "{\"id\":\"c1\",\"species\":\"tetra\",\"stage\":\"adult\",\"age\":0.4,\"shiny\":false,\"visitor\":false,\"variantSeed\":7},"
            + "{\"id\":\"c2\",\"species\":\"turtle\",\"stage\":\"adult\",\"age\":0.4,\"shiny\":false,\"visitor\":false,\"variantSeed\":1}"
            + "],\"species\":[]}";

    private HttpServer server;

    @After
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static String snap(String role, long seq, boolean hasPose, double nx, double u) {
        return "{\"role\":\"" + role + "\",\"seq\":" + seq + ",\"hasPose\":" + hasPose + ",\"nx\":" + nx + ",\"u\":" + u
                + ",\"vx\":0,\"vy\":0,\"dir\":1,\"at\":" + System.currentTimeMillis() + ",\"releasedAt\":0,\"now\":"
                + System.currentTimeMillis() + ",\"idleMs\":25000}";
    }

    // ---------------------------------------------------------------- 同步狀態機（對應網頁 pixel-aquarium-subsync）

    private static final class Rig {
        final AtomicLong clock = new AtomicLong(1_000_000);
        final List<String> sent = new ArrayList<>();
        final List<JsonObject> payloads = new ArrayList<>();
        final List<String> roles = new ArrayList<>();
        final AquariumSubSync sync = new AquariumSubSync(clock::get, (a, p) -> {
            sent.add(a);
            payloads.add(p);
        }, (n, p) -> roles.add(p + ">" + n));
    }

    private static AquariumSubSync.Norm pose() {
        return AquariumSubSync.toNorm(80, 60, 10, 0, 1, 320, 6, 157);
    }

    @Test
    public void withoutSnapshotDrivingIsLocalAndSendsNothing() {
        Rig r = new Rig();
        assertEquals(AquariumSubSync.LOCAL, r.sync.status());
        assertTrue(r.sync.requestDrive(pose()));
        assertFalse(r.sync.frame(r.clock.get(), pose(), true, true));
        assertFalse(r.sync.release());
        assertTrue(r.sent.isEmpty());
    }

    @Test
    public void claimPosesAndReleaseFollowTheWebProtocol() {
        Rig r = new Rig();
        assertTrue(r.sync.applySnapshot(AquariumSubSync.parse(snap("free", 5, false, 0, 0))));
        assertEquals(AquariumSubSync.FREE, r.sync.status());
        assertTrue(r.sync.requestDrive(pose()));
        assertEquals(AquariumSubSync.ME, r.sync.status());
        assertEquals("claim", r.sent.get(0));
        JsonObject claim = r.payloads.get(0);
        assertTrue(claim.has("nx") && claim.has("u") && claim.has("dir"));
        assertFalse("claim 不帶 input", claim.has("input"));

        // 伺服器在確認前先說「沒人開」不能把我踢掉（樂觀領取等 3 秒）
        assertTrue(r.sync.applySnapshot(AquariumSubSync.parse(snap("free", 6, true, 0.2, 0.3))));
        assertEquals(AquariumSubSync.ME, r.sync.status());

        // 位置節流：只有自己時 1 秒一次；有人同缸 125ms
        r.clock.addAndGet(1100);
        assertTrue(r.sync.frame(r.clock.get(), pose(), true, true));
        assertEquals("pose", r.sent.get(1));
        assertTrue(r.payloads.get(1).get("input").getAsBoolean());
        assertFalse(r.sync.frame(r.clock.get() + 50, pose(), true, true));
        r.sync.setViewers(2);
        assertTrue(r.sync.frame(r.clock.get() + 60, pose(), true, true));
        assertFalse(r.sync.frame(r.clock.get() + 120, pose(), true, true));
        assertTrue(r.sync.frame(r.clock.get() + 200, pose(), true, true));

        assertTrue(r.sync.release());
        assertEquals("release", r.sent.get(r.sent.size() - 1));
        assertEquals(AquariumSubSync.FREE, r.sync.status());
        assertFalse("交還後不能再送位置", r.sync.frame(r.clock.get() + 900, pose(), true, true));
    }

    @Test
    public void someoneElseDrivingBlocksAndConflictClearsThePendingClaim() {
        Rig r = new Rig();
        r.sync.applySnapshot(AquariumSubSync.parse(snap("other", 3, true, 0.5, 0.5)));
        assertEquals(AquariumSubSync.OTHER, r.sync.status());
        assertFalse(r.sync.requestDrive(pose()));
        assertTrue(r.sent.isEmpty());
        AquariumSubSync.Norm seen = r.sync.sampleOther();
        assertNotNull(seen);
        assertEquals(0.5, seen.nx, 1e-6);

        Rig q = new Rig();
        q.sync.applySnapshot(AquariumSubSync.parse(snap("free", 1, false, 0, 0)));
        assertTrue(q.sync.requestDrive(pose()));
        JsonObject body = new com.google.gson.JsonParser().parse("{\"success\":false,\"sub\":"
                + snap("other", 2, true, 0.7, 0.4) + "}").getAsJsonObject();
        q.sync.handleResponse(409, body);
        assertEquals(AquariumSubSync.OTHER, q.sync.status());
        assertNull("不是 other 就沒有位置可取樣", new Rig().sync.sampleOther());
    }

    @Test
    public void olderSnapshotsAndBadJsonAreIgnoredAndResetGoesBackToLocal() {
        Rig r = new Rig();
        assertTrue(r.sync.applySnapshot(AquariumSubSync.parse(snap("other", 9, true, 0.1, 0.1))));
        assertFalse(r.sync.applySnapshot(AquariumSubSync.parse(snap("free", 8, false, 0, 0))));
        assertEquals(AquariumSubSync.OTHER, r.sync.status());
        assertNull(AquariumSubSync.parse("not json"));
        assertNull(AquariumSubSync.parse("{\"role\":\"admin\",\"seq\":1}"));
        assertNull(AquariumSubSync.parse("{\"role\":\"free\"}"));
        r.sync.reset();
        assertEquals(AquariumSubSync.LOCAL, r.sync.status());
    }

    // ---------------------------------------------------------------- 潛水艇物理

    @Test
    public void drivingAcceleratesGlidesToAStopAndNeverLeavesTheTank() {
        AquariumSim sim = new AquariumSim(1);
        sim.sub().step(0.05, 0, sim.width(), AquariumBackdrop.SURFACE, sim.floor(), sim.subInput(), null);
        sim.setSubMode(AquariumSubmarine.Mode.DRIVE, null);
        double x0 = sim.sub().x;
        sim.subInput().right = true;
        for (int i = 0; i < 20; i++) {
            sim.step(0.05);
        }
        assertTrue("按右鍵要往右開", sim.sub().x > x0 + 10);
        assertEquals(1, sim.sub().dir);
        assertTrue(sim.sub().speed() <= AquariumSubmarine.MAX_SPEED + 1e-6);
        sim.subInput().clear();
        for (int i = 0; i < 80; i++) {
            sim.step(0.05);
        }
        assertTrue("放開後帶水阻滑行停下來", sim.sub().speed() < 1.5);
        // 一路往左上開到底，不能出界
        sim.subInput().left = true;
        sim.subInput().up = true;
        for (int i = 0; i < 400; i++) {
            sim.step(0.05);
        }
        assertTrue(sim.sub().x >= AquariumSubmarine.W / 2);
        assertTrue(sim.sub().y >= AquariumBackdrop.SURFACE + AquariumSubmarine.H / 2);
        sim.subInput().clear();
        sim.subInput().right = true;
        sim.subInput().down = true;
        for (int i = 0; i < 800; i++) {
            sim.step(0.05);
        }
        assertTrue(sim.sub().x <= sim.width() - AquariumSubmarine.W / 2);
        assertTrue(sim.sub().y <= sim.floor() - AquariumSubmarine.H / 2);
    }

    @Test
    public void afterDrivingTheSubmarineSwimsBackOntoItsOwnPath() {
        AquariumSim sim = new AquariumSim(2);
        sim.step(0.05);
        sim.setSubMode(AquariumSubmarine.Mode.DRIVE, null);
        sim.subInput().right = true;
        sim.subInput().down = true;
        for (int i = 0; i < 60; i++) {
            sim.step(0.05);
        }
        sim.subInput().clear();
        sim.setSubMode(AquariumSubmarine.Mode.CRUISE, null);
        assertFalse(sim.sub().cruising());
        for (int i = 0; i < 1200 && !sim.sub().cruising(); i++) {
            sim.step(0.05);
        }
        assertTrue("應該回到自己游的軌跡上", sim.sub().cruising());
    }

    @Test
    public void followingTheOtherDriverConvergesOnTheirPosition() {
        AquariumSim sim = new AquariumSim(3);
        sim.step(0.05);
        AquariumSubSync.Norm target = new AquariumSubSync.Norm(0.7, 0.5, 0, 0, -1);
        sim.setSubMode(AquariumSubmarine.Mode.FOLLOW, target);
        for (int i = 0; i < 40; i++) {
            sim.step(0.05);
        }
        assertEquals(0.7 * sim.width(), sim.sub().x, 1.0);
        double range = sim.floor() - AquariumBackdrop.SURFACE;
        assertEquals(AquariumBackdrop.SURFACE + 0.5 * range, sim.sub().y, 1.0);
        assertEquals(-1, sim.sub().dir);
    }

    @Test
    public void resizeCarriesTheSubmarineAlong() {
        AquariumSim sim = new AquariumSim(4);
        sim.step(0.05);
        double ratio = sim.sub().x / sim.width();
        sim.resize(640, 360);
        assertEquals(ratio, sim.sub().x / sim.width(), 0.02);
    }

    // ---------------------------------------------------------------- 餵食（#1407）

    @Test
    public void algaeTabletsOnlyFeedTurtlesShrimpAndCrabs() {
        List<AquariumState.Creature> only = new ArrayList<>();
        only.add(new AquariumState.Creature("a", "tetra", "adult", 0.3, false, false, 0));
        AquariumSim fish = new AquariumSim(3);
        fish.sync(new AquariumState(only, true, 14));
        fish.dropFood(80, 20, AquariumSim.ALGAE);
        for (int i = 0; i < 300; i++) {
            fish.step(0.1);
        }
        assertEquals("魚不吃海藻錠", 0, fish.eaten());

        for (String type : new String[] {AquariumSim.FLAKE, AquariumSim.SHRIMP}) {
            AquariumSim sim = new AquariumSim(3);
            sim.sync(new AquariumState(only, true, 14));
            sim.dropFood(80, 20, type);
            for (int i = 0; i < 600 && sim.eaten() == 0; i++) {
                sim.step(0.1);
            }
            assertEquals(type + " 魚都吃", 1, sim.eaten());
        }

        List<AquariumState.Creature> turtle = new ArrayList<>();
        turtle.add(new AquariumState.Creature("t", "turtle", "adult", 0.3, false, false, 0));
        AquariumSim sim = new AquariumSim(5);
        sim.sync(new AquariumState(turtle, true, 14));
        sim.dropFood(80, 20, AquariumSim.ALGAE);
        for (int i = 0; i < 1200 && sim.eaten() == 0; i++) {
            sim.step(0.1);
        }
        assertEquals("海龜吃海藻錠", 1, sim.eaten());
    }

    @Test
    public void foodButtonsDropTypedPelletsOfflineWithACooldown() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> {
                throw new AssertionError("離線餵食不應該去讀伺服器網址");
            });
            AtomicLong clock = new AtomicLong(5_000);
            p.setClockForTests(clock::get);
            p.feed(AquariumSim.SHRIMP);
            int first = p.simForTests().food().size();
            assertTrue(first >= 3);
            for (AquariumSim.Food f : p.simForTests().food()) {
                assertEquals(AquariumSim.SHRIMP, f.type);
                assertTrue("從水面附近落下", f.y < 20);
            }
            p.feed(AquariumSim.ALGAE);
            assertEquals("冷卻時間內不重複餵", first, p.simForTests().food().size());
            clock.addAndGet(AquariumPanel.FEED_COOLDOWN_MS + 1);
            p.feed(AquariumSim.ALGAE);
            assertTrue(p.simForTests().food().size() > first);
            p.dispose();
        });
    }

    @Test
    public void pluginFillsTheTabHeightSoTheFoodBarSticksToTheBottom() {
        assertTrue(new PixelAquariumPlugin().fillsHeight());
    }

    @Test
    public void thereAreThreeFoodButtonsMatchingTheWebFoods() {
        assertEquals(3, AquariumPanel.FOODS.length);
        assertEquals("flake", AquariumPanel.FOODS[0][0]);
        assertEquals("shrimp", AquariumPanel.FOODS[1][0]);
        assertEquals("algae", AquariumPanel.FOODS[2][0]);
        assertTrue(AquariumApi.class != null);
        for (String[] f : AquariumPanel.FOODS) {
            for (String banned : new String[] {"打卡", "出勤", "上班", "簽到"}) {
                assertFalse(f[1] + f[2], (f[1] + f[2]).contains(banned));
            }
        }
    }

    // ---------------------------------------------------------------- 面板：按鍵與焦點

    @Test
    public void keysDriveOnlyWhileFocusedAndFocusLossHandsTheSubBack() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            AtomicLong clock = new AtomicLong(10_000);
            p.setClockForTests(clock::get);
            AquariumSim sim = p.simForTests();
            p.advance(0.05);
            assertFalse(p.isDrivingForTests());

            p.handleKeyForTests(KeyEvent.VK_D, true);
            p.advance(0.1);
            assertTrue("按了駕駛鍵（本機）就開始駕駛", p.isDrivingForTests());
            assertEquals(AquariumPanel.NOTE_DRIVE, p.noteTextForTests());
            double x1 = sim.sub().x;
            for (int i = 0; i < 10; i++) {
                p.advance(0.05);
            }
            assertTrue(sim.sub().x > x1);

            p.focusLostForTests();
            assertFalse("焦點離開要交還", p.isDrivingForTests());
            assertFalse("焦點離開要放掉按鍵", sim.subInput().active());
            p.advance(0.05);
            assertEquals(AquariumSubmarine.Mode.CRUISE, sim.sub().mode);
            p.dispose();
        });
    }

    @Test
    public void idleDriverHandsTheSubmarineBackAfterTwentySeconds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            AtomicLong clock = new AtomicLong(10_000);
            p.setClockForTests(clock::get);
            p.handleKeyForTests(KeyEvent.VK_UP, true);
            p.advance(0.05);
            p.handleKeyForTests(KeyEvent.VK_UP, false);
            assertTrue(p.isDrivingForTests());
            clock.addAndGet(AquariumPanel.DRIVE_IDLE_MS - 1_000);
            p.advance(0.05);
            assertTrue("還沒到時間，還在駕駛", p.isDrivingForTests());
            clock.addAndGet(1_500);
            p.advance(0.05);
            assertFalse("停手超過 20 秒要交還", p.isDrivingForTests());
            p.dispose();
        });
    }

    @Test
    public void nonDrivingKeysAreIgnored() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            p.handleKeyForTests(KeyEvent.VK_ENTER, true);
            p.handleKeyForTests(KeyEvent.VK_TAB, true);
            p.handleKeyForTests(KeyEvent.VK_SPACE, true);
            p.advance(0.05);
            assertFalse(p.isDrivingForTests());
            p.dispose();
        });
    }

    @Test
    public void canvasIsNotFocusableUntilClicked() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            assertFalse("平常不能被 Tab／焦點管理器搬過來", p.viewForTests().isFocusable());
            java.awt.event.MouseEvent press = new java.awt.event.MouseEvent(p.viewForTests(),
                    java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 10, 10, 1, false,
                    java.awt.event.MouseEvent.BUTTON1);
            for (java.awt.event.MouseListener l : p.viewForTests().getMouseListeners()) {
                l.mousePressed(press);
            }
            assertTrue("點擊後才開放聚焦", p.viewForTests().isFocusable());
            p.focusLostForTests();
            assertFalse(p.viewForTests().isFocusable());
            p.dispose();
        });
    }

    // ---------------------------------------------------------------- 面板＋伺服器（SSE／claim／pose／release／餵食）

    private final List<String> subPosts = new CopyOnWriteArrayList<>();
    private final List<String> eventPosts = new CopyOnWriteArrayList<>();

    private String startSyncServer(String streamRole, String subReplyRole) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        AtomicReference<String> unused = new AtomicReference<>();
        server.createContext("/api/aquarium/state", ex -> {
            byte[] b = STATE_JSON.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.createContext("/api/aquarium/events", ex -> {
            eventPosts.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        server.createContext("/api/aquarium/sub", ex -> {
            subPosts.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] b = ("{\"success\":true,\"sub\":" + snap(subReplyRole, 100 + subPosts.size(), true, 0.3, 0.3) + "}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.createContext("/api/aquarium/stream", ex -> {
            ex.getResponseHeaders().add("Content-Type", "text/event-stream");
            ex.sendResponseHeaders(200, 0);
            OutputStream out = ex.getResponseBody();
            String data = "event: sub\ndata: " + snap(streamRole, 10, "other".equals(streamRole), 0.8, 0.5) + "\n\n"
                    + ": keepalive\n\nevent: viewers\ndata: {\"count\":2}\n\n";
            out.write(data.getBytes(StandardCharsets.UTF_8));
            out.flush();
            try {
                Thread.sleep(30_000);
            } catch (InterruptedException ignored) {
                // 測試結束
            }
            ex.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void waitFor(java.util.concurrent.Callable<Boolean> cond, String what) throws Exception {
        long end = System.currentTimeMillis() + 6_000;
        while (!cond.call()) {
            if (System.currentTimeMillis() > end) {
                throw new AssertionError("逾時：" + what);
            }
            Thread.sleep(40);
        }
    }

    private static <T> T onEdt(java.util.concurrent.Callable<T> c) throws Exception {
        java.util.concurrent.atomic.AtomicReference<T> out = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<Exception> err = new java.util.concurrent.atomic.AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                out.set(c.call());
            } catch (Exception e) {
                err.set(e);
            }
        });
        if (err.get() != null) {
            throw err.get();
        }
        return out.get();
    }

    @Test
    public void liveDrivingClaimsPosesAndReleasesOnTheSharedSubmarine() throws Exception {
        String url = startSyncServer("free", "me");
        AquariumPanel[] holder = new AquariumPanel[1];
        onEdt(() -> {
            holder[0] = new AquariumPanel(() -> url);
            holder[0].pollNowForTests();
            return null;
        });
        AquariumPanel p = holder[0];
        waitFor(() -> onEdt(() -> p.subSyncForTests().hasSnapshot()), "SSE 快照");
        waitFor(() -> onEdt(() -> p.statusTextForTests().contains("共養缸")), "共養缸狀態");
        assertEquals(AquariumPanel.NOTE_SYNCED, onEdt(p::noteTextForTests));

        onEdt(() -> {
            p.handleKeyForTests(KeyEvent.VK_RIGHT, true);
            p.advance(0.05);
            return null;
        });
        assertTrue(onEdt(p::isDrivingForTests));
        waitFor(() -> subPosts.size() >= 1, "claim");
        assertTrue(subPosts.get(0), subPosts.get(0).contains("\"action\":\"claim\""));
        assertTrue(subPosts.get(0), subPosts.get(0).contains("\"clientId\":\"sys-"));
        // 持續按著：1 秒內（有人同缸 8Hz）會送出 pose，且帶 input=true
        for (int i = 0; i < 12; i++) {
            Thread.sleep(60);
            onEdt(() -> {
                p.advance(0.06);
                return null;
            });
        }
        waitFor(() -> subPosts.stream().anyMatch(b -> b.contains("\"action\":\"pose\"") && b.contains("\"input\":true")),
                "pose");
        onEdt(() -> {
            p.focusLostForTests();
            return null;
        });
        waitFor(() -> subPosts.stream().anyMatch(b -> b.contains("\"action\":\"release\"")), "release");
        onEdt(() -> {
            p.dispose();
            return null;
        });
    }

    @Test
    public void whenSomeoneElseDrivesTheSubFollowsThemAndKeysAreBlocked() throws Exception {
        String url = startSyncServer("other", "other");
        AquariumPanel[] holder = new AquariumPanel[1];
        onEdt(() -> {
            holder[0] = new AquariumPanel(() -> url);
            holder[0].pollNowForTests();
            return null;
        });
        AquariumPanel p = holder[0];
        waitFor(() -> onEdt(() -> AquariumSubSync.OTHER.equals(p.subSyncForTests().status())), "別人在開");
        onEdt(() -> {
            for (int i = 0; i < 30; i++) {
                p.advance(0.05);
            }
            return null;
        });
        assertEquals(AquariumPanel.NOTE_OTHER, onEdt(p::noteTextForTests));
        AquariumSim sim = p.simForTests();
        assertEquals(0.8 * sim.width(), sim.sub().x, 2.0);
        onEdt(() -> {
            p.handleKeyForTests(KeyEvent.VK_LEFT, true);
            p.advance(0.05);
            return null;
        });
        assertFalse("別人在開時只能看", onEdt(p::isDrivingForTests));
        Thread.sleep(300);
        assertTrue("被擋下就不該送出任何駕駛動作", subPosts.isEmpty());
        onEdt(() -> {
            p.dispose();
            return null;
        });
    }

    @Test
    public void liveFoodButtonPostsTheFoodTypeToTheSharedTank() throws Exception {
        String url = startSyncServer("free", "me");
        AquariumPanel[] holder = new AquariumPanel[1];
        onEdt(() -> {
            holder[0] = new AquariumPanel(() -> url);
            holder[0].pollNowForTests();
            return null;
        });
        AquariumPanel p = holder[0];
        waitFor(() -> onEdt(() -> p.statusTextForTests().contains("共養缸")), "共養缸狀態");
        onEdt(() -> {
            p.feed(AquariumSim.ALGAE);
            return null;
        });
        waitFor(() -> eventPosts.size() >= 1, "餵食事件");
        String body = eventPosts.get(0);
        assertTrue(body, body.contains("\"type\":\"feed\""));
        assertTrue(body, body.contains("\"foodType\":\"algae\""));
        onEdt(() -> {
            p.dispose();
            return null;
        });
    }
}
