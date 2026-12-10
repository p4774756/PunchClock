package com.example.server.store;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 網站首頁「關於我」上方的照片（#1493）。固定一張，站長可上傳或從圖庫挑一張，也能恢復預設。
 *
 * <p>存放在圖庫目錄底下的 {@code home-photo/}（Render 永久磁碟 {@code /var/data/illustrations}，
 * 或 {@code ILLUSTRATION_STORAGE_DIR}），重新部署不會不見：
 * <ul>
 *   <li>{@code current.jpg}：縮圖壓縮後的成品（只縮不放，蓋得滿 864×1152）</li>
 *   <li>{@code meta.json}：sha256、尺寸、更新時間</li>
 * </ul>
 * 沒有 {@code current.jpg} 時，由路由退回內建的 {@code /home-photo/oki-portrait-me.jpg}（不在公開靜態目錄，#1647）。
 * 對外一律經 {@link HomePhotoLowFi} 轉成 16 色抖色 PNG，原圖不外流。
 */
public final class HomePhotoStore {

    /** 內建預設照片（2026-12-09 換成作者推背按摩照）；用 JPG，桌面端「關於」讀得到，不用等 App 更新。 */
    public static final String DEFAULT_RESOURCE = "/home-photo/oki-portrait-me.jpg";
    private static final float QUALITY = 0.88f;
    private static final long KEEP_JPEG_MAX_BYTES = 600L * 1024;

    public static final class Photo {
        public final byte[] bytes;
        public final String sha256;
        public final int width;
        public final int height;
        public final long updatedAt;

        Photo(byte[] bytes, String sha256, int width, int height, long updatedAt) {
            this.bytes = bytes;
            this.sha256 = sha256;
            this.width = width;
            this.height = height;
            this.updatedAt = updatedAt;
        }
    }

    public static final class Result {
        public final boolean ok;
        public final int status;
        public final String message;

        private Result(boolean ok, int status, String message) {
            this.ok = ok;
            this.status = status;
            this.message = message;
        }

        static Result ok(String message) {
            return new Result(true, 200, message);
        }

        static Result fail(int status, String message) {
            return new Result(false, status, message);
        }
    }

    private final Path dir;
    private final Gson gson = new Gson();
    private Photo cached;

    public HomePhotoStore(Path dir) {
        this.dir = dir;
        this.cached = load();
    }

    public Path directory() {
        return dir;
    }

    /** 站長設定過的照片；沒設定（或檔案壞了）回傳 {@code null}，呼叫端要退回預設照片。 */
    public synchronized Photo current() {
        return cached;
    }

    public synchronized Result setFromUpload(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return Result.fail(400, "請選一張圖片");
        }
        if (raw.length > HomeIllustrationStore.MAX_UPLOAD_BYTES) {
            return Result.fail(413, "圖片太大，上限 15 MB");
        }
        String ext = HomeIllustrationStore.sniffExtension(raw);
        if (ext == null) {
            if (isWebp(raw)) {
                return Result.fail(415, "伺服器不能直接處理 WebP，請用網頁上傳（會自動轉成 JPG），或改傳 JPG／PNG");
            }
            return Result.fail(415, "只接受 JPG、PNG、WebP 圖片");
        }
        return store(raw, ext);
    }

    /** 從圖庫挑一張：{@code jpg} 是圖庫成品（已縮過）。 */
    public synchronized Result setFromGalleryJpeg(byte[] jpg) {
        if (jpg == null || jpg.length == 0) {
            return Result.fail(404, "圖庫找不到這張圖");
        }
        return store(jpg, "jpg");
    }

    public synchronized Result reset() {
        try {
            Files.deleteIfExists(dir.resolve("current.jpg"));
            Files.deleteIfExists(dir.resolve("meta.json"));
        } catch (IOException e) {
            return Result.fail(500, "恢復預設失敗：" + e.getMessage());
        }
        cached = null;
        return Result.ok("已恢復預設照片");
    }

    private Result store(byte[] raw, String ext) {
        BufferedImage image;
        try {
            image = HomeIllustrationStore.decode(raw);
        } catch (IOException e) {
            return Result.fail(415, e.getMessage() == null ? "讀不到這張圖片" : e.getMessage());
        } catch (RuntimeException e) {
            return Result.fail(415, "讀不到這張圖片");
        }
        if (image == null) {
            return Result.fail(415, "讀不到這張圖片");
        }
        try {
            int w = image.getWidth();
            int h = image.getHeight();
            double scale = HomeIllustrationStore.coverScale(w, h);
            byte[] out;
            if ("jpg".equals(ext) && scale >= 1.0 && raw.length <= KEEP_JPEG_MAX_BYTES) {
                out = raw;
            } else {
                BufferedImage sized = HomeIllustrationStore.resize(image,
                        Math.max(1, (int) Math.round(w * scale)), Math.max(1, (int) Math.round(h * scale)));
                out = HomeIllustrationStore.encodeJpeg(sized, QUALITY);
                w = sized.getWidth();
                h = sized.getHeight();
            }
            long now = System.currentTimeMillis();
            writeAtomic(dir.resolve("current.jpg"), out);
            JsonObject meta = new JsonObject();
            meta.addProperty("sha256", HomeIllustrationStore.sha256(out));
            meta.addProperty("width", w);
            meta.addProperty("height", h);
            meta.addProperty("updatedAt", now);
            writeAtomic(dir.resolve("meta.json"), gson.toJson(meta).getBytes(StandardCharsets.UTF_8));
            cached = new Photo(out, HomeIllustrationStore.sha256(out), w, h, now);
            return Result.ok("已換成新的首頁照片");
        } catch (IOException e) {
            return Result.fail(500, "存檔失敗：" + e.getMessage());
        }
    }

    private Photo load() {
        Path jpg = dir.resolve("current.jpg");
        if (!Files.isRegularFile(jpg)) {
            return null;
        }
        try {
            byte[] bytes = Files.readAllBytes(jpg);
            int w = 0;
            int h = 0;
            long updatedAt = Files.getLastModifiedTime(jpg).toMillis();
            Path metaFile = dir.resolve("meta.json");
            if (Files.isRegularFile(metaFile)) {
                try {
                    JsonObject meta = JsonParser.parseString(Files.readString(metaFile, StandardCharsets.UTF_8))
                            .getAsJsonObject();
                    w = meta.has("width") ? meta.get("width").getAsInt() : 0;
                    h = meta.has("height") ? meta.get("height").getAsInt() : 0;
                    updatedAt = meta.has("updatedAt") ? meta.get("updatedAt").getAsLong() : updatedAt;
                } catch (RuntimeException ignored) {
                    // meta 壞了不影響照片本身
                }
            }
            return new Photo(bytes, HomeIllustrationStore.sha256(bytes), w, h, updatedAt);
        } catch (IOException e) {
            return null;
        }
    }

    static boolean isWebp(byte[] raw) {
        return raw != null && raw.length >= 12
                && raw[0] == 'R' && raw[1] == 'I' && raw[2] == 'F' && raw[3] == 'F'
                && raw[8] == 'W' && raw[9] == 'E' && raw[10] == 'B' && raw[11] == 'P';
    }

    public static byte[] defaultPhoto() {
        try (InputStream in = HomePhotoStore.class.getResourceAsStream(DEFAULT_RESOURCE)) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            return null;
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
}
