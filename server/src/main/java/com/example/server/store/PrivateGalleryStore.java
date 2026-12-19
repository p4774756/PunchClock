package com.example.server.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * admin 專用「私人圖庫」：存在首頁插圖目錄底下獨立的 {@code private-gallery/} 子目錄。
 * 只透過 {@code /api/admin/private-gallery}（admin 限定）讀取；公開的首頁插圖清單與檔案路由
 * 只認自己 {@code index.json} 裡的 id，不會讀到這裡的檔案。
 * <ul>
 *   <li>{@code index.json}：順序、名稱、大小、尺寸</li>
 *   <li>{@code <uuid>.jpg}：重新編碼的成品（長邊最多 1920，EXIF／GPS 一律去除；不保留原檔）</li>
 *   <li>{@code <uuid>-thumb.jpg}：縮圖</li>
 * </ul>
 */
public final class PrivateGalleryStore {

    private static final Logger LOG = Logger.getLogger(PrivateGalleryStore.class.getName());
    public static final String DIR_NAME = "private-gallery";
    public static final long MAX_UPLOAD_BYTES = 15L * 1024 * 1024;
    public static final long MAX_PIXELS = 60_000_000L;
    public static final int MAX_SIDE = 1920;
    public static final int THUMB_SIDE = 360;
    public static final int MAX_TITLE = 60;
    public static final int MAX_ITEMS = 200;
    private static final Pattern SAFE_ID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final float FULL_QUALITY = 0.88f;
    private static final float THUMB_QUALITY = 0.8f;

    public static final class Item {
        public String id;
        public String title;
        public long size;
        public long thumbSize;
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
    private final List<Item> items = new ArrayList<>();

    public PrivateGalleryStore(Path dir) {
        this.dir = dir;
        load();
    }

    public Path directory() {
        return dir;
    }

    public static boolean isSafeId(String id) {
        return id != null && SAFE_ID.matcher(id).matches();
    }

    public synchronized List<Item> list() {
        return Collections.unmodifiableList(new ArrayList<>(items));
    }

    public synchronized Item find(String id) {
        if (!isSafeId(id)) {
            return null;
        }
        for (Item item : items) {
            if (item.id.equals(id)) {
                return item;
            }
        }
        return null;
    }

    /** 讀成品或縮圖；id 必須是清單裡的 UUID。 */
    public synchronized byte[] readImage(String id, boolean thumb) {
        if (find(id) == null) {
            return null;
        }
        try {
            Path file = dir.resolve(id + (thumb ? "-thumb" : "") + ".jpg").normalize();
            if (!file.startsWith(dir.toAbsolutePath().normalize()) && !file.startsWith(dir.normalize())) {
                return null;
            }
            return Files.readAllBytes(file);
        } catch (IOException e) {
            return null;
        }
    }

    public synchronized Result upload(String title, byte[] raw) {
        if (raw == null || raw.length == 0) {
            return Result.fail(400, "請選一張圖片");
        }
        if (raw.length > MAX_UPLOAD_BYTES) {
            return Result.fail(413, "圖片太大，上限 15 MB");
        }
        if (items.size() >= MAX_ITEMS) {
            return Result.fail(400, "私人圖庫最多 " + MAX_ITEMS + " 張，請先刪掉幾張");
        }
        String ext = HomeIllustrationStore.sniffExtension(raw);
        if (ext == null) {
            return Result.fail(415, "只接受 JPG、PNG、GIF、BMP 圖片");
        }
        String clean = cleanTitle(title);
        if (clean.isEmpty()) {
            clean = "未命名圖片";
        }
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
            if ("jpg".equals(ext)) {
                image = applyOrientation(image, jpegOrientation(raw));
            }
            BufferedImage full = fit(image, MAX_SIDE);
            byte[] fullBytes = HomeIllustrationStore.encodeJpeg(full, FULL_QUALITY);
            byte[] thumbBytes = HomeIllustrationStore.encodeJpeg(fit(image, THUMB_SIDE), THUMB_QUALITY);
            String id = UUID.randomUUID().toString();
            Files.createDirectories(dir);
            writeAtomic(dir.resolve(id + ".jpg"), fullBytes);
            writeAtomic(dir.resolve(id + "-thumb.jpg"), thumbBytes);
            Item item = new Item();
            item.id = id;
            item.title = clean;
            item.size = fullBytes.length;
            item.thumbSize = thumbBytes.length;
            item.width = full.getWidth();
            item.height = full.getHeight();
            item.createdAt = System.currentTimeMillis();
            items.add(item);
            save();
            return Result.ok(item, "已上傳");
        } catch (IOException e) {
            return Result.fail(500, "存檔失敗：" + e.getMessage());
        }
    }

    public synchronized Result rename(String id, String title) {
        Item item = find(id);
        if (item == null) {
            return Result.fail(404, "找不到這張圖片");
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
            return Result.fail(404, "找不到這張圖片");
        }
        items.remove(item);
        save();
        try {
            Files.deleteIfExists(dir.resolve(id + ".jpg"));
            Files.deleteIfExists(dir.resolve(id + "-thumb.jpg"));
        } catch (IOException e) {
            LOG.warning("刪除私人圖庫檔案失敗：" + e.getMessage());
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
            if (item != null && !next.contains(item)) {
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

    // ------------------------------------------------------------ 圖片處理

    static BufferedImage decode(byte[] raw) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
            if (in == null) {
                throw new IOException("讀不到這張圖片");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IOException("只接受 JPG、PNG、GIF、BMP 圖片");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                long w = reader.getWidth(0);
                long h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || w * h > MAX_PIXELS) {
                    throw new IOException("圖片像素太多，請先縮小");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                int sub = (int) Math.max(1, Math.min(w / (MAX_SIDE * 2L), h / (MAX_SIDE * 2L)));
                if (sub > 1) {
                    param.setSourceSubsampling(sub, sub, 0, 0);
                }
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        }
    }

    static BufferedImage fit(BufferedImage src, int maxSide) {
        int w = src.getWidth();
        int h = src.getHeight();
        double s = Math.min(1.0, maxSide / (double) Math.max(w, h));
        return HomeIllustrationStore.resize(src, Math.max(1, (int) Math.round(w * s)),
                Math.max(1, (int) Math.round(h * s)));
    }

    /** 讀 JPEG EXIF 的 Orientation（1–8）；沒有或壞掉回 1。 */
    public static int jpegOrientation(byte[] d) {
        try {
            if (d.length < 4 || (d[0] & 0xff) != 0xFF || (d[1] & 0xff) != 0xD8) {
                return 1;
            }
            int p = 2;
            while (p + 4 <= d.length) {
                if ((d[p] & 0xff) != 0xFF) {
                    return 1;
                }
                int marker = d[p + 1] & 0xff;
                if (marker == 0xDA || marker == 0xD9) {
                    return 1;
                }
                int len = ((d[p + 2] & 0xff) << 8) | (d[p + 3] & 0xff);
                if (len < 2 || p + 2 + len > d.length) {
                    return 1;
                }
                if (marker == 0xE1 && len >= 8 && d[p + 4] == 'E' && d[p + 5] == 'x' && d[p + 6] == 'i'
                        && d[p + 7] == 'f' && d[p + 8] == 0 && d[p + 9] == 0) {
                    return tiffOrientation(d, p + 10, p + 2 + len);
                }
                p += 2 + len;
            }
        } catch (RuntimeException ignored) {
            // 壞掉的 EXIF 當作正常方向
        }
        return 1;
    }

    private static int tiffOrientation(byte[] d, int t, int end) {
        if (t + 8 > end) {
            return 1;
        }
        boolean le;
        if (d[t] == 'I' && d[t + 1] == 'I') {
            le = true;
        } else if (d[t] == 'M' && d[t + 1] == 'M') {
            le = false;
        } else {
            return 1;
        }
        long ifd = u32(d, t + 4, le);
        long base = t + ifd;
        if (ifd < 8 || base + 2 > end) {
            return 1;
        }
        int n = u16(d, (int) base, le);
        for (int i = 0; i < n; i++) {
            int e = (int) base + 2 + i * 12;
            if (e + 12 > end) {
                return 1;
            }
            if (u16(d, e, le) == 0x0112) {
                int v = u16(d, e + 8, le);
                return v >= 1 && v <= 8 ? v : 1;
            }
        }
        return 1;
    }

    private static int u16(byte[] d, int p, boolean le) {
        int a = d[p] & 0xff;
        int b = d[p + 1] & 0xff;
        return le ? (b << 8) | a : (a << 8) | b;
    }

    private static long u32(byte[] d, int p, boolean le) {
        long a = d[p] & 0xff;
        long b = d[p + 1] & 0xff;
        long c = d[p + 2] & 0xff;
        long e = d[p + 3] & 0xff;
        return le ? (e << 24) | (c << 16) | (b << 8) | a : (a << 24) | (b << 16) | (c << 8) | e;
    }

    /** 依 EXIF Orientation 轉正，重新編碼後就不再需要 EXIF。 */
    static BufferedImage applyOrientation(BufferedImage src, int o) {
        if (o <= 1 || o > 8) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = o >= 5;
        int dw = swap ? h : w;
        int dh = swap ? w : h;
        AffineTransform t = new AffineTransform();
        switch (o) {
            case 2: t.scale(-1, 1); t.translate(-w, 0); break;
            case 3: t.translate(w, h); t.rotate(Math.PI); break;
            case 4: t.scale(1, -1); t.translate(0, -h); break;
            case 5: t.rotate(Math.PI / 2); t.scale(1, -1); break;
            case 6: t.translate(h, 0); t.rotate(Math.PI / 2); break;
            case 7: t.translate(h, 0); t.rotate(Math.PI / 2); t.scale(-1, 1); t.translate(-w, 0); break;
            case 8: t.translate(0, w); t.rotate(-Math.PI / 2); break;
            default: break;
        }
        BufferedImage out = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(src, t, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    static String cleanTitle(String title) {
        if (title == null) {
            return "";
        }
        String s = title.replaceAll("[\\p{Cntrl}<>]", "").trim();
        if (s.codePointCount(0, s.length()) > MAX_TITLE) {
            s = s.substring(0, s.offsetByCodePoints(0, MAX_TITLE));
        }
        return s;
    }

    // ------------------------------------------------------------ 持久化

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
                    if (item != null && isSafeId(item.id) && Files.isRegularFile(dir.resolve(item.id + ".jpg"))) {
                        if (item.title == null) {
                            item.title = "未命名圖片";
                        }
                        items.add(item);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warning("讀取私人圖庫清單失敗：" + e.getMessage());
        }
    }

    private void save() {
        if (dir == null) {
            return;
        }
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve("index.json");
            Path tmp = dir.resolve("index.json.tmp");
            Files.write(tmp, gson.toJson(items).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOG.warning("寫入私人圖庫清單失敗：" + e.getMessage());
        }
    }
}
