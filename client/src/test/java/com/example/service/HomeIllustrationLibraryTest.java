package com.example.service;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class HomeIllustrationLibraryTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String BASE = "https://example.test";

    /** 假伺服器：網址 → 內容，並記錄被要求過的網址。 */
    private static final class FakeServer implements HomeIllustrationLibrary.Fetcher {
        final Map<String, byte[]> files = new HashMap<>();
        final List<String> requested = new ArrayList<>();

        @Override
        public byte[] get(URI uri, long maxBytes) throws IOException {
            requested.add(uri.toString());
            byte[] data = files.get(uri.toString());
            if (data == null) {
                throw new IOException("404");
            }
            return data;
        }
    }

    private static FakeServer server(String... ids) throws IOException {
        FakeServer s = new FakeServer();
        StringBuilder json = new StringBuilder("{\"illustrations\":[");
        for (int i = 0; i < ids.length; i++) {
            byte[] img = ("img-" + ids[i]).getBytes(StandardCharsets.UTF_8);
            byte[] thumb = ("thumb-" + ids[i]).getBytes(StandardCharsets.UTF_8);
            s.files.put(BASE + "/syshelper/illustrations/" + ids[i] + ".jpg", img);
            s.files.put(BASE + "/syshelper/illustrations/" + ids[i] + "-thumb.jpg", thumb);
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"id\":\"").append(ids[i]).append("\",\"title\":\"圖").append(i)
                    .append("\",\"url\":\"/syshelper/illustrations/").append(ids[i]).append(".jpg\",")
                    .append("\"size\":").append(img.length).append(",\"sha256\":\"")
                    .append(HomeIllustrationLibrary.sha256(img)).append("\",")
                    .append("\"thumbUrl\":\"/syshelper/illustrations/").append(ids[i]).append("-thumb.jpg\",")
                    .append("\"thumbSha256\":\"").append(HomeIllustrationLibrary.sha256(thumb)).append("\"}");
        }
        json.append("]}");
        s.files.put(BASE + HomeIllustrationLibrary.MANIFEST_PATH, json.toString().getBytes(StandardCharsets.UTF_8));
        return s;
    }

    @Test
    public void manifestDownloadAndDelete() throws Exception {
        Path dir = tmp.newFolder("lib").toPath();
        HomeIllustrationLibrary lib = new HomeIllustrationLibrary(dir);
        FakeServer s = server("h", "new-1");
        List<HomeIllustrationLibrary.Entry> entries = lib.fetchManifest(BASE + "/", s);
        assertEquals(2, entries.size());
        assertEquals(BASE + "/syshelper/illustrations/h.jpg", entries.get(0).url);
        assertEquals(2, lib.cachedManifest().size());
        assertTrue(lib.downloaded().isEmpty());

        lib.download(entries.get(1), s);
        assertTrue(lib.isDownloaded("new-1"));
        assertArrayEquals("img-new-1".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(lib.imageFile("new-1")));

        assertNotNull(lib.thumbnail(entries.get(0), s));
        int before = s.requested.size();
        assertNotNull("第二次讀快取，不再連網", lib.thumbnail(entries.get(0), null));
        assertEquals(before, s.requested.size());

        lib.delete("new-1");
        assertFalse(lib.isDownloaded("new-1"));
        assertFalse(Files.exists(lib.imageFile("new-1")));
    }

    @Test
    public void rejectsTamperedDownload() throws Exception {
        HomeIllustrationLibrary lib = new HomeIllustrationLibrary(tmp.newFolder("lib").toPath());
        FakeServer s = server("h");
        HomeIllustrationLibrary.Entry e = lib.fetchManifest(BASE, s).get(0);
        s.files.put(e.url, "evil-xx".getBytes(StandardCharsets.UTF_8));
        try {
            lib.download(e, s);
            fail("校驗不符要拒絕");
        } catch (IOException expected) {
            // ok
        }
        assertFalse(lib.isDownloaded("h"));
        assertFalse(Files.exists(lib.imageFile("h")));
    }

    @Test
    public void manifestSkipsUnsafeIds() {
        List<HomeIllustrationLibrary.Entry> list = HomeIllustrationLibrary.parseManifest(
                "{\"illustrations\":[{\"id\":\"../etc\"},{\"id\":\"ok-1\",\"url\":\"/x.jpg\"}]}", BASE);
        assertEquals(1, list.size());
        assertEquals("ok-1", list.get(0).id);
    }

    @Test
    public void existingUserMigrationDownloadsFormerBuiltInsOnce() throws Exception {
        HomeIllustrationLibrary lib = new HomeIllustrationLibrary(tmp.newFolder("lib").toPath());
        assertTrue(lib.migrateFromBuiltIn(true));
        assertFalse("只轉移一次", lib.migrateFromBuiltIn(true));
        assertEquals(4, lib.pending().size());
        // 伺服器上只剩 h 與 r2-2：其他兩個放棄，不會一直重試
        FakeServer s = server("h", "r2-2", "extra");
        assertEquals(2, lib.downloadPending(BASE, s, msg -> { }));
        assertTrue(lib.isDownloaded("h"));
        assertTrue(lib.isDownloaded("r2-2"));
        assertFalse("沒勾的不下載", lib.isDownloaded("extra"));
        assertTrue(lib.pending().isEmpty());
    }

    @Test
    public void freshInstallDownloadsNothing() throws Exception {
        HomeIllustrationLibrary lib = new HomeIllustrationLibrary(tmp.newFolder("lib").toPath());
        assertFalse(lib.migrateFromBuiltIn(false));
        assertTrue(lib.pending().isEmpty());
        FakeServer s = server("h");
        assertEquals(0, lib.downloadPending(BASE, s, msg -> { }));
        assertTrue("沒有待下載就不連網", s.requested.isEmpty());
    }

    @Test
    public void offlinePendingStaysForNextLaunch() throws Exception {
        HomeIllustrationLibrary lib = new HomeIllustrationLibrary(tmp.newFolder("lib").toPath());
        lib.migrateFromBuiltIn(true);
        assertEquals(0, lib.downloadPending(BASE, new FakeServer(), msg -> { }));
        assertEquals(4, lib.pending().size());
    }
}
