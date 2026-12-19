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

/** #1494：關於頁照片從伺服器讀；讀到之前不放預設圖，失敗或讀到 WebP 都維持目前狀態。 */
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
        assertNull("伺服器預設是 WebP，Java 讀不了，不換圖",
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
    public void customPhotoFromServerAppearsInEmptyFrame() throws Exception {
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
        assertTrue("讀到伺服器照片後照片框才顯示", panel.photoVisible());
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
    public void webpOrFailureShowsNoPhoto() throws Exception {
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
            assertNull("離線或 WebP 時不顯示照片框", panel.photoLabel().getIcon());
            assertTrue(!panel.photoVisible());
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
            assertTrue(AboutPanel.HUMOROUS_FALLBACKS.stream().anyMatch(panel.aboutText()::contains));
            panel.setAboutText("站長改的文字\n第二行");
            assertTrue(panel.aboutText().contains("站長改的文字<br>第二行"));
            panel.setAboutText("  ");
            assertTrue(panel.aboutText().contains("站長改的文字"));
            panel.setAboutText("<b>x</b>");
            assertTrue(panel.aboutText().contains("&lt;b&gt;x&lt;/b&gt;"));
        });
    }

    private static byte[] jsonBytes(String json) {
        return json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void waitUntil(java.util.function.BooleanSupplier cond) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (!cond.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        SwingUtilities.invokeAndWait(() -> { });
    }

    /** #1723：每次切進「關於」都重新抓照片與自我介紹，短時間內連續切換不重複請求。 */
    @Test
    public void everyTabEntryResyncsPhotoAndTextWithThrottle() throws Exception {
        AboutPanel panel = panel();
        BufferedImage bundled = panel.photo();
        java.util.concurrent.CopyOnWriteArrayList<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        String[] text = {"第一版介紹"};
        int[] color = {0xff0000};
        AppAboutUi ui = new AppAboutUi(() -> "https://example.test", () -> false, s -> { });
        long[] now = {1_000_000L};
        ui.clockMs = () -> now[0];
        ui.fetcherOverride = uri -> {
            asked.add(uri.getPath());
            if (uri.getPath().equals("/api/home-photo")) {
                return new AppAboutUi.PhotoResponse("image/png", png(color[0]));
            }
            return new AppAboutUi.PhotoResponse("application/json", jsonBytes("{\"text\":\"" + text[0] + "\"}"));
        };
        ui.bindPanel(panel);

        ui.onShowingMaybeChanged(true);
        waitUntil(() -> asked.size() >= 2 && panel.aboutText().contains("第一版介紹"));
        assertEquals(List.of("/api/home-photo", "/api/home-about"), new ArrayList<>(asked));
        assertTrue(panel.photo() != bundled);
        BufferedImage first = panel.photo();

        // 3 秒內切出再切回：不再發請求
        ui.onShowingMaybeChanged(false);
        now[0] += 1000;
        ui.onShowingMaybeChanged(true);
        Thread.sleep(150);
        assertEquals(2, asked.size());

        // 仍顯示時重複的 hierarchy 事件不算「切入」
        now[0] += 10_000;
        ui.onShowingMaybeChanged(true);
        Thread.sleep(150);
        assertEquals(2, asked.size());

        // 超過防抖間隔後再切入：重新抓，並反映伺服器更新
        text[0] = "第二版介紹";
        color[0] = 0x0000ff;
        ui.onShowingMaybeChanged(false);
        ui.onShowingMaybeChanged(true);
        waitUntil(() -> asked.size() >= 4 && panel.aboutText().contains("第二版介紹"));
        assertEquals(4, asked.size());
        assertTrue("照片換成新的", panel.photo() != first);
    }

    @Test
    public void resyncFailureKeepsCurrentPhotoAndTextAndDoesNotStack() throws Exception {
        AboutPanel panel = panel();
        SwingUtilities.invokeAndWait(() -> panel.setAboutText("目前的介紹"));
        BufferedImage bundled = panel.photo();
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        AppAboutUi ui = new AppAboutUi(() -> "https://example.test", () -> false, s -> { });
        long[] now = {5_000_000L};
        ui.clockMs = () -> now[0];
        ui.fetcherOverride = uri -> {
            calls.incrementAndGet();
            release.await(5, TimeUnit.SECONDS);
            throw new IOException("offline");
        };
        ui.bindPanel(panel);
        assertTrue(ui.syncFromServer());
        // 前一次還在跑：即使已過防抖間隔也不堆疊
        now[0] += 60_000;
        assertTrue(!ui.syncFromServer());
        release.countDown();
        waitUntil(() -> calls.get() >= 2);
        Thread.sleep(150);
        assertEquals("照片、文字各一次", 2, calls.get());
        assertSame(bundled, panel.photo());
        assertTrue(panel.aboutText().contains("目前的介紹"));
        // 跑完之後可以再同步
        now[0] += 60_000;
        assertTrue(ui.syncFromServer());
    }

    @Test
    public void resyncWithWebpPhotoKeepsCurrentPhoto() throws Exception {
        AboutPanel panel = panel();
        BufferedImage bundled = panel.photo();
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        AppAboutUi ui = new AppAboutUi(() -> "https://example.test", () -> false, s -> { });
        ui.fetcherOverride = uri -> {
            calls.incrementAndGet();
            return new AppAboutUi.PhotoResponse("image/webp", new byte[] {1, 2, 3});
        };
        ui.bindPanel(panel);
        ui.onShowingMaybeChanged(true);
        waitUntil(() -> calls.get() >= 2);
        assertSame(bundled, panel.photo());
        assertTrue(AboutPanel.HUMOROUS_FALLBACKS.stream().anyMatch(panel.aboutText()::contains));
    }
}
