package com.example.server.store;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 網站首頁「關於我」的文字，SysHelper「關於」分頁也讀同一段。站長可在主控台「圖庫」分頁編輯，也能恢復預設。
 *
 * <p>存放在圖庫目錄底下的 {@code home-about/about.json}（跟首頁照片同一個永久磁碟），重新部署不會不見。
 * 沒有自訂文字時用內建預設 {@link #DEFAULT_TEXT}。
 */
public final class HomeAboutStore {

    public static final String DEFAULT_TEXT = "東海資工系畢業，軟韌體工程師，擅長推拿拔罐。";
    /** 字數上限（以 Unicode 字元計，換行也算）。 */
    public static final int MAX_LENGTH = 500;

    private final Path dir;
    private final Gson gson = new Gson();
    private String custom;

    public HomeAboutStore(Path dir) {
        this.dir = dir;
        this.custom = load();
    }

    public synchronized boolean isCustom() {
        return custom != null;
    }

    /** 目前要顯示的文字：站長設定的，沒有就用預設。 */
    public synchronized String text() {
        return custom != null ? custom : DEFAULT_TEXT;
    }

    public synchronized Result set(String raw) {
        String text = normalize(raw);
        if (text.isEmpty()) {
            return Result.fail(400, "請輸入關於我文字");
        }
        if (text.codePointCount(0, text.length()) > MAX_LENGTH) {
            return Result.fail(400, "關於我文字太長，上限 " + MAX_LENGTH + " 字");
        }
        try {
            JsonObject json = new JsonObject();
            json.addProperty("text", text);
            json.addProperty("updatedAt", System.currentTimeMillis());
            writeAtomic(file(), gson.toJson(json).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return Result.fail(500, "存檔失敗：" + e.getMessage());
        }
        custom = text;
        return Result.ok("已儲存關於我文字");
    }

    public synchronized Result reset() {
        try {
            Files.deleteIfExists(file());
        } catch (IOException e) {
            return Result.fail(500, "恢復預設失敗：" + e.getMessage());
        }
        custom = null;
        return Result.ok("已恢復預設文字");
    }

    private Path file() {
        return dir.resolve("about.json");
    }

    /** 統一換行、去掉頭尾空白、拿掉控制字元（保留換行）。 */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder sb = new StringBuilder(s.length());
        s.codePoints().forEach(cp -> {
            if (cp == '\n' || !Character.isISOControl(cp)) {
                sb.appendCodePoint(cp);
            }
        });
        return sb.toString().strip();
    }

    private String load() {
        Path f = file();
        if (!Files.isRegularFile(f)) {
            return null;
        }
        try {
            JsonObject json = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            String text = json.has("text") ? normalize(json.get("text").getAsString()) : "";
            return text.isEmpty() ? null : text;
        } catch (IOException | RuntimeException e) {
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
}
