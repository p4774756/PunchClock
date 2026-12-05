package com.example.service;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * 首頁插圖本機圖庫（#1368）。主程式不帶插圖；使用者在「設定 → 首頁插圖」勾選後，
 * 從伺服器 {@code /api/syshelper/illustrations} 下載、核對 sha256，存在
 * {@code ~/.punchclock/home-illustrations/}。
 *
 * <ul>
 *   <li>{@code <id>.jpg}：已下載的插圖；{@code index.json}：已下載清單（順序、名稱、sha256）</li>
 *   <li>{@code manifest.json}：上次抓到的伺服器清單，離線時圖庫照樣列得出來</li>
 *   <li>{@code thumbs/<id>-<sha 前 12 碼>.jpg}：縮圖快取</li>
 *   <li>{@code pending.json}：升級時預先勾選、等連線時在背景安靜下載的 id</li>
 * </ul>
 * 不會自己下載任何東西：只有使用者勾選，或舊版升級的一次性轉移（{@link #migrateFromBuiltIn}）。
 */
public final class HomeIllustrationLibrary {

    public static final String MANIFEST_PATH = "/api/syshelper/illustrations";
    /** 沒有啟用雲端連線時，插圖從正式站下載。 */
    public static final String OFFICIAL_SERVER = "https://ping-pong-server-jbot.onrender.com";
    private static final Pattern SAFE_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,40}");
    private static final long MAX_IMAGE_BYTES = 8L * 1024 * 1024;
    /** 原本內建、升級時要幫舊使用者預先勾選的插圖。 */
    public static final List<String> FORMER_BUILT_IN_IDS = List.of("h", "r2-2", "r2-4", "r4-4");

    /** 伺服器清單的一筆。 */
    public static final class Entry {
        public String id;
        public String title;
        public String url;
        public long size;
        public String sha256;
        public String thumbUrl;
        public long thumbSize;
        public String thumbSha256;

        public Entry() {
        }

        Entry(String id, String title, String sha256) {
            this.id = id;
            this.title = title;
            this.sha256 = sha256;
        }
    }

    /** 下載介面，測試可替換。 */
    public interface Fetcher {
        byte[] get(URI uri, long maxBytes) throws IOException, InterruptedException;
    }

    private final Path dir;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public HomeIllustrationLibrary(Path dir) {
        this.dir = dir;
    }

    public static Path defaultDir() {
        return Path.of(System.getProperty("user.home", "."), ".punchclock", "home-illustrations");
    }

    public Path dir() {
        return dir;
    }

    public Path imageFile(String id) {
        return dir.resolve(id + ".jpg");
    }

    // ------------------------------------------------------------ 已下載

    /** 已下載的插圖（依下載清單順序；檔案不見的略過）。 */
    public synchronized List<Entry> downloaded() {
        List<Entry> out = new ArrayList<>();
        for (Entry e : readList("index.json")) {
            if (e != null && e.id != null && SAFE_ID.matcher(e.id).matches() && Files.isRegularFile(imageFile(e.id))) {
                out.add(e);
            }
        }
        return out;
    }

    public synchronized boolean isDownloaded(String id) {
        for (Entry e : downloaded()) {
            if (e.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** 刪掉本機的一張（只動這個資料夾裡的檔案）。 */
    public synchronized void delete(String id) throws IOException {
        if (id == null || !SAFE_ID.matcher(id).matches()) {
            return;
        }
        List<Entry> list = new ArrayList<>(readList("index.json"));
        list.removeIf(e -> e == null || id.equals(e.id));
        writeList("index.json", list);
        Files.deleteIfExists(imageFile(id));
        Set<String> pending = pending();
        if (pending.remove(id)) {
            writePending(pending);
        }
    }

    // ------------------------------------------------------------ 伺服器清單

    public static String manifestUrl(String serverBase) {
        String base = serverBase == null ? "" : serverBase.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + MANIFEST_PATH;
    }

    /** 抓伺服器清單並存一份在本機；失敗丟例外，呼叫端改用 {@link #cachedManifest()}。 */
    public List<Entry> fetchManifest(String serverBase, Fetcher fetcher) throws IOException, InterruptedException {
        byte[] raw = fetcher.get(URI.create(manifestUrl(serverBase)), 512 * 1024);
        List<Entry> entries = parseManifest(new String(raw, StandardCharsets.UTF_8), serverBase);
        synchronized (this) {
            writeList("manifest.json", entries);
        }
        return entries;
    }

    public synchronized List<Entry> cachedManifest() {
        return readList("manifest.json");
    }

    static List<Entry> parseManifest(String json, String serverBase) {
        List<Entry> out = new ArrayList<>();
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonArray list = root.has("illustrations") ? root.getAsJsonArray("illustrations") : new JsonArray();
        for (JsonElement el : list) {
            JsonObject o = el.getAsJsonObject();
            Entry e = new Entry();
            e.id = str(o, "id");
            if (!SAFE_ID.matcher(e.id).matches()) {
                continue;
            }
            e.title = str(o, "title").isEmpty() ? e.id : str(o, "title");
            e.url = absolute(serverBase, str(o, "url"));
            e.size = o.has("size") ? o.get("size").getAsLong() : -1;
            e.sha256 = str(o, "sha256").toLowerCase(Locale.ROOT);
            e.thumbUrl = absolute(serverBase, str(o, "thumbUrl"));
            e.thumbSize = o.has("thumbSize") ? o.get("thumbSize").getAsLong() : -1;
            e.thumbSha256 = str(o, "thumbSha256").toLowerCase(Locale.ROOT);
            out.add(e);
        }
        return out;
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString().trim() : "";
    }

    static String absolute(String serverBase, String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        if (path.startsWith("http://") || path.startsWith("https://")) {
            return path;
        }
        String base = serverBase == null ? "" : serverBase.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + (path.startsWith("/") ? path : "/" + path);
    }

    // ------------------------------------------------------------ 下載

    /** 縮圖（有快取就用快取，否則下載並核對）。 */
    public byte[] thumbnail(Entry entry, Fetcher fetcher) throws IOException, InterruptedException {
        String tag = entry.thumbSha256 == null || entry.thumbSha256.length() < 12 ? "x" : entry.thumbSha256.substring(0, 12);
        Path cached = dir.resolve("thumbs").resolve(entry.id + "-" + tag + ".jpg");
        if (Files.isRegularFile(cached)) {
            return Files.readAllBytes(cached);
        }
        if (fetcher == null || entry.thumbUrl == null || entry.thumbUrl.isEmpty()) {
            return null;
        }
        byte[] data = fetcher.get(URI.create(entry.thumbUrl), 1024 * 1024);
        if (!entry.thumbSha256.isEmpty() && !entry.thumbSha256.equals(sha256(data))) {
            throw new IOException("縮圖校驗失敗");
        }
        writeAtomic(cached, data);
        return data;
    }

    /** 下載一張完整插圖，核對大小與 sha256 後才放進圖庫。 */
    public void download(Entry entry, Fetcher fetcher) throws IOException, InterruptedException {
        if (entry == null || entry.id == null || !SAFE_ID.matcher(entry.id).matches()) {
            throw new IOException("插圖 id 不正確");
        }
        byte[] data = fetcher.get(URI.create(entry.url), MAX_IMAGE_BYTES);
        if (entry.size >= 0 && data.length != entry.size) {
            throw new IOException("檔案大小不符");
        }
        if (entry.sha256 == null || entry.sha256.isEmpty() || !entry.sha256.equals(sha256(data))) {
            throw new IOException("檔案校驗失敗");
        }
        synchronized (this) {
            writeAtomic(imageFile(entry.id), data);
            List<Entry> list = new ArrayList<>(readList("index.json"));
            list.removeIf(e -> e == null || entry.id.equals(e.id));
            list.add(new Entry(entry.id, entry.title, entry.sha256));
            writeList("index.json", list);
            Set<String> pending = pending();
            if (pending.remove(entry.id)) {
                writePending(pending);
            }
        }
    }

    // ------------------------------------------------------------ 舊版升級

    /**
     * 舊版升級的一次性轉移：以前四張插圖內建在主程式裡，升級後主程式不帶圖。
     * 舊使用者（已經有設定檔）把那四張標成「要下載」，等能連到伺服器時在背景安靜下載；
     * 新安裝的使用者什麼都不勾，首頁是乾淨的純色背景。只做一次。
     *
     * @return 這次有沒有標記
     */
    public synchronized boolean migrateFromBuiltIn(boolean existingUser) {
        Path marker = dir.resolve(".migrated-1368");
        if (Files.exists(marker)) {
            return false;
        }
        try {
            Files.createDirectories(dir);
            if (existingUser) {
                Set<String> pending = pending();
                pending.addAll(FORMER_BUILT_IN_IDS);
                writePending(pending);
            }
            Files.writeString(marker, existingUser ? "existing" : "fresh");
            return existingUser;
        } catch (IOException e) {
            return false;
        }
    }

    public synchronized Set<String> pending() {
        Path file = dir.resolve("pending.json");
        Set<String> out = new LinkedHashSet<>();
        if (Files.isRegularFile(file)) {
            try {
                List<String> ids = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<List<String>>() { }.getType());
                if (ids != null) {
                    out.addAll(ids);
                }
            } catch (IOException | RuntimeException ignored) {
                // 壞掉就當沒有
            }
        }
        return out;
    }

    private void writePending(Set<String> ids) throws IOException {
        Path file = dir.resolve("pending.json");
        if (ids.isEmpty()) {
            Files.deleteIfExists(file);
            return;
        }
        writeAtomic(file, gson.toJson(new ArrayList<>(ids)).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 背景下載預先勾選的插圖（只在 {@link #pending()} 有東西時連線）。失敗只記日誌，下次啟動再試；
     * 伺服器上已經沒有的 id 直接放棄。
     *
     * @return 這次下載成功的張數
     */
    public int downloadPending(String serverBase, Fetcher fetcher, Consumer<String> log) {
        Set<String> pending = pending();
        if (pending.isEmpty()) {
            return 0;
        }
        List<Entry> manifest;
        try {
            manifest = fetchManifest(serverBase, fetcher);
        } catch (IOException | RuntimeException e) {
            log.accept("[首頁插圖] 暫時連不到圖庫，下次啟動再下載");
            return 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        }
        int ok = 0;
        Set<String> onServer = new LinkedHashSet<>();
        for (Entry e : manifest) {
            onServer.add(e.id);
            if (!pending.contains(e.id) || isDownloaded(e.id)) {
                continue;
            }
            try {
                download(e, fetcher);
                ok++;
            } catch (IOException | RuntimeException ex) {
                log.accept("[首頁插圖] 下載「" + e.title + "」失敗：" + ex.getMessage());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return ok;
            }
        }
        synchronized (this) {
            Set<String> left = pending();
            left.retainAll(onServer);
            left.removeIf(this::isDownloaded);
            try {
                writePending(left);
            } catch (IOException ignored) {
                // 下次再清
            }
        }
        if (ok > 0) {
            log.accept("[首頁插圖] 已下載 " + ok + " 張");
        }
        return ok;
    }

    // ------------------------------------------------------------ 網路

    /** 用桌面端的 HttpClient 下載（沿用「信任所有 SSL」設定）。 */
    public static Fetcher httpFetcher(HttpClient client) {
        return (uri, maxBytes) -> {
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !scheme.equals("http")) {
                throw new IOException("不支援的網址");
            }
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30)).GET().build();
            HttpResponse<byte[]> res = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() != 200) {
                throw new IOException("伺服器回應 " + res.statusCode());
            }
            byte[] body = res.body();
            if (body.length > maxBytes) {
                throw new IOException("檔案太大");
            }
            return body;
        };
    }

    // ------------------------------------------------------------ 檔案

    private List<Entry> readList(String name) {
        Path file = dir.resolve(name);
        if (!Files.isRegularFile(file)) {
            return Collections.emptyList();
        }
        try {
            List<Entry> list = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<List<Entry>>() { }.getType());
            return list == null ? Collections.emptyList() : list;
        } catch (IOException | RuntimeException e) {
            return Collections.emptyList();
        }
    }

    private void writeList(String name, List<Entry> list) throws IOException {
        writeAtomic(dir.resolve(name), gson.toJson(list).getBytes(StandardCharsets.UTF_8));
    }

    private static void writeAtomic(Path target, byte[] data) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(target.getParent(), ".dl-", ".tmp");
        try {
            Files.write(tmp, data);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static String sha256(byte[] data) throws IOException {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
