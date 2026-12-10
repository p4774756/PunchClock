package com.example.plugin.doom;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1644 WAD 判斷與 Freedoom 下載：驗 sha256、取出 WAD、進度、取消與失敗都不留半個檔。 */
public class WadAndDownloadTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private HttpServer server;

    @After
    public void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    static byte[] fakeWad(String magic, int size) {
        byte[] b = new byte[size];
        System.arraycopy(magic.getBytes(StandardCharsets.US_ASCII), 0, b, 0, 4);
        for (int i = 12; i < size; i++) {
            b[i] = (byte) i;
        }
        return b;
    }

    private static byte[] zip(byte[] wad) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bytes)) {
            z.putNextEntry(new ZipEntry("freedoom-0.13.0/"));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("freedoom-0.13.0/COPYING.txt"));
            z.write("BSD".getBytes(StandardCharsets.US_ASCII));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("freedoom-0.13.0/freedoom1.wad"));
            z.write(wad);
            z.closeEntry();
        }
        return bytes.toByteArray();
    }

    private URI serve(byte[] body, int delayMsPerChunk) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/f.zip", ex -> {
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream out = ex.getResponseBody()) {
                for (int i = 0; i < body.length; i += 8192) {
                    out.write(body, i, Math.min(8192, body.length - i));
                    out.flush();
                    if (delayMsPerChunk > 0) {
                        try {
                            Thread.sleep(delayMsPerChunk);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }
            } catch (java.io.IOException ignored) {
                // 用戶端取消
            }
        });
        server.start();
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/f.zip");
    }

    private static String sha(byte[] b) throws Exception {
        return FreedoomDownloader.hex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    @Test
    public void detectsIwadPwadAndGarbage() throws Exception {
        Path iwad = folder.newFile("a.wad").toPath();
        Files.write(iwad, fakeWad("IWAD", 64));
        Path pwad = folder.newFile("b.wad").toPath();
        Files.write(pwad, fakeWad("PWAD", 64));
        Path junk = folder.newFile("c.wad").toPath();
        Files.write(junk, "hello world, not a wad".getBytes(StandardCharsets.US_ASCII));
        assertEquals(WadFiles.Kind.IWAD, WadFiles.kind(iwad));
        assertEquals(WadFiles.Kind.PWAD, WadFiles.kind(pwad));
        assertEquals(WadFiles.Kind.INVALID, WadFiles.kind(junk));
        assertEquals(WadFiles.Kind.INVALID, WadFiles.kind(folder.getRoot().toPath().resolve("missing.wad")));
    }

    @Test
    public void downloadsVerifiesAndExtractsWithProgress() throws Exception {
        byte[] wad = fakeWad("IWAD", 300_000);
        byte[] body = zip(wad);
        URI uri = serve(body, 0);
        FreedoomDownloader d = new FreedoomDownloader(uri, sha(body), HttpClient.newHttpClient());
        Path target = WadFiles.freedoom(folder.getRoot().toPath());
        AtomicLong last = new AtomicLong();
        d.download(target, (done, total) -> {
            assertTrue(done >= last.get());
            last.set(done);
            assertEquals(body.length, total);
        });
        assertEquals(body.length, last.get());
        assertArrayEquals(wad, Files.readAllBytes(target));
        assertTrue(Files.exists(target.resolveSibling("freedoom-COPYING.txt")));
        try (java.util.stream.Stream<Path> s = Files.list(target.getParent())) {
            assertFalse("不留 .part", s.anyMatch(p -> p.toString().endsWith(".part")));
        }
    }

    @Test
    public void checksumMismatchLeavesNothing() throws Exception {
        byte[] body = zip(fakeWad("IWAD", 1000));
        URI uri = serve(body, 0);
        FreedoomDownloader d = new FreedoomDownloader(uri, "00", HttpClient.newHttpClient());
        Path target = WadFiles.freedoom(folder.getRoot().toPath());
        try {
            d.download(target, null);
            fail("校驗不符要失敗");
        } catch (java.io.IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("sha256"));
        }
        assertFalse(Files.exists(target));
        try (java.util.stream.Stream<Path> s = Files.list(target.getParent())) {
            assertEquals(0, s.filter(p -> p.toString().endsWith(".part")).count());
        }
    }

    @Test
    public void cancelStopsMidwayAndCleansUp() throws Exception {
        byte[] wad = fakeWad("IWAD", 400_000);
        new java.util.Random(1644).nextBytes(wad);
        System.arraycopy("IWAD".getBytes(StandardCharsets.US_ASCII), 0, wad, 0, 4);
        byte[] body = zip(wad); // 亂數內容壓不小，才有機會在中途取消
        assertTrue(body.length > 300_000);
        URI uri = serve(body, 30);
        FreedoomDownloader d = new FreedoomDownloader(uri, sha(body), HttpClient.newHttpClient());
        Path target = WadFiles.freedoom(folder.getRoot().toPath());
        try {
            d.download(target, (done, total) -> {
                if (done > 40_000) {
                    d.cancel();
                }
            });
            fail("取消要丟 Cancelled");
        } catch (FreedoomDownloader.Cancelled expected) {
            // ok
        }
        assertFalse(Files.exists(target));
        try (java.util.stream.Stream<Path> s = Files.list(target.getParent())) {
            assertEquals(0, s.filter(p -> p.toString().endsWith(".part")).count());
        }
    }

    @Test
    public void officialSourceIsFreedoomGithubRelease() {
        assertTrue(FreedoomDownloader.URL.startsWith("https://github.com/freedoom/freedoom/releases/download/"));
        assertEquals(64, FreedoomDownloader.SHA256.length());
    }
}
