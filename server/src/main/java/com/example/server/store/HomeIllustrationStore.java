package com.example.server.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * SysHelper 首頁插圖圖庫（#1368）。站長在主控台「圖庫」分頁上傳、刪除、排序、改名；
 * 桌面端從 {@code /api/syshelper/illustrations} 讀清單，使用者勾選後才下載。
 *
 * <p>存放位置：Render 永久磁碟 {@code /var/data/illustrations}（{@code render.yaml} 的
 * {@code punchclock-data} 掛在 {@code /var/data}）；可用 {@code ILLUSTRATION_STORAGE_DIR} 覆寫，
 * 本機開發沒有磁碟時落在 {@code ~/.punchclock/illustrations}。
 * <ul>
 *   <li>{@code index.json}：順序、標題、大小、sha256</li>
 *   <li>{@code <id>.jpg}：給桌面端的成品（只縮不放，仍蓋滿 864×1152 首頁）</li>
 *   <li>{@code <id>-thumb.jpg}：240×320 內的縮圖</li>
 *   <li>{@code originals/<id>.<ext>}：上傳原檔</li>
 *   <li>{@code seeded.json}：已種過的內建圖 id；站長刪掉的種子不會再被種回來</li>
 * </ul>
 */
public final class HomeIllustrationStore {

    private static final Logger LOG = Logger.getLogger(HomeIllustrationStore.class.getName());
    private static final Path PERSISTENT_ROOT = Paths.get("/var/data");
    public static final long MAX_UPLOAD_BYTES = 15L * 1024 * 1024;
    public static final long MAX_PIXELS = 60_000_000L;
    /** SysHelper 首頁插圖的顯示基準（直式 3:4）。成品只縮到仍能蓋滿這個大小。 */
    public static final int TARGET_W = 864;
    public static final int TARGET_H = 1152;
    public static final int THUMB_W = 240;
    public static final int THUMB_H = 320;
    public static final int MAX_TITLE = 40;
    public static final int MAX_ITEMS = 60;
    static final String SEED_DIR = "/illustration-seed/";
    private static final Pattern SAFE_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,40}");
    private static final float FULL_QUALITY = 0.9f;
    private static final float THUMB_QUALITY = 0.82f;
    private static final long KEEP_JPEG_MAX_BYTES = 600L * 1024;

    public static final class Item {
        public String id;
        public String title;
        public long size;
        public String sha256;
        public long thumbSize;
        public String thumbSha256;
        public int width;
        public int height;
        public long createdAt;
    }

    public static final class Result {
        public final boolean ok;
        public final int status;
        public final String message;
        public final Item item;

        private Result(boolean ok, int status, String message, Item item) {
            this.ok = ok;
            this.status = status;
            this.message = message;
            this.item = item;
        }

        static Result ok(Item item, String message) {
            return new Result(true, 200, message, item);
        }

        static Result fail(int status, String message) {
            return new Result(false, status, message, null);
        }
    }

    private final Path dir;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final SecureRandom random = new SecureRandom();
    private final List<Item> items = new ArrayList<>();

    public HomeIllustrationStore(Path dir) {
        this.dir = dir;
        load();
    }

    public static Path defaultDirectory() {
        String home = System.getProperty("user.home", ".");
        return StorageLocation.resolve(
                System.getProperty("punchclock.illustrations.dir"),
                System.getenv("ILLUSTRATION_STORAGE_DIR"),
                Files.isDirectory(PERSISTENT_ROOT),
                PERSISTENT_ROOT.resolve("illustrations"),
                Paths.get(home, ".punchclock", "illustrations"));
    }

    public Path directory() {
        return dir;
    }

    public synchronized List<Item> list() {
        return Collections.unmodifiableList(new ArrayList<>(items));
    }

    public synchronized Item find(String id) {
        for (Item item : items) {
            if (item.id.equals(id)) {
                return item;
            }
        }
        return null;
    }

    /** 讀成品或縮圖；檔名必須是清單裡的 {@code <id>.jpg} 或 {@code <id>-thumb.jpg}。 */
    public synchronized byte[] readFile(String fileName) {
        if (fileName == null || !fileName.endsWith(".jpg")) {
            return null;
        }
        String base = fileName.substring(0, fileName.length() - 4);
        boolean thumb = base.endsWith("-thumb");
        String id = thumb ? base.substring(0, base.length() - 6) : base;
        if (find(id) == null) {
            return null;
        }
        try {
            return Files.readAllBytes(dir.resolve(fileName));
        } catch (IOException e) {
            return null;
        }
    }

    // ------------------------------------------------------------ 種子

    /** 把內建首頁插圖放進圖庫。可重複呼叫：種過的 id（即使後來被刪）都不會再種。 */
    public synchronized int seedFromClasspath() {
        byte[] manifest = readResource(SEED_DIR + "manifest.json");
        if (manifest == null) {
            return 0;
        }
        Set<String> seeded = readSeeded();
        int added = 0;
        JsonObject root = JsonParser.parseString(new String(manifest, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray list = root.has("illustrations") ? root.getAsJsonArray("illustrations") : new JsonArray();
        for (JsonElement el : list) {
            JsonObject o = el.getAsJsonObject();
            String id = o.has("id") ? o.get("id").getAsString().trim() : "";
            String title = o.has("title") ? o.get("title").getAsString().trim() : id;
            if (!SAFE_ID.matcher(id).matches() || seeded.contains(id)) {
                continue;
            }
            seeded.add(id);
            if (find(id) != null) {
                continue;
            }
            byte[] raw = readResource(SEED_DIR + id + ".jpg");
            if (raw == null) {
                continue;
            }
            Result r = store(id, title, raw, "jpg");
            if (r.ok) {
                added++;
            } else {
                LOG.warning("首頁插圖種子 " + id + " 失敗：" + r.message);
            }
        }
        writeSeeded(seeded);
        if (added > 0) {
            LOG.info("首頁插圖圖庫：種入 " + added + " 張（" + dir + "）");
        }
        return added;
    }

    // ------------------------------------------------------------ 站長操作

    public synchronized Result upload(String title, byte[] raw) {
        if (raw == null || raw.length == 0) {
            return Result.fail(400, "請選一張圖片");
        }
        if (raw.length > MAX_UPLOAD_BYTES) {
            return Result.fail(413, "圖片太大，上限 15 MB");
        }
        if (items.size() >= MAX_ITEMS) {
            return Result.fail(400, "圖庫最多 " + MAX_ITEMS + " 張，請先刪掉幾張");
        }
        String ext = sniffExtension(raw);
        if (ext == null) {
            return Result.fail(415, "只接受 JPG、PNG、GIF、BMP 圖片");
        }
        String clean = cleanTitle(title);
        if (clean.isEmpty()) {
            clean = "未命名插圖";
        }
        return store(newId(), clean, raw, ext);
    }

    public synchronized Result rename(String id, String title) {
        Item item = find(id);
        if (item == null) {
            return Result.fail(404, "找不到這張插圖");
        }
        String clean = cleanTitle(title);
        if (clean.isEmpty()) {
            return Result.fail(400, "名稱不能空白");
        }
        item.title = clean;
        save();
        return Result.ok(item, "已改名");
    }

    public synchronized Result delete(String id) {
        Item item = find(id);
        if (item == null) {
            return Result.fail(404, "找不到這張插圖");
        }
        items.remove(item);
        save();
        try {
            Files.deleteIfExists(dir.resolve(id + ".jpg"));
            Files.deleteIfExists(dir.resolve(id + "-thumb.jpg"));
            Path originals = dir.resolve("originals");
            if (Files.isDirectory(originals)) {
                try (var stream = Files.list(originals)) {
                    for (Path p : (Iterable<Path>) stream::iterator) {
                        String name = p.getFileName().toString();
                        if (name.startsWith(id + ".")) {
                            Files.deleteIfExists(p);
                        }
                    }
                }
            }
        } catch (IOException e) {
            LOG.warning("刪除插圖檔案失敗：" + e.getMessage());
        }
        return Result.ok(item, "已刪除");
    }

    /** 依給定順序重排；沒列到的維持原相對順序排在後面。 */
    public synchronized Result reorder(List<String> ids) {
        if (ids == null) {
            return Result.fail(400, "順序格式不對");
        }
        List<Item> next = new ArrayList<>();
        for (String id : new LinkedHashSet<>(ids)) {
            Item item = find(id);
            if (item != null) {
                next.add(item);
            }
        }
        for (Item item : items) {
            if (!next.contains(item)) {
                next.add(item);
            }
        }
        items.clear();
        items.addAll(next);
        save();
        return Result.ok(null, "已更新順序");
    }

    // ------------------------------------------------------------ 處理

    private Result store(String id, String title, byte[] raw, String ext) {
        BufferedImage image;
        try {
            image = decode(raw);
        } catch (IOException e) {
            return Result.fail(415, e.getMessage() == null ? "讀不到這張圖片" : e.getMessage());
        }
        if (image == null) {
            return Result.fail(415, "讀不到這張圖片");
        }
        try {
            byte[] full;
            int w = image.getWidth();
            int h = image.getHeight();
            double scale = coverScale(w, h);
            if ("jpg".equals(ext) && scale >= 1.0 && raw.length <= KEEP_JPEG_MAX_BYTES) {
                full = raw; // 已經是合適大小的 JPG：原檔直接用，避免重壓失真
            } else {
                BufferedImage sized = resize(image, Math.max(1, (int) Math.round(w * scale)),
                        Math.max(1, (int) Math.round(h * scale)));
                full = encodeJpeg(sized, FULL_QUALITY);
                w = sized.getWidth();
                h = sized.getHeight();
            }
            double ts = Math.min(1.0, Math.min(THUMB_W / (double) image.getWidth(), THUMB_H / (double) image.getHeight()));
            BufferedImage thumbImg = resize(image, Math.max(1, (int) Math.round(image.getWidth() * ts)),
                    Math.max(1, (int) Math.round(image.getHeight() * ts)));
            byte[] thumb = encodeJpeg(thumbImg, THUMB_QUALITY);
            Files.createDirectories(dir.resolve("originals"));
            writeAtomic(dir.resolve("originals").resolve(id + "." + ext), raw);
            writeAtomic(dir.resolve(id + ".jpg"), full);
            writeAtomic(dir.resolve(id + "-thumb.jpg"), thumb);
            Item item = new Item();
            item.id = id;
            item.title = title;
            item.size = full.length;
            item.sha256 = sha256(full);
            item.thumbSize = thumb.length;
            item.thumbSha256 = sha256(thumb);
            item.width = w;
            item.height = h;
            item.createdAt = System.currentTimeMillis();
            Item existing = find(id);
            if (existing != null) {
                items.set(items.indexOf(existing), item);
            } else {
                items.add(item);
            }
            save();
            return Result.ok(item, "已上傳");
        } catch (IOException e) {
            return Result.fail(500, "存檔失敗：" + e.getMessage());
        }
    }

    /** 只縮不放：縮到剛好還能蓋滿 {@link #TARGET_W}×{@link #TARGET_H}。 */
    static double coverScale(int w, int h) {
        if (w < 1 || h < 1) {
            return 1.0;
        }
        return Math.min(1.0, Math.max(TARGET_W / (double) w, TARGET_H / (double) h));
    }

    static BufferedImage decode(byte[] raw) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IOException("只接受 JPG、PNG、GIF、BMP 圖片");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                long w = reader.getWidth(0);
                long h = reader.getHeight(0);
                if (w * h > MAX_PIXELS) {
                    throw new IOException("圖片像素太多，請先縮小");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                // 很大的圖先抽樣讀，省記憶體（伺服器 heap 只有約 256 MB）
                int sub = (int) Math.max(1, Math.min(w / (TARGET_W * 2L), h / (TARGET_H * 2L)));
                if (sub > 1) {
                    param.setSourceSubsampling(sub, sub, 0, 0);
                }
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        }
    }

    static BufferedImage resize(BufferedImage src, int w, int h) {
        BufferedImage current = toRgb(src);
        // 逐步減半縮小，畫質比一次縮好
        while (current.getWidth() / 2 >= w && current.getHeight() / 2 >= h) {
            current = draw(current, current.getWidth() / 2, current.getHeight() / 2);
        }
        if (current.getWidth() != w || current.getHeight() != h) {
            current = draw(current, w, h);
        }
        return current;
    }

    private static BufferedImage toRgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_RGB) {
            return src;
        }
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static BufferedImage draw(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    static byte[] encodeJpeg(BufferedImage image, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(toRgb(image), null, null), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    /** 依檔頭判斷圖片種類；不是允許的圖片回傳 {@code null}。 */
    static String sniffExtension(byte[] raw) {
        if (raw == null || raw.length < 8) {
            return null;
        }
        int b0 = raw[0] & 0xff;
        int b1 = raw[1] & 0xff;
        int b2 = raw[2] & 0xff;
        int b3 = raw[3] & 0xff;
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) {
            return "jpg";
        }
        if (b0 == 0x89 && b1 == 'P' && b2 == 'N' && b3 == 'G') {
            return "png";
        }
        if (b0 == 'G' && b1 == 'I' && b2 == 'F' && b3 == '8') {
            return "gif";
        }
        if (b0 == 'B' && b1 == 'M') {
            return "bmp";
        }
        return null;
    }

    static String cleanTitle(String title) {
        if (title == null) {
            return "";
        }
        String t = title.replaceAll("[\\p{Cntrl}<>]", "").trim();
        if (t.codePointCount(0, t.length()) > MAX_TITLE) {
            t = t.substring(0, t.offsetByCodePoints(0, MAX_TITLE));
        }
        return t;
    }

    private String newId() {
        String id;
        do {
            id = "u" + Long.toString(System.currentTimeMillis(), 36) + Integer.toString(random.nextInt(36 * 36), 36);
            id = id.toLowerCase(Locale.ROOT);
        } while (find(id) != null);
        return id;
    }

    // ------------------------------------------------------------ 持久化

    private void load() {
        if (dir == null) {
            return;
        }
        Path index = dir.resolve("index.json");
        if (!Files.isRegularFile(index)) {
            return;
        }
        try {
            List<Item> loaded = gson.fromJson(Files.readString(index, StandardCharsets.UTF_8),
                    new TypeToken<List<Item>>() { }.getType());
            if (loaded != null) {
                for (Item item : loaded) {
                    if (item != null && item.id != null && SAFE_ID.matcher(item.id).matches()
                            && Files.isRegularFile(dir.resolve(item.id + ".jpg"))) {
                        items.add(item);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warning("讀取首頁插圖清單失敗：" + e.getMessage());
        }
    }

    private void save() {
        if (dir == null) {
            return;
        }
        try {
            Files.createDirectories(dir);
            writeAtomic(dir.resolve("index.json"), gson.toJson(items).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOG.warning("寫入首頁插圖清單失敗：" + e.getMessage());
        }
    }

    private Set<String> readSeeded() {
        Set<String> out = new LinkedHashSet<>();
        if (dir == null) {
            return out;
        }
        Path file = dir.resolve("seeded.json");
        if (Files.isRegularFile(file)) {
            try {
                List<String> ids = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<List<String>>() { }.getType());
                if (ids != null) {
                    out.addAll(ids);
                }
            } catch (IOException | RuntimeException ignored) {
                // 壞掉就當沒種過；已存在的 id 仍會略過
            }
        }
        return out;
    }

    private void writeSeeded(Set<String> ids) {
        if (dir == null) {
            return;
        }
        try {
            Files.createDirectories(dir);
            writeAtomic(dir.resolve("seeded.json"), gson.toJson(new ArrayList<>(ids)).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOG.warning("寫入種子紀錄失敗：" + e.getMessage());
        }
    }

    private static void writeAtomic(Path target, byte[] data) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, data);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static byte[] readResource(String path) {
        try (InputStream in = HomeIllustrationStore.class.getResourceAsStream(path)) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }

    public static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
