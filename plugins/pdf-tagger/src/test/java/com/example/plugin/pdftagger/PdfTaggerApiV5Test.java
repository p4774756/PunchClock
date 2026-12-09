package com.example.plugin.pdftagger;

import com.example.plugin.BackgroundTask;
import com.example.plugin.PluginBackground;
import com.example.plugin.PluginContext;
import com.example.plugin.PluginDescriptor;
import com.example.plugin.PluginSettings;
import com.example.plugin.PluginTheme;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Window;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1581 PDF 標籤改用外掛 API v5：設定在外掛資料夾、舊設定帶過來、開啟走背景工作、文字色跟主題。 */
public class PdfTaggerApiV5Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final PluginBackground bg = new PluginBackground("t", 1, s -> { });

    @After
    public void tearDown() {
        bg.shutdown();
    }

    final class Ctx implements PluginContext {
        final Path dir;
        final List<Consumer<PluginTheme>> listeners = new CopyOnWriteArrayList<>();
        final List<String> logs = new CopyOnWriteArrayList<>();
        int background;
        PluginTheme theme = new PluginTheme(new Color(192, 192, 192), Color.BLACK, Color.WHITE,
                new Color(0, 0, 128), Color.WHITE, new Color(64, 64, 64));
        PluginSettings settings;

        Ctx(Path dir) {
            this.dir = dir;
        }

        @Override
        public Window owner() {
            return null;
        }

        @Override
        public void log(String message) {
            logs.add(message);
        }

        @Override
        public void showTab(String tabId) {
        }

        @Override
        public void showCloudSettings() {
        }

        @Override
        public Path dataDir() {
            return dir;
        }

        @Override
        public synchronized PluginSettings settings() {
            if (settings == null) {
                settings = PluginSettings.inDir(dir);
            }
            return settings;
        }

        @Override
        public <T> BackgroundTask runInBackground(Callable<T> work, Consumer<? super T> onDone,
                                                  Consumer<? super Throwable> onError) {
            background++;
            return bg.submit("pdf-tagger", work, onDone, onError);
        }

        @Override
        public PluginTheme theme() {
            return theme;
        }

        @Override
        public void addThemeListener(Consumer<PluginTheme> listener) {
            listeners.add(listener);
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier cond) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            boolean[] ok = new boolean[1];
            SwingUtilities.invokeAndWait(() -> ok[0] = cond.getAsBoolean());
            if (ok[0]) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("等太久");
    }

    @Test
    public void folderIsRememberedInPluginSettings() throws Exception {
        Path data = tmp.newFolder("data").toPath();
        Path pdfs = tmp.newFolder("pdfs").toPath();
        Ctx ctx = new Ctx(data);
        // 已經搬過（不讀這台機器的 java.util.prefs）
        ctx.settings().putBoolean(PluginSettings.MIGRATED_PREFIX + "prefs", true);
        PdfTaggerPanel[] panel = new PdfTaggerPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            panel[0] = new PdfTaggerPanel(u -> { }, ctx::log, () -> ctx.settings().getString(PdfTaggerPanel.PREF_KEY, ""),
                    v -> {
                        try {
                            ctx.settings().putString(PdfTaggerPanel.PREF_KEY, v);
                        } catch (java.io.IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    }, ctx);
            panel[0].setFolder(pdfs, true);
        });
        assertEquals(pdfs.toAbsolutePath().normalize().toString(),
                PluginSettings.inDir(data).getString(PdfTaggerPanel.PREF_KEY, ""));
    }

    @Test
    public void legacyPreferenceIsAdoptedOnceAndKept() throws Exception {
        Path data = tmp.newFolder("legacy").toPath();
        PluginSettings settings = PluginSettings.inDir(data);
        assertTrue(settings.adoptOnce("prefs", () -> Map.of(PdfTaggerPanel.PREF_KEY, "D:/舊資料夾")));
        assertEquals("D:/舊資料夾", PluginSettings.inDir(data).getString(PdfTaggerPanel.PREF_KEY, ""));
    }

    @Test
    public void openEditorRunsInBackgroundAndUpdatesOnEdt() throws Exception {
        Path pdfs = tmp.newFolder("p").toPath();
        Ctx ctx = new Ctx(tmp.newFolder("d2").toPath());
        List<URI> opened = new CopyOnWriteArrayList<>();
        List<Boolean> browseOnEdt = new CopyOnWriteArrayList<>();
        PdfTaggerPanel[] panel = new PdfTaggerPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            panel[0] = new PdfTaggerPanel(u -> {
                browseOnEdt.add(SwingUtilities.isEventDispatchThread());
                opened.add(u);
            }, ctx::log, () -> pdfs.toString(), v -> { }, ctx);
            panel[0].openEditor();
            assertTrue(panel[0].isOpening());
            assertEquals(PdfTaggerPanel.OPENING, panel[0].statusText());
            assertFalse("開啟中不能再按", panel[0].openEnabled());
        });
        waitFor(() -> panel[0].server() != null && !panel[0].isOpening());
        assertEquals(1, ctx.background);
        assertEquals(List.of(false), browseOnEdt);
        assertTrue(opened.get(0).toString().startsWith("http://127.0.0.1:"));
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(panel[0].statusText().contains("只限這台電腦"));
            assertTrue(panel[0].stopEnabled());
            panel[0].stopServer();
        });
    }

    @Test
    public void browseFailureKeepsServerAndShowsMessage() throws Exception {
        Path pdfs = tmp.newFolder("q").toPath();
        Ctx ctx = new Ctx(tmp.newFolder("d3").toPath());
        PdfTaggerPanel[] panel = new PdfTaggerPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            panel[0] = new PdfTaggerPanel(u -> {
                throw new java.io.IOException("沒有瀏覽器");
            }, ctx::log, () -> pdfs.toString(), v -> { }, ctx);
            panel[0].openEditor();
        });
        waitFor(() -> !panel[0].isOpening());
        SwingUtilities.invokeAndWait(() -> {
            assertNotNull(panel[0].server());
            assertTrue(panel[0].statusText(), panel[0].statusText().contains("沒有瀏覽器"));
            panel[0].stopServer();
        });
    }

    @Test
    public void textColoursFollowThemeChanges() throws Exception {
        Ctx ctx = new Ctx(tmp.newFolder("d4").toPath());
        PdfTaggerPanel[] panel = new PdfTaggerPanel[1];
        SwingUtilities.invokeAndWait(() -> panel[0] = new PdfTaggerPanel(u -> { }, ctx::log, () -> "", v -> { }, ctx));
        assertEquals(1, ctx.listeners.size());
        PluginTheme dark = new PluginTheme(new Color(30, 30, 30), new Color(235, 235, 235), Color.BLACK,
                new Color(60, 90, 160), Color.WHITE, new Color(170, 170, 170));
        SwingUtilities.invokeAndWait(() -> {
            ctx.listeners.get(0).accept(dark);
            assertEquals(new Color(170, 170, 170), panel[0].statusColorForTest());
            assertEquals(new Color(235, 235, 235), panel[0].folderColorForTest());
        });
    }

    @Test
    public void manifestRequiresApiFiveAndNewCore() throws Exception {
        PluginDescriptor d;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("META-INF/syshelper-plugin.properties")) {
            d = PluginDescriptor.parse(in);
        }
        assertEquals(5, d.apiVersion());
        assertEquals("4.4.36", d.minCoreVersion());
        assertEquals(5, new PdfTaggerPlugin().apiVersion());
    }
}
