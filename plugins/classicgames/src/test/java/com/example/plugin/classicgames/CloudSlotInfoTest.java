package com.example.plugin.classicgames;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * #1709 雲端存檔槽資訊：選單顯示「存檔一（12/11 16:44 · 2 檔）」「存檔二（空）」、選中槽位下方一行摘要，
 * 上傳／下載後立即更新，離線或讀取中維持原本的「存檔一」，舊存檔（沒有檔名資料）至少顯示時間與大小；
 * 以及正常與窄視窗截圖（target/shots-1709；有 /workspace/screenshots-1709 時也寫一份）。
 */
public class CloudSlotInfoTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final long NOW = ZonedDateTime.of(2026, 12, 11, 17, 0, 0, 0, TAIPEI).toInstant().toEpochMilli();
    private static final long T1644 = ZonedDateTime.of(2026, 12, 11, 16, 44, 30, 0, TAIPEI).toInstant().toEpochMilli();
    private static final long T0930 = ZonedDateTime.of(2026, 12, 9, 9, 30, 0, 0, TAIPEI).toInstant().toEpochMilli();

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static <T> T onEdt(Callable<T> c) throws Exception {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                out.set(c.call());
            } catch (Exception e) {
                err.set(e);
            }
        });
        if (err.get() != null) {
            throw err.get();
        }
        return out.get();
    }

    // ---- 純文字格式 ----

    @Test
    public void labelsAndSummaryFormatting() {
        SlotInfo two = SlotInfo.of(T1644, 18 * 1024, Arrays.asList("single_0.sv", "single_1.sv"));
        assertEquals("存檔一（12/11 16:44 · 2 檔）", SlotInfo.label("存檔一", two, TAIPEI, NOW));
        assertEquals("存檔二（空）", SlotInfo.label("存檔二", SlotInfo.EMPTY, TAIPEI, NOW));
        assertEquals("不知道時維持原樣", "存檔三", SlotInfo.label("存檔三", null, TAIPEI, NOW));
        assertEquals("最後更新 12/11 16:44 · 18 KB · single_0.sv、single_1.sv", SlotInfo.summary(two, TAIPEI, NOW));
        assertEquals(SlotInfo.EMPTY_TEXT, SlotInfo.summary(SlotInfo.EMPTY, TAIPEI, NOW));

        SlotInfo old = SlotInfo.of(T0930, 2048, null);
        assertEquals("舊存檔沒有檔名資料：顯示大小", "存檔四（12/09 09:30 · 2 KB）", SlotInfo.label("存檔四", old, TAIPEI, NOW));
        assertEquals("最後更新 12/09 09:30 · 2 KB", SlotInfo.summary(old, TAIPEI, NOW));

        SlotInfo many = SlotInfo.of(T1644, 3 * 1048576L, Arrays.asList("Player0/Quick/QuickSave000001.sav",
                "Player0/Quick/QuickSave000002.sav", "Player0/Auto/AutoSave.sav", "Player0/x.sav", "Player0/y.sav"));
        assertEquals("最後更新 12/11 16:44 · 3.0 MB · QuickSave000001.sav、QuickSave000002.sav 等 5 個檔",
                SlotInfo.summary(many, TAIPEI, NOW));
        assertEquals("存檔一（12/11 16:44 · 5 檔）", SlotInfo.label("存檔一", many, TAIPEI, NOW));

        assertEquals("跨年份要顯示年份", "2025/12/31 23:59",
                SlotInfo.timeText(ZonedDateTime.of(2025, 12, 31, 23, 59, 0, 0, TAIPEI).toInstant().toEpochMilli(),
                        TAIPEI, NOW));
        assertEquals("1 B", SlotInfo.sizeText(1));
        assertEquals("至少 1 KB", "1 KB", SlotInfo.sizeText(1100));
    }

    @Test
    public void zipNamesReadsOnlyGameSaves() throws Exception {
        byte[] zip = TestSupport.zip(new String[] {"b.sv", "a.sv", "x.exe"},
                new byte[][] {{1}, {2}, {3}});
        assertEquals(Arrays.asList("a.sv", "b.sv"), SlotInfo.zipNames(zip, n -> n.endsWith(".sv")));
        assertTrue(SlotInfo.zipNames("not a zip".getBytes(), n -> true).isEmpty());
        assertTrue(SlotInfo.zipNames(null, n -> true).isEmpty());
    }

    // ---- 面板 ----

    /** 可以先暫停的背景執行（模擬「還在讀取」）。 */
    static final class Manual implements ClassicGamesPanel.Background {
        final List<Runnable> queue = new ArrayList<>();
        boolean paused;

        @Override
        public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
            Runnable r = () -> TestSupport.SYNC.run(work, onDone, onError);
            if (paused) {
                queue.add(r);
            } else {
                r.run();
            }
        }

        void drain() {
            while (!queue.isEmpty()) {
                queue.remove(0).run();
            }
        }
    }

    final class Rig {
        final Path dataDir;
        final Path root;
        final PluginSettings settings;
        final TestSupport.FakeNet net = new TestSupport.FakeNet();
        final TestSupport.FakeRunner runner = new TestSupport.FakeRunner();
        final TestSupport.FakeLauncher launcher = new TestSupport.FakeLauncher();
        final TestSupport.FakeRemote remote = new TestSupport.FakeRemote();
        final Manual bg = new Manual();
        final List<String> logs = new ArrayList<>();
        final EngineInstaller installer;
        ClassicGamesPanel panel;
        int opens;

        Rig() throws Exception {
            dataDir = tmp.newFolder("plugins-data", "classicgames").toPath();
            root = tmp.getRoot().toPath().resolve("classic-games");
            settings = PluginSettings.inDir(dataDir);
            installer = new EngineInstaller(root, Platform.MAC_X64, net, runner);
        }

        /** 雲端資料備好之後才開面板（開面板就會讀槽位資訊）。 */
        ClassicGamesPanel open(boolean serious) throws Exception {
            Path libs = tmp.newFolder("libs" + (opens++)).toPath();
            for (String n : SeriousSamGame.MAC_LIBS.keySet()) {
                Files.write(libs.resolve(n), new byte[] {1});
            }
            List<NativeGameDescriptor> games = List.of(new DevilutionXGame(), new SeriousSamGame(List.of(libs)));
            panel = onEdt(() -> {
                ClassicGamesPanel p = new ClassicGamesPanel(dataDir, settings, logs::add, bg, remote, installer, net,
                        runner, launcher, games);
                p.zone = TAIPEI;
                p.clock = () -> NOW;
                p.refresh(); // 建構時用的是系統時區，換成固定時區後重畫摘要
                if (serious) {
                    p.gameList.setSelectedIndex(1);
                }
                return p;
            });
            return panel;
        }

        /** 選單第 i 項實際畫出來的文字（走 renderer）。 */
        String shown(int i) {
            Component c = panel.profileBox.getRenderer().getListCellRendererComponent(
                    new javax.swing.JList<>(), panel.profileBox.getItemAt(i), i, false, false);
            return ((JLabel) c).getText();
        }
    }

    private static byte[] diabloZip() throws IOException {
        return TestSupport.zip(new String[] {"single_0.sv", "single_1.sv"}, new byte[][] {"a".getBytes(), "b".getBytes()});
    }

    @Test
    public void dropdownShowsFilledAndEmptySlotsAndSummaryForSelected() throws Exception {
        Rig r = new Rig();
        r.remote.store.put("default/native-devilutionx", diabloZip());
        r.remote.times.put("default/native-devilutionx", T1644);
        r.remote.store.put("slot-3/native-devilutionx", TestSupport.zip(new String[] {"single_0.sv"},
                new byte[][] {new byte[5000]}));
        r.remote.times.put("slot-3/native-devilutionx", T0930);
        ClassicGamesPanel p = r.open(false);
        onEdt(() -> {
            assertEquals("存檔一（12/11 16:44 · 2 檔）", p.slotLabel(0));
            assertEquals("存檔二（空）", p.slotLabel(1));
            assertEquals("存檔三（12/09 09:30 · 1 檔）", p.slotLabel(2));
            assertEquals("存檔四（空）", p.slotLabel(3));
            assertEquals("最後更新 12/11 16:44 · " + SlotInfo.sizeText(r.remote.store.get("default/native-devilutionx").length)
                    + " · single_0.sv、single_1.sv", p.slotSummaryText());
            assertTrue(p.slotSummary.isVisible());
            assertEquals("選單項目的實際文字", "存檔二（空）", r.shown(1));
            assertEquals("選單本身的資料值不變", "存檔二", p.profileBox.getItemAt(1));
            p.profileBox.setSelectedIndex(1);
            assertEquals(SlotInfo.EMPTY_TEXT, p.slotSummaryText());
            p.profileBox.setSelectedIndex(2);
            assertTrue(p.slotSummaryText(), p.slotSummaryText().contains("12/09 09:30 · ") && p.slotSummaryText().endsWith("single_0.sv"));
            return null;
        });
    }

    @Test
    public void oldSaveWithoutNamesShowsSizeThenFillsNamesInBackgroundAndCachesThem() throws Exception {
        Rig r = new Rig();
        r.remote.store.put("default/native-devilutionx", diabloZip());
        r.remote.times.put("default/native-devilutionx", T1644);
        r.bg.paused = true;
        ClassicGamesPanel p = r.open(false);
        onEdt(() -> {
            assertEquals("讀取中維持原本標籤", "存檔一", p.slotLabel(0));
            assertEquals("存檔二", p.slotLabel(1));
            assertEquals(ClassicGamesPanel.SLOT_LOADING_TEXT, p.slotSummaryText());
            assertTrue("讀取中也能選槽、按鈕照常可用", p.profileBox.isEnabled() && p.uploadButton.isEnabled());
            return null;
        });
        // 第一段：只有摘要（時間、大小），檔名還沒讀到
        Runnable first = r.bg.queue.remove(0);
        r.bg.paused = true;
        onEdt(() -> {
            first.run();
            return null;
        });
        onEdt(() -> {
            assertEquals("存檔一（12/11 16:44 · "
                    + SlotInfo.sizeText(r.remote.store.get("default/native-devilutionx").length) + "）", p.slotLabel(0));
            assertEquals("存檔二（空）", p.slotLabel(1));
            return null;
        });
        // 第二段：背景補讀檔名
        r.bg.paused = false;
        onEdt(() -> {
            r.bg.drain();
            return null;
        });
        onEdt(() -> {
            assertEquals("存檔一（12/11 16:44 · 2 檔）", p.slotLabel(0));
            return null;
        });
        assertEquals(1, r.remote.downloads);
        assertTrue("檔名已快取", r.settings.getString("cloud.names.default/native-devilutionx", "").contains("single_1.sv"));

        // 重開面板：同一份存檔不再下載
        r.bg.paused = false;
        ClassicGamesPanel p2 = r.open(false);
        onEdt(() -> {
            assertEquals("存檔一（12/11 16:44 · 2 檔）", p2.slotLabel(0));
            return null;
        });
        assertEquals("用快取，不再下載", 1, r.remote.downloads);
    }

    @Test
    public void unreadableOldSaveStillShowsTimeAndSize() throws Exception {
        Rig r = new Rig();
        r.remote.store.put("default/native-devilutionx", new byte[3000]); // 不是 ZIP：讀不出檔名
        r.remote.times.put("default/native-devilutionx", T0930);
        ClassicGamesPanel p = r.open(false);
        onEdt(() -> {
            assertEquals("存檔一（12/09 09:30 · 3 KB）", p.slotLabel(0));
            assertEquals("最後更新 12/09 09:30 · 3 KB", p.slotSummaryText());
            return null;
        });
    }

    @Test
    public void offlineKeepsPlainLabelsAndRetriesOnSlotChange() throws Exception {
        Rig r = new Rig();
        r.remote.store.put("slot-2/native-devilutionx", diabloZip());
        r.remote.offline = true;
        ClassicGamesPanel p = r.open(false);
        onEdt(() -> {
            for (int i = 0; i < 4; i++) {
                assertEquals(ClassicGamesPanel.SLOT_LABELS[i], p.slotLabel(i));
            }
            assertEquals(ClassicGamesPanel.SLOT_FAILED_TEXT, p.slotSummaryText());
            assertTrue(p.uploadButton.isEnabled());
            r.remote.offline = false;
            p.profileBox.setSelectedIndex(1); // 換槽時再試一次
            assertTrue(p.slotLabel(1), p.slotLabel(1).startsWith("存檔二（"));
            assertTrue(p.slotSummaryText(), p.slotSummaryText().contains("single_0.sv"));
            assertTrue(p.slotLabel(0), p.slotLabel(0).equals("存檔一（空）"));
            return null;
        });
    }

    @Test
    public void cloudOffHidesSummary() throws Exception {
        Rig r = new Rig();
        Path dataDir = tmp.newFolder("off").toPath();
        ClassicGamesPanel p = onEdt(() -> new ClassicGamesPanel(dataDir, PluginSettings.inDir(dataDir), s -> { },
                TestSupport.SYNC, SaveRemote.NONE, r.installer, r.net, r.runner, r.launcher, GameRegistry.all()));
        onEdt(() -> {
            assertFalse(p.slotSummary.isVisible());
            assertEquals("存檔一", p.slotLabel(0));
            assertNull(p.slotTip(0));
            return null;
        });
    }

    @Test
    public void uploadAndPullRefreshLabelsImmediately() throws Exception {
        Rig r = new Rig();
        Path saves = r.root.resolve("devilutionx/saves");
        Files.createDirectories(saves);
        Files.write(saves.resolve("single_0.sv"), "mine".getBytes());
        Files.write(saves.resolve("hero.sv"), "mine2".getBytes());
        r.remote.times.put("upload", T1644);
        ClassicGamesPanel p = r.open(false);
        onEdt(() -> {
            assertEquals("存檔一（空）", p.slotLabel(0));
            assertEquals(SlotInfo.EMPTY_TEXT, p.slotSummaryText());
            p.upload(false);
            assertEquals("上傳後立刻更新", "存檔一（12/11 16:44 · 2 檔）", p.slotLabel(0));
            assertEquals("最後更新 12/11 16:44 · "
                    + SlotInfo.sizeText(r.remote.store.get("default/native-devilutionx").length)
                    + " · hero.sv、single_0.sv", p.slotSummaryText());
            assertEquals("其他槽不受影響", "存檔二（空）", p.slotLabel(1));

            // 另一台電腦更新了「存檔二」；本機下載它
            return null;
        });
        r.remote.store.put("slot-2/native-devilutionx", TestSupport.zip(new String[] {"single_0.sv", "x.sv", "y.sv"},
                new byte[][] {"1".getBytes(), "2".getBytes(), "3".getBytes()}));
        r.remote.times.put("slot-2/native-devilutionx", T0930);
        onEdt(() -> {
            // 雲端是另一台電腦改的：還沒重讀前選單不變（下載或換遊戲時才會重讀）
            assertEquals("存檔二（空）", p.slotLabel(1));
            p.profileBox.setSelectedIndex(1);
            p.pull();
            assertTrue(p.statusText(), p.statusText().contains("還原"));
            assertEquals("下載後立即重讀", "存檔二（12/09 09:30 · 3 檔）", p.slotLabel(1));
            assertTrue(p.slotSummaryText(), p.slotSummaryText().contains("single_0.sv、x.sv 等 3 個檔"));
            return null;
        });
    }

    @Test
    public void autoUploadOnGameExitRefreshesLabel() throws Exception {
        Rig r = new Rig();
        Path saves = r.root.resolve("devilutionx/saves");
        Files.createDirectories(saves);
        r.remote.times.put("upload", T1644);
        ClassicGamesPanel p = r.open(false);
        Path bin = r.root.resolve("devilutionx/engine/devilutionx.app/Contents/MacOS/devilutionx");
        Files.createDirectories(bin.getParent());
        Files.write(bin, new byte[] {1});
        Files.write(r.root.resolve("devilutionx/engine/.engine.properties"), "version=1.5.5\n".getBytes());
        Path spawn = TestSupport.mpq(r.root.resolve("devilutionx/data/spawn.mpq"), 2 * 1024 * 1024);
        onEdt(() -> {
            p.setData(spawn);
            p.start();
            return null;
        });
        Files.write(saves.resolve("spawn_0.sv"), "lvl1".getBytes());
        r.launcher.last.exit(0);
        for (int i = 0; i < 200 && onEdt(() -> p.isRunning()); i++) {
            Thread.sleep(10);
        }
        onEdt(() -> {
            assertEquals("存檔一（12/11 16:44 · 1 檔）", p.slotLabel(0));
            return null;
        });
    }

    @Test
    public void seriousSamUsesPerEditionSlotAndShowsNestedFileNames() throws Exception {
        Rig r = new Rig();
        r.remote.store.put("default/native-serioussam-tfe", TestSupport.zip(
                new String[] {"Player0/Quick/QuickSave000001.sav", "Player0/Quick/QuickSave000002.sav",
                        "Player0/Auto/AutoSave.sav"}, new byte[][] {{1}, {2}, {3}}));
        r.remote.times.put("default/native-serioussam-tfe", T1644);
        r.remote.store.put("default/native-serioussam-tse", TestSupport.zip(new String[] {"Player0/Auto/AutoSave.sav"},
                new byte[][] {{1}}));
        r.remote.times.put("default/native-serioussam-tse", T0930);
        ClassicGamesPanel p = r.open(true);
        Path tfe = TestSupport.samData(tmp.newFolder("Serious Sam Classic The First Encounter").toPath(), "tfe");
        onEdt(() -> {
            assertEquals("版本還不確定：維持原樣", "存檔一", p.slotLabel(0));
            assertFalse("不知道是哪一代時不顯示摘要", p.slotSummary.isVisible());
            p.setData(tfe);
            assertEquals("存檔一（12/11 16:44 · 3 檔）", p.slotLabel(0));
            assertTrue(p.slotSummaryText(), p.slotSummaryText().endsWith("AutoSave.sav、QuickSave000001.sav 等 3 個檔"));
            assertEquals("存檔二（空）", p.slotLabel(1));
            return null;
        });
    }

    // ---- 截圖 ----

    @Test
    public void screenshotsNormalAndNarrow() throws Exception {
        Rig r = new Rig();
        r.remote.store.put("default/native-serioussam-tfe", TestSupport.zip(
                new String[] {"Player0/Quick/QuickSave000001.sav", "Player0/Quick/QuickSave000002.sav",
                        "Player0/Auto/AutoSave.sav"}, new byte[][] {new byte[9000], {2}, {3}}));
        r.remote.times.put("default/native-serioussam-tfe", T1644);
        r.remote.store.put("slot-3/native-serioussam-tfe", new byte[20000]); // 舊存檔：只有時間與大小
        r.remote.times.put("slot-3/native-serioussam-tfe", T0930);
        ClassicGamesPanel p = r.open(true);
        Path tfe = TestSupport.samData(tmp.newFolder("Serious Sam Classic The First Encounter").toPath(), "tfe");
        onEdt(() -> {
            p.setData(tfe);
            BufferedImage wide = settle(p, 960, 600);
            ClassicGamesPanelTest.assertInside(p, p);
            shot(wide, "slots-normal.png");
            BufferedImage narrow = settle(p, 520, 680);
            ClassicGamesPanelTest.assertInside(p, p);
            assertTrue("窄寬度摘要不超出面板", p.slotSummary.getWidth() <= 520);
            shot(narrow, "slots-narrow.png");
            p.profileBox.setSelectedIndex(2);
            shot(settle(p, 520, 680), "slots-narrow-old-save.png");
            p.profileBox.setSelectedIndex(1);
            shot(settle(p, 520, 680), "slots-narrow-empty.png");

            // 展開選單長相：四個項目實際畫出來的文字
            p.profileBox.setSelectedIndex(0);
            javax.swing.JList<String> list = new javax.swing.JList<>(new String[] {"存檔一", "存檔二", "存檔三", "存檔四"});
            list.setCellRenderer(p.profileBox.getRenderer());
            list.setSelectedIndex(0);
            shot(ClassicGamesPanelTest.render(list, 300, 90), "slots-dropdown-items.png");

            // 更窄的視窗：摘要折成兩行，不截斷
            BufferedImage tight = settle(p, 380, 760);
            ClassicGamesPanelTest.assertInside(p, p);
            shot(tight, "slots-tight.png");
            return null;
        });
    }

    private static void invalidateAll(java.awt.Container c) {
        c.invalidate(); // 模擬 revalidate：清掉 BoxLayout 的尺寸快取
        for (Component k : c.getComponents()) {
            if (k instanceof java.awt.Container) {
                invalidateAll((java.awt.Container) k);
            }
        }
    }

    /** 像真的視窗一樣反覆排版直到折行高度穩定，再截圖。 */
    private static BufferedImage settle(java.awt.Container p, int w, int h) {
        BufferedImage img = null;
        for (int k = 0; k < 5; k++) {
            invalidateAll(p);
            img = ClassicGamesPanelTest.render(p, w, h);
        }
        return img;
    }

    private static void shot(BufferedImage img, String name) throws IOException {
        List<Path> dirs = new ArrayList<>();
        dirs.add(Paths.get("target", "shots-1709"));
        Path keep = Paths.get("/workspace/screenshots-1709");
        if (Files.isDirectory(keep)) {
            dirs.add(keep);
        }
        for (Path d : dirs) {
            Files.createDirectories(d);
            ImageIO.write(img, "png", d.resolve(name).toFile());
        }
    }
}
