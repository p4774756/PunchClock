package com.example.server.saves;

import com.example.server.AdminTestServer;
import com.example.server.web.HttpSecurity;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1661 雲端存檔 API：權限、帳號隔離、路徑防護、ZIP 驗證、大小上限、原子寫入、GET/PUT/LIST/DELETE。 */
public class CloudSaveRoutesTest {

    private static final String SECRET = "punchclock-dev-secret";
    private static final Gson GSON = new Gson();

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Javalin app;
    private HttpClient http;
    private String base;
    private Path root;
    private long now = 1_700_000_000_000L;

    @Before
    public void setUp() throws Exception {
        root = folder.newFolder("saves").toPath();
        CloudSaveStore store = new CloudSaveStore(root, 64 * 1024, 160 * 1024, 1000, 1000, () -> now);
        start(store);
    }

    private void start(CloudSaveStore store) {
        if (app != null) {
            app.stop();
        }
        AdminTestServer.IsolatedAuth auth = AdminTestServer.isolatedAuth();
        app = Javalin.create(c -> {
            c.showJavalinBanner = false;
            c.http.maxRequestSize = 64L * 1024 * 1024; // 與 ServerApp 相同
        });
        new HttpSecurity(auth.authService(), Map.of()).register(app);
        new CloudSaveRoutes(auth.authService(), store).register(app);
        app.start(0);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    static byte[] zip(String... nameAndContent) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            for (int i = 0; i < nameAndContent.length; i += 2) {
                z.putNextEntry(new ZipEntry(nameAndContent[i]));
                z.write(nameAndContent[i + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    static byte[] randomZip(int bytes) throws IOException {
        byte[] data = new byte[bytes];
        new Random(42).nextBytes(data);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            z.setLevel(0);
            z.putNextEntry(new ZipEntry("big.bin"));
            z.write(data);
            z.closeEntry();
        }
        return bos.toByteArray();
    }

    private HttpResponse<byte[]> send(String method, String path, byte[] body, String token, String account)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(10));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        if (account != null) {
            b.header(CloudSaveRoutes.ACCOUNT_HEADER, account);
        }
        if (body != null) {
            b.header("Content-Type", "application/zip");
            b.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> send(String method, String path, byte[] body) throws Exception {
        return send(method, path, body, SECRET, null);
    }

    private static JsonObject json(HttpResponse<byte[]> r) {
        return GSON.fromJson(new String(r.body(), StandardCharsets.UTF_8), JsonObject.class);
    }

    @Test
    public void rejectsMissingOrWrongToken() throws Exception {
        byte[] z = zip("doomsav0.dsg", "x");
        assertEquals(401, send("GET", "/api/cloud-saves", null, null, null).statusCode());
        assertEquals(401, send("GET", "/api/cloud-saves/doom-freedoom1", null, "wrong", null).statusCode());
        assertEquals(401, send("PUT", "/api/cloud-saves/doom-freedoom1", z, null, null).statusCode());
        assertEquals(401, send("DELETE", "/api/cloud-saves/doom-freedoom1", null, "nope", null).statusCode());
        try (Stream<Path> s = Files.list(root)) {
            assertEquals(0, s.count());
        }
    }

    @Test
    public void putGetListDeleteRoundTrip() throws Exception {
        byte[] z = zip("doomsav0.dsg", "save-zero", "default.cfg", "key_up 72");
        HttpResponse<byte[]> put = send("PUT", "/api/cloud-saves/doom-freedoom1", z);
        assertEquals(200, put.statusCode());
        JsonObject summary = json(put);
        assertEquals("doom-freedoom1", summary.get("slot").getAsString());
        assertEquals(z.length, summary.get("sizeBytes").getAsLong());
        assertEquals(now, summary.get("updatedAt").getAsLong());
        String sha = summary.get("sha256").getAsString();
        assertEquals(CloudSaveStore.sha256(z), sha);

        HttpResponse<byte[]> get = send("GET", "/api/cloud-saves/doom-freedoom1", null);
        assertEquals(200, get.statusCode());
        assertArrayEquals(z, get.body());
        assertTrue(get.headers().firstValue("Content-Type").orElse("").startsWith("application/zip"));
        assertEquals("\"" + sha + "\"", get.headers().firstValue("ETag").orElse(""));
        assertEquals(Long.toString(now), get.headers().firstValue("X-Save-Updated-At").orElse(""));

        HttpResponse<byte[]> list = send("GET", "/api/cloud-saves", null);
        assertEquals(200, list.statusCode());
        JsonArray slots = json(list).getAsJsonArray("slots");
        assertEquals(1, slots.size());
        assertEquals("doom-freedoom1", slots.get(0).getAsJsonObject().get("slot").getAsString());
        assertEquals(sha, slots.get(0).getAsJsonObject().get("sha256").getAsString());

        assertEquals(200, send("DELETE", "/api/cloud-saves/doom-freedoom1", null).statusCode());
        assertEquals(404, send("GET", "/api/cloud-saves/doom-freedoom1", null).statusCode());
        assertEquals(404, send("DELETE", "/api/cloud-saves/doom-freedoom1", null).statusCode());
        assertEquals(0, json(send("GET", "/api/cloud-saves", null)).getAsJsonArray("slots").size());
    }

    @Test
    public void accountsAreIsolated() throws Exception {
        assertEquals(200, send("PUT", "/api/cloud-saves/dos-pal", zip("SAVE.DAT", "alice"), SECRET, "alice")
                .statusCode());
        assertEquals(404, send("GET", "/api/cloud-saves/dos-pal", null, SECRET, "bob").statusCode());
        assertEquals(404, send("GET", "/api/cloud-saves/dos-pal", null).statusCode());
        assertEquals(0, json(send("GET", "/api/cloud-saves", null, SECRET, "bob")).getAsJsonArray("slots").size());
        assertEquals(404, send("DELETE", "/api/cloud-saves/dos-pal", null, SECRET, "bob").statusCode());
        assertEquals(200, send("GET", "/api/cloud-saves/dos-pal", null, SECRET, "alice").statusCode());
        assertEquals(400, send("GET", "/api/cloud-saves", null, SECRET, "../alice").statusCode());
        assertEquals(400, send("GET", "/api/cloud-saves", null, SECRET, "..").statusCode());
    }

    @Test
    public void rejectsBadSlotNames() throws Exception {
        byte[] z = zip("a", "b");
        for (String bad : new String[] {"..", ".", "a%2Fb", "..%2F..%2Fetc", "a%5Cb", "%2E%2E",
                "x".repeat(65), "bad%20name", "%E4%B8%AD"}) {
            int code = send("PUT", "/api/cloud-saves/" + bad, z).statusCode();
            assertTrue(bad + " → " + code, code == 400 || code == 404);
        }
        try (Stream<Path> s = Files.walk(root)) {
            assertEquals(1, s.count()); // 只剩根目錄
        }
        assertFalse(Files.exists(root.getParent().resolve("etc.zip")));
    }

    @Test
    public void rejectsInvalidOrUnsafeZip() throws Exception {
        assertEquals(400, send("PUT", "/api/cloud-saves/s1", "not a zip".getBytes(StandardCharsets.UTF_8))
                .statusCode());
        assertEquals(400, send("PUT", "/api/cloud-saves/s1", zip("../evil.txt", "x")).statusCode());
        assertEquals(400, send("PUT", "/api/cloud-saves/s1", zip("/abs.txt", "x")).statusCode());
        assertEquals(400, send("PUT", "/api/cloud-saves/s1", zip("C:\\win.txt", "x")).statusCode());
        assertEquals(400, send("PUT", "/api/cloud-saves/s1", zip("ok/..\\..\\evil", "x")).statusCode());
        assertEquals(400, send("PUT", "/api/cloud-saves/s1", zip()).statusCode());
        byte[] truncated = zip("a.txt", "hello world hello world");
        assertEquals(400, send("PUT", "/api/cloud-saves/s1",
                java.util.Arrays.copyOf(truncated, 20)).statusCode());
        assertEquals(404, send("GET", "/api/cloud-saves/s1", null).statusCode());
    }

    @Test
    public void enforcesSlotCapAndAccountQuota() throws Exception {
        assertEquals(413, send("PUT", "/api/cloud-saves/big", randomZip(70 * 1024)).statusCode());
        byte[] fifty = randomZip(50 * 1024);
        assertEquals(200, send("PUT", "/api/cloud-saves/a", fifty).statusCode());
        assertEquals(200, send("PUT", "/api/cloud-saves/b", fifty).statusCode());
        assertEquals(200, send("PUT", "/api/cloud-saves/c", fifty).statusCode());
        // 第四個超過 160 KB 總量
        HttpResponse<byte[]> over = send("PUT", "/api/cloud-saves/d", fifty);
        assertEquals(413, over.statusCode());
        // 覆蓋既有槽位不重複計算
        assertEquals(200, send("PUT", "/api/cloud-saves/c", fifty).statusCode());
        // 別的帳號有自己的額度
        assertEquals(200, send("PUT", "/api/cloud-saves/d", fifty, SECRET, "other").statusCode());
    }

    @Test
    public void largeAuthorizedUploadPassesUnauthenticatedBodyLimit() throws Exception {
        Path r2 = folder.newFolder("saves-big").toPath();
        start(new CloudSaveStore(r2, CloudSaveStore.DEFAULT_MAX_SLOT_BYTES, CloudSaveStore.DEFAULT_MAX_ACCOUNT_BYTES,
                100, 100, () -> now));
        byte[] big = randomZip(3 * 1024 * 1024);
        assertEquals(200, send("PUT", "/api/cloud-saves/dos-big", big).statusCode());
        assertEquals(413, send("PUT", "/api/cloud-saves/dos-huge", randomZip(6 * 1024 * 1024)).statusCode());
        int anon = send("PUT", "/api/cloud-saves/dos-anon", big, null, null).statusCode();
        assertTrue("anon → " + anon, anon == 401 || anon == 413);
    }

    @Test
    public void atomicWriteLeavesNoTempFilesAndReplaces() throws Exception {
        assertEquals(200, send("PUT", "/api/cloud-saves/doom-x", zip("doomsav0.dsg", "one")).statusCode());
        now += 5000;
        byte[] second = zip("doomsav0.dsg", "two", "doomsav1.dsg", "three");
        assertEquals(200, send("PUT", "/api/cloud-saves/doom-x", second).statusCode());
        Path dir = root.resolve(CloudSaveRoutes.DEFAULT_ACCOUNT);
        try (Stream<Path> s = Files.list(dir)) {
            assertEquals(java.util.List.of("doom-x.zip"),
                    s.map(p -> p.getFileName().toString()).sorted().collect(java.util.stream.Collectors.toList()));
        }
        assertArrayEquals(second, Files.readAllBytes(dir.resolve("doom-x.zip")));
        HttpResponse<byte[]> get = send("GET", "/api/cloud-saves/doom-x", null);
        assertEquals(Long.toString(now), get.headers().firstValue("X-Save-Updated-At").orElse(""));
    }

    @Test
    public void rateLimitsWrites() throws Exception {
        start(new CloudSaveStore(folder.newFolder("saves-rate").toPath(), 64 * 1024, 1024 * 1024, 3, 1000,
                () -> now));
        byte[] z = zip("a", "b");
        for (int i = 0; i < 3; i++) {
            assertEquals(200, send("PUT", "/api/cloud-saves/s", z).statusCode());
        }
        assertEquals(429, send("PUT", "/api/cloud-saves/s", z).statusCode());
        now += CloudSaveStore.WINDOW_MS;
        assertEquals(200, send("PUT", "/api/cloud-saves/s", z).statusCode());
    }

    @Test
    public void defaultDirectoryHonorsOverride() {
        String old = System.getProperty("punchclock.saves.dir");
        try {
            System.setProperty("punchclock.saves.dir", root.toString());
            assertEquals(root, CloudSaveStore.defaultDirectory());
        } finally {
            if (old == null) {
                System.clearProperty("punchclock.saves.dir");
            } else {
                System.setProperty("punchclock.saves.dir", old);
            }
        }
    }
}
