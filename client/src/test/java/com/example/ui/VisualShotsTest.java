package com.example.ui;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginJarsAccess;
import com.example.plugin.PluginsManifest;
import com.example.plugin.SysHelperPlugin;
import com.example.ui.hud.HudVisualShots;
import com.example.ui.hud.ShellDimensions;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

/**
 * #1617／#1618 主要頁面的固定截圖：首頁、外掛設定頁、關於、核心狀態清單（含選取列）。
 *
 * <p>只有帶 {@code -Dvisual.out=資料夾} 時才輸出（一般 mvn test 直接略過）。固定尺寸、字型、假資料，
 * 不連網；輸出的 PNG 由 {@code scripts/visual-baseline.py} 跟 {@code client/src/test/resources/visual-baseline/}
 * 逐像素比對，Windows CI 也拿同一批檔案當成品上傳。
 */
public class VisualShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
        // #1809 跟主程式一樣先裝主題的 UIManager 預設色（分頁、提示、選單等）
        NightTheme.installLook();
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 輸出資料夾；沒設定時回 null（測試略過）。 */
    static Path outDir() {
        String out = System.getProperty("visual.out");
        if (out == null || out.isBlank()) {
            return null;
        }
        return Paths.get(out);
    }

    static void write(Path dir, String name, BufferedImage img) throws Exception {
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(name).toFile());
    }

    interface EdtJob {
        void run() throws Exception;
    }

    static void edt(EdtJob job) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                job.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void home() throws Exception {
        Path out = outDir();
        Assume.assumeNotNull(out);
        Path seed = Paths.get("../server/src/main/resources/illustration-seed/blue-satin.jpg");
        Assume.assumeTrue(Files.isRegularFile(seed));
        write(out, "core-home.png", HudVisualShots.home(seed, tmp.newFolder("home-lib").toPath(), 409, 650));
    }

    @Test
    public void pluginSettings() throws Exception {
        Path out = outDir();
        Assume.assumeNotNull(out);
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJarsAccess.write(folder.jarFor("quote"), "quote", "行情", "1.1.2", "4.0.0", PluginApi.VERSION);
        PluginJarsAccess.write(folder.jarFor("pdf-tagger"), "pdf-tagger", "PDF 標籤", "1.2.0", "4.0.0", PluginApi.VERSION);
        PluginJarsAccess.write(folder.jarFor("git-tools"), "git-tools", "Git 快捷與 Patch", "1.6.2", "4.0.0", 2);
        folder.ensureApprovalBaseline();
        String digest = "a".repeat(64);
        String sha = "b".repeat(64);
        PluginsManifest manifest = PluginsManifest.parse("{\"schema\":1,\"core\":{\"version\":\"4.4.38\","
                + "\"sourceDigest\":\"" + digest + "\"},\"plugins\":["
                + entry("quote", "行情", "1.2.0", "- 行情：新增自選清單排序", sha) + ","
                + entry("pdf-tagger", "PDF 標籤", "1.2.0", null, sha) + ","
                + entry("git-tools", "Git 快捷與 Patch", "1.6.2", null, sha) + ","
                + entry("bbs", "BBS 終端機", "1.0.1", null, sha) + "]}");
        SysHelperPlugin q = Issue1368SettingsShotsTest.plugin("quote", "行情", "股票行情");
        SysHelperPlugin p = Issue1368SettingsShotsTest.plugin("pdf-tagger", "PDF 標籤", "PDF 表單欄位標籤");
        SysHelperPlugin g = Issue1368SettingsShotsTest.plugin("git-tools", "Git 快捷與 Patch", "Git 常用指令與 Patch");
        List<PluginCatalog.Row> rows = PluginCatalog.scan(new PluginCatalog.ScanInput(manifest,
                Map.of("quote", folder.jarFor("quote"), "pdf-tagger", folder.jarFor("pdf-tagger"),
                        "git-tools", folder.jarFor("git-tools")),
                folder.state(), Map.of("quote", q, "pdf-tagger", p, "git-tools", g)));
        edt(() -> {
            Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(ShellDimensions.DEFAULT_WIDTH, 600);
            PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
            panel.setCatalog(rows, null);
            panel.setPluginUpdates(Map.of("quote", "1.2.0"), Map.of("quote", "- 行情：新增自選清單排序"));
            panel.setCatalogStatus("1 個外掛有新版");
            // 外掛管理頁現在是底部列獨立的「外掛」分頁，不再包在設定子分頁裡。
            javax.swing.JPanel host = new javax.swing.JPanel(new java.awt.BorderLayout());
            host.setOpaque(false);
            host.setBorder(new javax.swing.border.EmptyBorder(4, 4, 4, 4));
            host.add(shot.refs.pluginSettingsPage, java.awt.BorderLayout.CENTER);
            host.setSize(ShellDimensions.DEFAULT_WIDTH, 600);
            host.addNotify();
            for (int i = 0; i < 3; i++) {
                host.validate();
            }
            write(out, "core-plugin-settings.png",
                    WindowChrome.renderOffscreen(host, ShellDimensions.DEFAULT_WIDTH, 600, ClassicBevel.FACE));
        });
    }

    @Test
    public void tools() throws Exception {
        Path out = outDir();
        Assume.assumeNotNull(out);
        write(out, "core-tools.png", HudVisualShots.tools(560, 500));
    }

    @Test
    public void about() throws Exception {
        Path out = outDir();
        Assume.assumeNotNull(out);
        edt(() -> {
            AboutPanel about = new AboutPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13), s -> { });
            int w = 520;
            int h = Math.max(360, about.getPreferredSize().height + 20);
            write(out, "core-about.png", render(about, w, h));
        });
    }

    @Test
    public void coreStateListSelected() throws Exception {
        Path out = outDir();
        Assume.assumeNotNull(out);
        edt(() -> {
            write(out, "core-history-selected-fail.png", render(Issue1557ShotsTest.historyPanel(1), 420, 150));
            write(out, "core-list-selected-success.png",
                    render(Issue1557ShotsTest.listPanel("狀態清單：選取「正常」", 0), 300, 130));
        });
    }

    private static BufferedImage render(JComponent c, int w, int h) {
        c.setSize(w, h);
        return WindowChrome.renderOffscreen(c, w, h, ClassicBevel.FACE);
    }

    private static String entry(String id, String name, String version, String notes, String sha) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"version\":\"" + version
                + "\",\"minCoreVersion\":\"4.0.0\",\"apiVersion\":2,\"url\":\"https://example.test/"
                + id + "-" + version + ".jar\",\"sha256\":\"" + sha + "\",\"size\":100"
                + (notes == null ? "" : ",\"notes\":" + new com.google.gson.Gson().toJson(notes)) + "}";
    }
}
