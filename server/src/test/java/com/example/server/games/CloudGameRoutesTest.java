package com.example.server.games;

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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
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
import static org.junit.Assert.fail;

/** #1665 私人雲端遊戲庫 API：權限、平台與代號白名單、串流上傳下載、格式驗證、zip-slip、容量上限、LIST/DELETE。 */
public class CloudGameRoutesTest {

    private static final String SECRET = "punchclock-dev-secret";
    private static final Gson GSON = new Gson();
    private static final long MAX_GAME = 256 * 1024;
    private static final long MAX_TOTAL = 600 * 1024;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Javalin app;
    private HttpClient http;
    private String base;
    private Path root;
    private long now = 1_700_000_000_000L;

    @Before
    public void setUp() throws Exception {
        root = folder.newFolder("cloud-games").toPath();
        start(new CloudGameStore(root, MAX_GAME, MAX_TOTAL, () -> now));
    }

    private void start(CloudGameStore store) {
        if (app != null) {
            app.stop();
        }
        AdminTestServer.IsolatedAuth auth = AdminTestServer.isolatedAuth();
        app = Javalin.create(c -> {
            c.showJavalinBanner = false;
            c.http.maxRequestSize = 64L * 1024 * 1024; // 與 ServerApp 相同
        });
        new HttpSecurity(auth.authService(), Map.of()).register(app);
        new CloudGameRoutes(auth.authService(), store).register(app);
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

    // ---- 測試資料 ----

    static byte[] zip(String... nameAndContent) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            for (int i = 0; i < nameAndContent.length; i += 2) {
                z.putNextEntry(new ZipEntry(nameAndContent[i]));
                z.write(nameAndContent[i + 1].getBytes(StandardCharsets.ISO_8859_1));
                z.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    static byte[] storedZip(String name, int bytes, long seed) throws IOException {
        byte[] data = new byte[bytes];
        new Random(seed).nextBytes(data);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            z.setLevel(0);
            z.putNextEntry(new ZipEntry(name));
            z.write(data);
            z.closeEntry();
        }
        return bos.toByteArray();
    }

    /** 最小的合法 GB ROM：32 KB、標頭含任天堂標誌；{@code cgb} 為 true 時標成 GBC。 */
    static byte[] rom(boolean cgb) {
        byte[] r = new byte[32 * 1024];
        System.arraycopy(CloudGameStore.NINTENDO_LOGO, 0, r, 0x104, CloudGameStore.NINTENDO_LOGO.length);
        byte[] title = "TESTROM".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(title, 0, r, 0x134, title.length);
        r[0x143] = (byte) (cgb ? 0x80 : 0x00);
        return r;
    }

    static String sha(byte[] b) throws Exception {
        byte[] h = MessageDigest.getInstance("SHA-256").digest(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : h) {
            sb.append(String.format("%02x", x));
        }
        return sb.toString();
    }

    private HttpResponse<byte[]> send(String method, String path, byte[] body, String token, Map<String, String> headers)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        if (headers != null) {
            headers.forEach(b::header);
        }
        if (body != null) {
            b.header("Content-Type", "application/octet-stream");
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

    private long fileCount() throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile).count();
        }
    }

    // ---- 測試 ----

    @Test
    public void rejectsMissingOrWrongToken() throws Exception {
        byte[] z = zip("GAME.EXE", "x");
        assertEquals(401, send("GET", "/api/cloud-games/dos", null, null, null).statusCode());
        assertEquals(401, send("GET", "/api/cloud-games/dos/pal", null, "wrong", null).statusCode());
        assertEquals(401, send("PUT", "/api/cloud-games/dos/pal", z, null, null).statusCode());
        assertEquals(401, send("DELETE", "/api/cloud-games/gb/pokemon", null, "nope", null).statusCode());
        assertEquals(401, send("GET", "/api/cloud-games/nes", null, null, null).statusCode());
        assertEquals(0, fileCount());
    }

    @Test
    public void dosZipRoundTripWithChineseName() throws Exception {
        byte[] z = zip("PAL/PAL.EXE", "MZ-pal", "PAL/SAVE.DAT", "s");
        String name = "仙劍奇俠傳 98 柔情版";
        HttpResponse<byte[]> put = send("PUT", "/api/cloud-games/dos/pal", z, SECRET,
                Map.of(CloudGameRoutes.NAME_HEADER, CloudGameRoutes.encode(name)));
        assertEquals(new String(put.body(), StandardCharsets.UTF_8), 200, put.statusCode());
        JsonObject s = json(put);
        assertEquals("pal", s.get("id").getAsString());
        assertEquals(name, s.get("name").getAsString());
        assertEquals("zip", s.get("ext").getAsString());
        assertEquals(z.length, s.get("sizeBytes").getAsLong());
        assertEquals(sha(z), s.get("sha256").getAsString());
        assertEquals(now, s.get("updatedAt").getAsLong());

        HttpResponse<byte[]> get = send("GET", "/api/cloud-games/dos/pal", null);
        assertEquals(200, get.statusCode());
        assertArrayEquals(z, get.body());
        assertTrue(get.headers().firstValue("Content-Type").orElse("").startsWith("application/zip"));
        assertEquals("\"" + sha(z) + "\"", get.headers().firstValue("ETag").orElse(""));
        assertEquals(Long.toString(z.length), get.headers().firstValue("Content-Length").orElse(""));
        assertEquals(name, URLDecoder.decode(get.headers().firstValue(CloudGameRoutes.NAME_HEADER).orElse(""),
                StandardCharsets.UTF_8));

        JsonObject list = json(send("GET", "/api/cloud-games/dos", null));
        JsonArray games = list.getAsJsonArray("games");
        assertEquals(1, games.size());
        assertEquals(name, games.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals(z.length, list.get("usedBytes").getAsLong());
        assertEquals(MAX_TOTAL, list.get("maxTotalBytes").getAsLong());
        assertEquals(MAX_GAME, list.get("maxGameBytes").getAsLong());
        // 平台互相隔離
        assertEquals(0, json(send("GET", "/api/cloud-games/gb", null)).getAsJsonArray("games").size());
        assertEquals(404, send("GET", "/api/cloud-games/gb/pal", null).statusCode());

        assertEquals(200, send("DELETE", "/api/cloud-games/dos/pal", null).statusCode());
        assertEquals(404, send("GET", "/api/cloud-games/dos/pal", null).statusCode());
        assertEquals(404, send("DELETE", "/api/cloud-games/dos/pal", null).statusCode());
        assertEquals(0, json(send("GET", "/api/cloud-games/dos", null)).getAsJsonArray("games").size());
        assertEquals(0, fileCount());
    }

    @Test
    public void nameFromQueryParam() throws Exception {
        byte[] z = zip("A.COM", "x");
        HttpResponse<byte[]> put = send("PUT", "/api/cloud-games/dos/a?name=%E9%87%91%E5%BA%B8", z);
        assertEquals(200, put.statusCode());
        assertEquals("金庸", json(put).get("name").getAsString());
    }

    @Test
    public void gbRawRomsAndZip() throws Exception {
        byte[] gb = rom(false);
        byte[] gbc = rom(true);
        HttpResponse<byte[]> a = send("PUT", "/api/cloud-games/gb/tetris", gb);
        assertEquals(200, a.statusCode());
        assertEquals("gb", json(a).get("ext").getAsString());
        HttpResponse<byte[]> b = send("PUT", "/api/cloud-games/gb/crystal", gbc);
        assertEquals("gbc", json(b).get("ext").getAsString());
        // 副檔名提示優先
        HttpResponse<byte[]> c = send("PUT", "/api/cloud-games/gb/dual", gb, SECRET,
                Map.of(CloudGameRoutes.EXT_HEADER, "gbc"));
        assertEquals("gbc", json(c).get("ext").getAsString());
        byte[] z = zip("roms/Link.gbc", new String(gbc, StandardCharsets.ISO_8859_1));
        HttpResponse<byte[]> d = send("PUT", "/api/cloud-games/gb/link", z);
        assertEquals(200, d.statusCode());
        assertEquals("zip", json(d).get("ext").getAsString());
        HttpResponse<byte[]> get = send("GET", "/api/cloud-games/gb/crystal", null);
        assertArrayEquals(gbc, get.body());
        assertTrue(get.headers().firstValue("Content-Type").orElse("").startsWith("application/octet-stream"));
        assertEquals(4, json(send("GET", "/api/cloud-games/gb", null)).getAsJsonArray("games").size());
    }

    @Test
    public void rejectsBadPlatformsAndIds() throws Exception {
        byte[] z = zip("A.EXE", "x");
        for (String p : new String[] {"nes", "snes", "DOS", "..", "gba"}) {
            int code = send("PUT", "/api/cloud-games/" + p + "/game", z).statusCode();
            assertTrue(p + " → " + code, code == 400 || code == 404);
            int list = send("GET", "/api/cloud-games/" + p, null).statusCode();
            assertTrue(p + " list → " + list, list == 400 || list == 404);
        }
        assertEquals(400, send("GET", "/api/cloud-games/nes", null).statusCode());
        for (String bad : new String[] {"..", ".", "a%2Fb", "..%2F..%2Fetc", "a%5Cb", "%2E%2E",
                "x".repeat(65), "bad%20name", "%E4%B8%AD"}) {
            int code = send("PUT", "/api/cloud-games/dos/" + bad, z).statusCode();
            assertTrue(bad + " → " + code, code == 400 || code == 404);
        }
        assertEquals(0, fileCount());
        assertFalse(Files.exists(root.getParent().resolve("etc.game")));
    }

    @Test
    public void rejectsInvalidFormatsAndZipSlip() throws Exception {
        // DOS 不是 ZIP
        assertEquals(400, send("PUT", "/api/cloud-games/dos/raw", "MZ not a zip".getBytes(StandardCharsets.US_ASCII))
                .statusCode());
        // 壞掉的 ZIP
        byte[] broken = zip("A.EXE", "x".repeat(200));
        byte[] cut = java.util.Arrays.copyOf(broken, 40);
        assertEquals(400, send("PUT", "/api/cloud-games/dos/broken", cut).statusCode());
        // zip-slip
        for (String evil : new String[] {"../evil.exe", "a/../../evil.exe", "/abs.exe", "C:/win.exe", "..\\x.exe"}) {
            assertEquals(evil, 400, send("PUT", "/api/cloud-games/dos/slip", zip(evil, "x")).statusCode());
            assertEquals(evil, 400, send("PUT", "/api/cloud-games/gb/slip", zip(evil, "x", "ok.gb",
                    new String(rom(false), StandardCharsets.ISO_8859_1))).statusCode());
        }
        // GB：不是 ROM、ZIP 裡沒有 ROM
        assertEquals(400, send("PUT", "/api/cloud-games/gb/junk", new byte[40_000]).statusCode());
        assertEquals(400, send("PUT", "/api/cloud-games/gb/tiny", new byte[10]).statusCode());
        assertEquals(400, send("PUT", "/api/cloud-games/gb/norom", zip("readme.txt", "hi")).statusCode());
        // 空的
        assertEquals(400, send("PUT", "/api/cloud-games/dos/empty", new byte[0]).statusCode());
        assertEquals(0, fileCount());
    }

    @Test
    public void enforcesSingleGameCap() throws Exception {
        byte[] big = storedZip("BIG.DAT", (int) MAX_GAME + 1024, 1);
        HttpResponse<byte[]> r = send("PUT", "/api/cloud-games/dos/big", big);
        assertEquals(413, r.statusCode());
        assertEquals(0, fileCount());
    }

    @Test
    public void enforcesTotalCapAcrossPlatforms() throws Exception {
        byte[] a = storedZip("A.DAT", 200 * 1024, 1);
        byte[] b = storedZip("B.DAT", 200 * 1024, 2);
        byte[] c = storedZip("C.gb", 230 * 1024, 3);
        assertEquals(200, send("PUT", "/api/cloud-games/dos/a", a).statusCode());
        assertEquals(200, send("PUT", "/api/cloud-games/dos/b", b).statusCode());
        HttpResponse<byte[]> over = send("PUT", "/api/cloud-games/gb/c", c);
        assertEquals(413, over.statusCode());
        assertTrue(json(over).get("message").getAsString().contains("總容量"));
        // 覆蓋同一款不算重複
        assertEquals(200, send("PUT", "/api/cloud-games/dos/b", b).statusCode());
        // 刪掉一款就有空間
        assertEquals(200, send("DELETE", "/api/cloud-games/dos/a", null).statusCode());
        assertEquals(200, send("PUT", "/api/cloud-games/gb/c", c).statusCode());
    }

    @Test
    public void storeStreamsWithoutDeclaredLengthAndStopsEarly() throws Exception {
        CloudGameStore store = new CloudGameStore(folder.newFolder("s2").toPath(), 64 * 1024, 1024 * 1024, () -> now);
        // 不帶長度的串流：超過上限時中止
        InputStream endless = new InputStream() {
            long served;

            @Override
            public int read() {
                served++;
                return served > 10_000_000 ? -1 : 'P';
            }

            @Override
            public int read(byte[] b, int off, int len) {
                if (served > 10_000_000) {
                    return -1;
                }
                java.util.Arrays.fill(b, off, off + len, (byte) 'P');
                served += len;
                return len;
            }
        };
        try {
            store.put("dos", "endless", null, null, endless, -1);
            fail("應該拒絕");
        } catch (CloudGameStore.Rejected r) {
            assertEquals(413, r.status);
        }
        byte[] z = zip("A.EXE", "x");
        CloudGameStore.Info info = store.put("dos", "ok", "  ", null, new ByteArrayInputStream(z), -1);
        assertEquals("ok", info.name);
        try (Stream<Path> s = Files.list(store.root().resolve("dos"))) {
            assertEquals(2, s.count()); // 遊戲檔與中繼資料，沒有殘留暫存檔
        }
    }

    @Test
    public void metadataRebuiltWhenMissing() throws Exception {
        byte[] z = zip("A.EXE", "x");
        assertEquals(200, send("PUT", "/api/cloud-games/dos/a", z).statusCode());
        Files.delete(root.resolve("dos").resolve("a" + CloudGameStore.META_SUFFIX));
        JsonArray games = json(send("GET", "/api/cloud-games/dos", null)).getAsJsonArray("games");
        assertEquals(sha(z), games.get(0).getAsJsonObject().get("sha256").getAsString());
    }

    @Test
    public void cleanNameStripsControlCharsAndLimitsLength() {
        assertEquals("ab", CloudGameStore.cleanName("a\u0000b\n", "id"));
        assertEquals("id", CloudGameStore.cleanName("   ", "id"));
        assertEquals(CloudGameStore.MAX_NAME_CHARS, CloudGameStore.cleanName("字".repeat(300), "id").length());
    }

    @Test
    public void bearerUploadsMayExceedUnauthenticatedBodyLimit() throws Exception {
        Path big = folder.newFolder("big").toPath();
        start(new CloudGameStore(big, 8L * 1024 * 1024, 16L * 1024 * 1024, () -> now));
        byte[] z = storedZip("GAME.DAT", 3 * 1024 * 1024, 9);
        assertTrue(z.length > HttpSecurity.UNAUTHENTICATED_MAX_BODY_BYTES);
        HttpResponse<byte[]> put = send("PUT", "/api/cloud-games/dos/big", z);
        assertEquals(new String(put.body(), StandardCharsets.UTF_8), 200, put.statusCode());
        HttpResponse<byte[]> get = send("GET", "/api/cloud-games/dos/big", null);
        assertArrayEquals(z, get.body());
        // 沒有密鑰的大 body 一樣在讀之前就被擋
        int anon = send("PUT", "/api/cloud-games/dos/big2", z, null, null).statusCode();
        assertTrue("anon → " + anon, anon == 401 || anon == 413);
        assertFalse(Files.exists(big.resolve("dos").resolve("big2" + CloudGameStore.DATA_SUFFIX)));
    }
}
