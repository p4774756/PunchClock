package com.example.server.web;

import com.example.server.ServerApp;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PublicFaviconStaticTest {

    private Javalin app;
    private HttpClient http;
    private String base;

    @Before
    public void setUp() {
        app = new ServerApp().start(0);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    @Test
    public void faviconIcoIsServed() throws Exception {
        HttpResponse<byte[]> response = http.send(
                HttpRequest.newBuilder(URI.create(base + "/favicon.ico"))
                        .GET()
                        .timeout(Duration.ofSeconds(15))
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, response.statusCode());
        String type = response.headers().firstValue("Content-Type").orElse("");
        assertTrue(type.contains("image/x-icon") || type.contains("image/vnd.microsoft.icon"));
        assertTrue(response.body().length > 100);
    }

    @Test
    public void faviconSvgIsServed() throws Exception {
        HttpResponse<byte[]> response = http.send(
                HttpRequest.newBuilder(URI.create(base + "/favicon.svg"))
                        .GET()
                        .timeout(Duration.ofSeconds(15))
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").contains("image/svg"));
        assertTrue(response.body().length > 20);
    }

    @Test
    public void okiPortraitIsServed() throws Exception {
        HttpResponse<byte[]> response = http.send(
                HttpRequest.newBuilder(URI.create(base + "/img/oki-portrait-blouse.webp"))
                        .GET()
                        .timeout(Duration.ofSeconds(15))
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").toLowerCase().contains("image/webp"));
        assertTrue(response.body().length > 1000);
        // RIFF....WEBP
        byte[] b = response.body();
        assertEquals('R', (char) b[0]);
        assertEquals('I', (char) b[1]);
        assertEquals('F', (char) b[2]);
        assertEquals('F', (char) b[3]);
    }

    private String getText(String path) throws Exception {
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(URI.create(base + path)).GET().timeout(Duration.ofSeconds(15)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(path, 200, response.statusCode());
        return response.body();
    }

    /** 網站 favicon 換成 BBS 風格：黑底、細青色外框、亮黃 >_（跟 /meridian 的「經」字圖示成對）。 */
    @Test
    public void faviconSvgIsBbsPromptOnBlack() throws Exception {
        String svg = getText("/favicon.svg");
        assertTrue(svg, svg.contains("fill=\"#000\""));
        assertTrue("細青色外框", svg.contains("stroke=\"#00d7d7\""));
        assertTrue("亮黃 >_", svg.contains("#fff066") && svg.contains("<polygon"));
        assertTrue("不再內嵌舊水族箱點陣圖", !svg.contains("<image") && !svg.contains("base64"));
    }

    @Test
    public void pngIconsAreBlackWithCyanFrameAndYellowPrompt() throws Exception {
        for (String path : new String[] {"/icon-192.png", "/icon-512.png", "/apple-touch-icon.png"}) {
            HttpResponse<byte[]> response = http.send(
                    HttpRequest.newBuilder(URI.create(base + path)).GET().timeout(Duration.ofSeconds(15)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(path, 200, response.statusCode());
            java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(response.body()));
            int n = img.getWidth();
            assertEquals(path, n, img.getHeight());
            // 中間靠上的空白處是黑底；外框落在邊緣內 3/64 附近，是青色；>_ 字形裡有亮黃
            int black = img.getRGB(n / 2, n * 10 / 64) & 0xFFFFFF;
            assertEquals(path, 0x000000, black);
            java.awt.Color frame = new java.awt.Color(img.getRGB(n * 4 / 64, n / 2));
            assertTrue(path + " frame=" + frame, frame.getGreen() > 150 && frame.getBlue() > 150 && frame.getRed() < 80);
            int yellow = 0;
            for (int y = n * 16 / 64; y < n * 46 / 64; y++) {
                for (int x = n * 12 / 64; x < n * 52 / 64; x++) {
                    java.awt.Color c = new java.awt.Color(img.getRGB(x, y));
                    if (c.getRed() > 220 && c.getGreen() > 200 && c.getBlue() < 140) {
                        yellow++;
                    }
                }
            }
            assertTrue(path + " yellow=" + yellow, yellow > n * n / 40);
        }
    }

    @Test
    public void pagesLinkVersionedBbsIcons() throws Exception {
        for (String page : new String[] {"/", "/download.html", "/bbs"}) {
            String html = getText(page);
            assertTrue(page, html.contains("href=\"/favicon.svg?v=bbs1\""));
            assertTrue(page, html.contains("href=\"/favicon.ico?v=bbs1\""));
        }
        // 帶版號的路徑照樣回得出圖示
        assertEquals(200, http.send(
                HttpRequest.newBuilder(URI.create(base + "/favicon.svg?v=bbs1")).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()).statusCode());
        // /meridian 自己的圖示維持不動
        String meridian = getText("/meridian");
        assertTrue(meridian.contains("/meridian-icon-192.png"));
    }
}
