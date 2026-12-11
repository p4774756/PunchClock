package com.example;

import com.example.service.CloudHttp;
import com.example.service.HomeIllustrationLibrary;
import com.example.ui.AboutPanel;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Desktop;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 「設定 → 關於」（#1494）的接線：每次切進這個分頁（由隱藏變顯示，#1723）都在背景向伺服器讀首頁照片
 * （{@code /api/home-photo}，跟網站首頁同一張）；讀到站長自訂的 JPG／PNG 就換上，
 * 伺服器回預設的 WebP（Java 讀不了）、沒網路、逾時，都繼續用 App 內建的同一張。
 * 伺服器回的是已抖色的 PNG（帶 {@code X-Photo-Style: lowfi16}，#1647）時直接顯示、不再套第二次抖色。
 * 完全不彈窗、不出聲；連結交給系統瀏覽器開。
 *
 * <p>重新同步有節流：距上次同步不到 {@link #RESYNC_INTERVAL_MS}、或上一次還在跑，就不再送，
 * 避免快速切換分頁狂打伺服器；讀不到就維持畫面上已載入的照片與文字。
 */
final class AppAboutUi {

    static final String PHOTO_PATH = "/api/home-photo";
    static final long MAX_PHOTO_BYTES = 4L * 1024 * 1024;

    /** 測試可替換：回傳 {content-type, bytes}。 */
    interface PhotoFetcher {
        PhotoResponse get(URI uri) throws IOException, InterruptedException;
    }

    /** 伺服器已經套過 16 色抖色時帶的標頭（#1647）；有這個就不再套第二次。 */
    static final String STYLE_HEADER = "X-Photo-Style";
    static final String LOWFI_STYLE = "lowfi16";

    static final class PhotoResponse {
        final String contentType;
        final byte[] body;
        final String style;

        PhotoResponse(String contentType, byte[] body) {
            this(contentType, body, "");
        }

        PhotoResponse(String contentType, byte[] body, String style) {
            this.contentType = contentType == null ? "" : contentType;
            this.body = body;
            this.style = style == null ? "" : style;
        }

        boolean preDithered() {
            return LOWFI_STYLE.equalsIgnoreCase(style.trim());
        }
    }

    private final Supplier<String> serverBase;
    private final Supplier<Boolean> trustAllSsl;
    private final Consumer<String> log;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "about-photo");
        t.setDaemon(true);
        return t;
    });
    /** 兩次背景同步之間至少隔這麼久（#1723）。 */
    static final long RESYNC_INTERVAL_MS = 3000;

    private AboutPanel panel;
    private boolean wasShowing;
    private long lastSyncAt = Long.MIN_VALUE;
    private final AtomicInteger inFlight = new AtomicInteger();
    /** 測試可替換的時鐘（毫秒）。 */
    LongSupplier clock = System::currentTimeMillis;
    PhotoFetcher fetcherOverride;
    Consumer<String> browseOverride;

    AppAboutUi(Supplier<String> serverBase, Supplier<Boolean> trustAllSsl, Consumer<String> log) {
        this.serverBase = serverBase;
        this.trustAllSsl = trustAllSsl;
        this.log = log == null ? s -> { } : log;
    }

    void bindPanel(AboutPanel aboutPanel) {
        panel = aboutPanel;
        if (panel == null) {
            return;
        }
        panel.addHierarchyListener(e -> onShowingChanged(panel.isShowing()));
        onShowingChanged(panel.isShowing());
    }

    /** 分頁顯示狀態改變時呼叫（EDT）；只有由隱藏變顯示才觸發背景同步。 */
    void onShowingChanged(boolean showing) {
        boolean becameVisible = showing && !wasShowing;
        wasShowing = showing;
        if (becameVisible) {
            resyncIfDue();
        }
    }

    /**
     * 節流後在背景重新讀照片與自我介紹；有送出回傳 {@code true}。
     * 距上次不到 {@link #RESYNC_INTERVAL_MS} 或上一輪還沒跑完就略過。
     */
    boolean resyncIfDue() {
        if (panel == null || inFlight.get() > 0) {
            return false;
        }
        long now = clock.getAsLong();
        if (lastSyncAt != Long.MIN_VALUE && now - lastSyncAt < RESYNC_INTERVAL_MS) {
            return false;
        }
        lastSyncAt = now;
        refreshPhoto();
        refreshAboutText();
        return true;
    }

    /** 在背景讀一次站長設定的照片。 */
    void refreshPhoto() {
        if (panel == null) {
            return;
        }
        URI uri = URI.create(base() + PHOTO_PATH);
        PhotoFetcher fetcher = fetcher();
        submitTracked(() -> {
            BufferedImage image;
            boolean preDithered;
            try {
                PhotoResponse res = fetcher.get(uri);
                image = decode(res);
                preDithered = res != null && res.preDithered();
            } catch (IOException | RuntimeException e) {
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (image != null) {
                SwingUtilities.invokeLater(() -> panel.setPhoto(image, preDithered));
            }
        });
    }

    /** 送背景工作並記錄「還在跑」，讓節流知道上一輪是否結束。 */
    private void submitTracked(Runnable job) {
        inFlight.incrementAndGet();
        try {
            worker.submit(() -> {
                try {
                    job.run();
                } finally {
                    inFlight.decrementAndGet();
                }
            });
        } catch (RuntimeException e) {
            inFlight.decrementAndGet();
        }
    }

    static final String ABOUT_TEXT_PATH = "/api/home-about";
    static final long MAX_ABOUT_TEXT_BYTES = 64L * 1024;

    /** 在背景讀一次站長設定的「關於我」文字；讀不到就維持內建預設。安靜進行，不彈窗、不出聲。 */
    void refreshAboutText() {
        if (panel == null) {
            return;
        }
        URI uri = URI.create(base() + ABOUT_TEXT_PATH);
        PhotoFetcher fetcher = fetcher();
        submitTracked(() -> {
            String text;
            try {
                text = parseAboutText(fetcher.get(uri));
            } catch (IOException | RuntimeException e) {
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (text != null) {
                SwingUtilities.invokeLater(() -> panel.setAboutText(text));
            }
        });
    }

    /** 從 {@code {"text": "..."}} 取出文字；不是 JSON、沒有 text 或空白都回傳 {@code null}。 */
    static String parseAboutText(PhotoResponse res) {
        if (res == null || res.body == null || res.body.length == 0 || res.body.length > MAX_ABOUT_TEXT_BYTES) {
            return null;
        }
        try {
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(
                    new String(res.body, java.nio.charset.StandardCharsets.UTF_8));
            if (!el.isJsonObject()) {
                return null;
            }
            com.google.gson.JsonElement t = el.getAsJsonObject().get("text");
            if (t == null || !t.isJsonPrimitive()) {
                return null;
            }
            String text = t.getAsString();
            return text == null || text.isBlank() ? null : text;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 只收 JPG／PNG；WebP（伺服器的預設圖）或壞圖回傳 {@code null}，維持內建那張。 */
    static BufferedImage decode(PhotoResponse res) throws IOException {
        if (res == null || res.body == null || res.body.length == 0 || res.body.length > MAX_PHOTO_BYTES) {
            return null;
        }
        String type = res.contentType.toLowerCase(Locale.ROOT);
        if (!type.startsWith("image/jpeg") && !type.startsWith("image/png")) {
            return null;
        }
        return ImageIO.read(new ByteArrayInputStream(res.body));
    }

    /** 用系統瀏覽器開連結；失敗就安靜略過。 */
    void browse(String url) {
        if (browseOverride != null) {
            browseOverride.accept(url);
            return;
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (IOException | RuntimeException e) {
            log.accept("[關於] 開不了連結：" + url);
        }
    }

    private String base() {
        String url = serverBase.get();
        if (url != null) {
            String t = url.trim().toLowerCase(Locale.ROOT);
            if (t.startsWith("http://") || t.startsWith("https://")) {
                return url.trim().replaceAll("/+$", "");
            }
        }
        return HomeIllustrationLibrary.OFFICIAL_SERVER;
    }

    private PhotoFetcher fetcher() {
        if (fetcherOverride != null) {
            return fetcherOverride;
        }
        HttpClient client = CloudHttp.buildHttpClient(Boolean.TRUE.equals(trustAllSsl.get()));
        return uri -> {
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !scheme.equals("http")) {
                throw new IOException("不支援的網址");
            }
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<byte[]> res = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() != 200) {
                throw new IOException("伺服器回應 " + res.statusCode());
            }
            return new PhotoResponse(res.headers().firstValue("content-type").orElse(""), res.body(),
                    res.headers().firstValue(STYLE_HEADER).orElse(""));
        };
    }
}
