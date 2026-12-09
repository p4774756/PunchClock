package com.example.plugin.quote;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1581 行情改用外掛 API v5：自選清單與台股名單快取搬進外掛資料夾，舊資料保留。 */
public class QuoteApiV5MigrationTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void watchlistLivesInPluginSettings() throws Exception {
        Path dir = tmp.newFolder("quote").toPath();
        PluginSettings settings = PluginSettings.inDir(dir);
        // 這台機器沒有舊資料：先記成已搬過，避免讀到真的 java.util.prefs
        settings.adoptOnce("prefs", Map::of);
        Watchlist w = new Watchlist(settings);
        assertTrue(w.add("2330.TW"));
        assertTrue(w.add("AAPL"));
        assertEquals(Arrays.asList("2330.TW", "AAPL"), new Watchlist(PluginSettings.inDir(dir)).list());
    }

    @Test
    public void oldPreferenceListIsCopiedOnceWithoutTouchingOldStore() throws Exception {
        Path dir = tmp.newFolder("quote2").toPath();
        PluginSettings settings = PluginSettings.inDir(dir);
        assertTrue(settings.adoptOnce("prefs", () -> Map.of(Watchlist.KEY, "2330.TW\n6488.TWO")));
        assertEquals(Arrays.asList("2330.TW", "6488.TWO"), new Watchlist(settings).list());
        // 再開一次不會重搬、不會覆蓋使用者之後的修改
        Watchlist w = new Watchlist(PluginSettings.inDir(dir));
        w.remove("2330.TW");
        assertFalse(PluginSettings.inDir(dir).adoptOnce("prefs", () -> Map.of(Watchlist.KEY, "X")));
        assertEquals(Arrays.asList("6488.TWO"), new Watchlist(PluginSettings.inDir(dir)).list());
    }

    @Test
    public void nameCacheIsCopiedIntoDataDirAndOldFileKept() throws Exception {
        Path legacy = tmp.newFile("quote-tw-names.tsv").toPath();
        Files.write(legacy, "2330\t台積電\n".getBytes(StandardCharsets.UTF_8));
        Path data = tmp.newFolder("data").toPath();
        Path cache = DefaultNameSearch.adoptCache(data, legacy);
        assertEquals(data.resolve(DefaultNameSearch.CACHE_FILE), cache);
        assertEquals("2330\t台積電\n", new String(Files.readAllBytes(cache), StandardCharsets.UTF_8));
        assertTrue(Files.exists(legacy));
        // 沒有舊檔也沒關係
        Path fresh = DefaultNameSearch.adoptCache(tmp.newFolder("fresh").toPath(), tmp.getRoot().toPath().resolve("none"));
        assertFalse(Files.exists(fresh));
    }
}
