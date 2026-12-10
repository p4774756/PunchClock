package com.example;

import com.example.plugin.PluginFolder;
import com.example.plugin.PluginsManifest;
import com.example.service.PluginUpdateSync;
import com.example.service.TestPluginSync;
import com.example.ui.CandyButton;
import com.example.ui.PluginSettingsPanel;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * #1658 端到端（離線）：在「設定 → 外掛」按「下載安裝」，畫面當下就變「下載中…」，
 * 掃外掛資料夾／讀清單改在背景，下載失敗還原按鈕，下載成功後按鈕不殘留。需要視窗環境（CI 以 xvfb 執行）。
 */
public class Issue1658PluginDownloadAppTest {

    private static final String ID = "future-tool";

    private Path home;
    private String oldHome;
    private App app;
    private byte[] jar;
    private String manifestJson;

    @Before
    public void setUp() throws Exception {
        Assume.assumeFalse("需要視窗環境", GraphicsEnvironment.isHeadless());
        AppClientUpdateUi.skipStartupManifestFetchForTests = true;
        home = Files.createTempDirectory("syshelper-1658-");
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        // 要求超新主程式的外掛：下載得了、熱載入一定失敗（走「已就緒，重新啟動後載入」），不必準備真的外掛類別
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream zip = new JarOutputStream(bytes)) {
            zip.putNextEntry(new JarEntry("META-INF/syshelper-plugin.properties"));
            zip.write(("id=" + ID + "\nname=未來工具\nversion=1.0.0\nminCoreVersion=99.0.0\napiVersion=2\n")
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        jar = bytes.toByteArray();
        String sha = String.format("%064x",
                new java.math.BigInteger(1, MessageDigest.getInstance("SHA-256").digest(jar)));
        manifestJson = "{\"plugins\":[{\"id\":\"" + ID + "\",\"name\":\"未來工具\",\"version\":\"1.0.0\","
                + "\"minCoreVersion\":\"99.0.0\",\"apiVersion\":2,\"file\":\"syshelper-plugin-" + ID + ".jar\","
                + "\"url\":\"https://github.com/p4774756/PunchClock/releases/download/plugins/syshelper-plugin-" + ID + ".jar\",\"sha256\":\"" + sha
                + "\",\"size\":" + jar.length + "}]}";
    }

    @After
    public void tearDown() {
        AppClientUpdateUi.skipStartupManifestFetchForTests = false;
        if (oldHome != null) {
            System.setProperty("user.home", oldHome);
        }
        if (app != null) {
            SwingUtilities.invokeLater(app::dispose);
        }
    }

    private void startApp(PluginUpdateSync.TextFetcher fetcher, com.example.plugin.PluginUpdater.Downloader downloader)
            throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setSize(1000, 720);
            app.setVisible(true);
            PluginFolder folder = new PluginFolder(PluginFolder.defaultDir(), s -> { });
            app.clientUpdateUi.usePluginSyncForTests(TestPluginSync.create(folder, fetcher, downloader, s -> { }));
            app.pluginSettingsCoordinator().setManifest(PluginsManifest.parse(manifestJson), manifestJson);
            app.wirePluginSettingsPanelForManifestRefresh();
            app.showPluginSettings();
        });
        waitUntil(() -> panel().downloadButtonFor(ID) != null, "外掛清單出現");
    }

    private PluginSettingsPanel panel() {
        return app.serverRefs.pluginSettingsPanel;
    }

    private void waitUntil(java.util.function.BooleanSupplier cond, String what) throws Exception {
        long end = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < end) {
            boolean[] ok = new boolean[1];
            SwingUtilities.invokeAndWait(() -> ok[0] = cond.getAsBoolean());
            if (ok[0]) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("逾時：" + what);
    }

    /** 重掃外掛資料夾的結果是背景算完再套用：在 EDT 上呼叫後，清單不會同步被換掉。 */
    @Test
    public void catalogRefreshDoesNotBlockTheEdt() throws Exception {
        startApp(uri -> manifestJson, uri -> new ByteArrayInputStream(jar));
        boolean[] appliedSynchronously = new boolean[1];
        SwingUtilities.invokeAndWait(() -> {
            CandyButton before = panel().downloadButtonFor(ID);
            app.wirePluginSettingsPanelForManifestRefresh();
            // 同一個 EDT 事件內：清單還是舊的那一份（新的結果要等背景掃完、排進 EDT 才套用）
            appliedSynchronously[0] = panel().downloadButtonFor(ID) != before;
        });
        assertFalse("掃描結果不能在呼叫當下同步套用（代表有在 EDT 上做磁碟掃描）", appliedSynchronously[0]);
        // 套用之後清單照樣是對的
        waitUntil(() -> panel().downloadButtonFor(ID) != null, "背景重掃後清單仍在");
    }

    @Test
    public void clickShowsDownloadingAtOnceAndFailureRestoresTheButton() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean downloadOnEdt = new AtomicBoolean();
        startApp(uri -> manifestJson, uri -> {
            downloadOnEdt.set(SwingUtilities.isEventDispatchThread());
            release.await(10, TimeUnit.SECONDS);
            throw new IOException("測試用：網路斷線");
        });
        String[] during = new String[2];
        boolean[] enabled = new boolean[1];
        SwingUtilities.invokeAndWait(() -> {
            CandyButton button = panel().downloadButtonFor(ID);
            assertEquals("下載安裝", button.getText());
            button.doClick();
            during[0] = button.getText();
            enabled[0] = button.isEnabled();
            // 連按第二下也不會再送出
            button.doClick();
        });
        assertEquals("下載中…", during[0]);
        assertFalse(enabled[0]);
        release.countDown();
        waitUntil(() -> panel().catalogStatusText().startsWith("下載失敗"), "顯示下載失敗");
        waitUntil(() -> "下載安裝".equals(panel().downloadButtonFor(ID).getText()), "按鈕還原");
        SwingUtilities.invokeAndWait(() -> assertTrue(panel().downloadButtonFor(ID).isEnabled()));
        assertFalse("下載不在 EDT 上做", downloadOnEdt.get());
    }

    @Test
    public void successLeavesNoBusyButtonBehind() throws Exception {
        startApp(uri -> manifestJson, uri -> new ByteArrayInputStream(jar));
        SwingUtilities.invokeAndWait(() -> panel().downloadButtonFor(ID).doClick());
        // 下載完成、熱載入失敗（要求超新主程式）→ 重啟後載入；列不再是「下載安裝」，也沒有忙碌狀態殘留
        waitUntil(() -> panel().downloadButtonFor(ID) == null && !panel().isDownloadBusy(ID),
                "下載完成後列改成已安裝");
        SwingUtilities.invokeAndWait(() -> {
            assertNull(panel().downloadButtonFor(ID));
        });
        try (java.util.stream.Stream<Path> files = Files.list(PluginFolder.defaultDir())) {
            assertTrue("外掛 jar 已下載到外掛資料夾",
                    files.anyMatch(f -> f.getFileName().toString().contains(ID) && f.toString().endsWith(".jar")));
        }
    }
}
