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
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 「設定 → 關於」（#1494）的接線：第一次真的看到這個分頁時，才在背景向伺服器讀首頁照片
 * （{@code /api/home-photo}，跟網站首頁同一張）；讀到站長自訂的 JPG／PNG 就換上，
 * 伺服器回預設的 WebP（Java 讀不了）、沒網路、逾時，都繼續用 App 內建的同一張。
 * 完全不彈窗、不出聲；連結交給系統瀏覽器開。
 */
final class AppAboutUi {

    static final String PHOTO_PATH = "/api/home-photo";
    static final long MAX_PHOTO_BYTES = 4L * 1024 * 1024;

    /** 測試可替換：回傳 {content-type, bytes}。 */
    interface PhotoFetcher {
        PhotoResponse get(URI uri) throws IOException, InterruptedException;
    }

    static final class PhotoResponse {
        final String contentType;
        final byte[] body;

        PhotoResponse(String contentType, byte[] body) {
            this.contentType = contentType == null ? "" : contentType;
            this.body = body;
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
    private AboutPanel panel;
    private boolean loaded;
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
        panel.addHierarchyListener(e -> {
            if (!loaded && panel.isShowing()) {
                loaded = true;
                refreshPhoto();
            }
        });
    }

    /** 在背景讀一次站長設定的照片。 */
    void refreshPhoto() {
        if (panel == null) {
            return;
        }
        URI uri = URI.create(base() + PHOTO_PATH);
        PhotoFetcher fetcher = fetcher();
        worker.submit(() -> {
            BufferedImage image;
            try {
                image = decode(fetcher.get(uri));
            } catch (IOException | RuntimeException e) {
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (image != null) {
                SwingUtilities.invokeLater(() -> panel.setPhoto(image));
            }
        });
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
            return new PhotoResponse(res.headers().firstValue("content-type").orElse(""), res.body());
        };
    }
}
