package com.example;

import com.example.ui.AboutPanel;
import com.example.ui.UiFonts;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1494：關於頁照片從伺服器讀，失敗或讀到 WebP 都留內建那張。 */
public class AppAboutUiTest {

    private static byte[] png(int rgb) throws IOException {
        BufferedImage img = new BufferedImage(40, 50, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 40; x++) {
            for (int y = 0; y < 50; y++) {
                img.setRGB(x, y, rgb);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    public void decodeAcceptsJpegAndPngOnly() throws Exception {
        assertNotNull(AppAboutUi.decode(new AppAboutUi.PhotoResponse("image/png", png(0xff0000))));
        assertNull("伺服器預設是 WebP，Java 讀不了，用內建那張",
                AppAboutUi.decode(new AppAboutUi.PhotoResponse("image/webp", png(0xff0000))));
        assertNull(AppAboutUi.decode(new AppAboutUi.PhotoResponse("image/png", new byte[0])));
        assertNull(AppAboutUi.decode(new AppAboutUi.PhotoResponse("image/png", new byte[] {1, 2, 3})));
        assertNull(AppAboutUi.decode(null));
    }

    private AboutPanel panel() throws Exception {
        AboutPanel[] holder = new AboutPanel[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new AboutPanel(
                UiFonts.chinesePlain(13), UiFonts.chineseBold(13), u -> { }));
        return holder[0];
    }

    @Test
    public void customPhotoFromServerReplacesBundledOne() throws Exception {
        AboutPanel panel = panel();
        BufferedImage bundled = panel.photo();
        List<URI> asked = new ArrayList<>();
        CountDownLatch latch = new CountDownLatch(1);
        AppAboutUi ui = new AppAboutUi(() -> "https://example.test/", () -> false, s -> { });
        ui.fetcherOverride = uri -> {
            asked.add(uri);
            return new AppAboutUi.PhotoResponse("image/png", png(0x00ff00));
        };
        ui.bindPanel(panel);
        ui.refreshPhoto();
        long deadline = System.currentTimeMillis() + 5000;
        while (panel.photo() == bundled && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        SwingUtilities.invokeAndWait(() -> latch.countDown());
        assertTrue(latch.await(1, TimeUnit.SECONDS));
        assertEquals(List.of(URI.create("https://example.test/api/home-photo")), asked);
        assertTrue("換成伺服器的圖", panel.photo() != bundled);
        assertEquals(40, panel.photo().getWidth());
    }

    @Test
    public void serverDitheredPhotoIsNotDitheredTwice() throws Exception {
        // #1647：伺服器帶 X-Photo-Style: lowfi16 時直接顯示（最近鄰縮放），不再套第二次抖色
        BufferedImage checker = new BufferedImage(40, 50, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 40; x++) {
            for (int y = 0; y < 50; y++) {
                checker.setRGB(x, y, ((x / 2 + y / 2) % 2 == 0) ? 0x203040 : 0xd0a070);
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(checker, "png", bytes);
        AboutPanel panel = panel();
        BufferedImage bundled = panel.photo();
        assertTrue("內建原圖仍要抖色", !panel.photoPreDithered());
        AppAboutUi ui = new AppAboutUi(() -> "https://example.test/", () -> false, s -> { });
        ui.fetcherOverride = uri -> new AppAboutUi.PhotoResponse("image/png", bytes.toByteArray(), "lowfi16");
        ui.bindPanel(panel);
        ui.refreshPhoto();
        long deadline = System.currentTimeMillis() + 5000;
        while (panel.photo() == bundled && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        SwingUtilities.invokeAndWait(() -> { });
        assertTrue(panel.photoPreDithered());
        javax.swing.ImageIcon icon = (javax.swing.ImageIcon) panel.photoLabel().getIcon();
        BufferedImage shown = (BufferedImage) icon.getImage();
        java.util.Set<Integer> colors = new java.util.HashSet<>();
        for (int x = 0; x < shown.getWidth(); x++) {
            for (int y = 0; y < shown.getHeight(); y++) {
                colors.add(shown.getRGB(x, y) & 0xffffff);
            }
        }
        assertTrue("最近鄰縮放不該產生新顏色：" + colors.size(), colors.size() <= 2);
        assertTrue(new AppAboutUi.PhotoResponse("image/png", new byte[0], "LowFi16").preDithered());
        assertTrue(!new AppAboutUi.PhotoResponse("image/png", new byte[0]).preDithered());
    }

    @Test
    public void webpOrFailureKeepsBundledPhoto() throws Exception {
        for (boolean fail : new boolean[] {false, true}) {
            AboutPanel panel = panel();
            BufferedImage bundled = panel.photo();
            AppAboutUi ui = new AppAboutUi(() -> "not a url", () -> false, s -> { });
            List<URI> asked = new ArrayList<>();
            ui.fetcherOverride = uri -> {
                asked.add(uri);
                if (fail) {
                    throw new IOException("offline");
                }
                return new AppAboutUi.PhotoResponse("image/webp", new byte[] {1, 2, 3});
            };
            ui.bindPanel(panel);
            ui.refreshPhoto();
            long deadline = System.currentTimeMillis() + 3000;
            while (asked.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            Thread.sleep(150);
            SwingUtilities.invokeAndWait(() -> { });
            assertSame(bundled, panel.photo());
            assertEquals("沒設定伺服器就走官方網址",
                    URI.create(com.example.service.HomeIllustrationLibrary.OFFICIAL_SERVER + "/api/home-photo"),
                    asked.get(0));
        }
    }

    @Test
    public void linksGoThroughBrowseHook() {
        AppAboutUi ui = new AppAboutUi(() -> null, () -> false, s -> { });
        List<String> opened = new ArrayList<>();
        ui.browseOverride = opened::add;
        ui.browse(AboutPanel.WEBSITE_URL);
        assertEquals(List.of(AboutPanel.WEBSITE_URL), opened);
    }

    private static AppAboutUi.PhotoResponse jsonResponse(String json) {
        return new AppAboutUi.PhotoResponse("application/json; charset=utf-8",
                json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void parsesAboutTextJson() {
        assertEquals("東海資工系畢業，軟韌體工程師，擅長推拿拔罐。",
                AppAboutUi.parseAboutText(jsonResponse("{\"text\":\"東海資工系畢業，軟韌體工程師，擅長推拿拔罐。\",\"custom\":false}")));
        assertEquals("第一行\n第二行", AppAboutUi.parseAboutText(jsonResponse("{\"text\":\"第一行\\n第二行\"}")));
        assertNull(AppAboutUi.parseAboutText(jsonResponse("not json")));
        assertNull(AppAboutUi.parseAboutText(jsonResponse("{\"text\":\"  \"}")));
        assertNull(AppAboutUi.parseAboutText(jsonResponse("[1]")));
        assertNull(AppAboutUi.parseAboutText(null));
    }

    @Test
    public void aboutTextLabelShowsDefaultAndServerTextSafely() throws Exception {
        AboutPanel about = panel();
        SwingUtilities.invokeAndWait(() -> {
            AboutPanel panel = about;
            assertTrue(panel.aboutText().contains(AboutPanel.DEFAULT_ABOUT_TEXT));
            panel.setAboutText("站長改的文字\n第二行");
            assertTrue(panel.aboutText().contains("站長改的文字<br>第二行"));
            panel.setAboutText("  ");
            assertTrue(panel.aboutText().contains("站長改的文字"));
            panel.setAboutText("<b>x</b>");
            assertTrue(panel.aboutText().contains("&lt;b&gt;x&lt;/b&gt;"));
        });
    }

    private static void waitFor(java.util.function.BooleanSupplier cond) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (!cond.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    public void everyTimeTabBecomesVisibleItResyncsAfterThrottleWindow() throws Exception {
        // #1723：每次由隱藏變顯示都重新抓照片與自我介紹；3 秒內連續切換不重複送
        AboutPanel panel = panel();
        List<URI> asked = java.util.Collections.synchronizedList(new ArrayList<>());
        String[] about = {"第一版介紹"};
        long[] now = {100_000L};
        AppAboutUi ui = new AppAboutUi(() -> "https://example.test", () -> false, s -> { });
        ui.clock = () -> now[0];
        ui.fetcherOverride = uri -> {
            asked.add(uri);
            if (uri.getPath().equals(AppAboutUi.ABOUT_TEXT_PATH)) {
                return jsonResponse("{\"text\":\"" + about[0] + "\"}");
            }
            return new AppAboutUi.PhotoResponse("image/png", png(0x0000ff));
        };
        ui.bindPanel(panel);
        assertTrue("還沒顯示就不抓", asked.isEmpty());

        ui.onShowingChanged(true);
        waitFor(() -> asked.size() >= 2 && panel.aboutText().contains("第一版介紹"));
        assertEquals(2, asked.size());
        assertTrue(panel.aboutText().contains("第一版介紹"));

        // 已經在顯示中：其他階層事件不再觸發
        ui.onShowingChanged(true);
        // 1 秒內切出再切回：節流略過
        ui.onShowingChanged(false);
        now[0] += 1000;
        ui.onShowingChanged(true);
        Thread.sleep(100);
        assertEquals(2, asked.size());

        // 過了節流間隔再切回：重新同步，網站上改的文字反映到 UI
        about[0] = "第二版介紹";
        ui.onShowingChanged(false);
        now[0] += AppAboutUi.RESYNC_INTERVAL_MS;
        ui.onShowingChanged(true);
        waitFor(() -> panel.aboutText().contains("第二版介紹"));
        assertEquals(4, asked.size());
        assertTrue(panel.aboutText().contains("第二版介紹"));
        assertTrue(asked.contains(URI.create("https://example.test/api/home-photo")));
        assertTrue(asked.contains(URI.create("https://example.test/api/home-about")));
    }

    @Test
    public void resyncDoesNotStackWhilePreviousStillRunningAndFailureKeepsContent() throws Exception {
        AboutPanel panel = panel();
        CountDownLatch release = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        long[] now = {0L};
        AppAboutUi ui = new AppAboutUi(() -> "https://example.test", () -> false, s -> { });
        ui.clock = () -> now[0];
        ui.fetcherOverride = uri -> {
            calls.incrementAndGet();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new IOException("offline");
        };
        ui.bindPanel(panel);
        String before = panel.aboutText();
        BufferedImage photoBefore = panel.photo();
        assertTrue(ui.resyncIfDue());
        now[0] += AppAboutUi.RESYNC_INTERVAL_MS * 10;
        assertTrue("上一輪還在跑就不堆疊", !ui.resyncIfDue());
        release.countDown();
        waitFor(() -> calls.get() >= 2);
        Thread.sleep(150);
        SwingUtilities.invokeAndWait(() -> { });
        assertEquals(2, calls.get());
        assertEquals("抓不到維持原本文字", before, panel.aboutText());
        assertSame("抓不到維持原本照片", photoBefore, panel.photo());
        assertTrue("上一輪結束、過了間隔就能再同步", ui.resyncIfDue());
    }
}
