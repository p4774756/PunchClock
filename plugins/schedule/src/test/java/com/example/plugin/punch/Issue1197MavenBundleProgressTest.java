package com.example.plugin.punch;

import com.example.service.*;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1197：走 Maven Central 分段下載（RangeSource）時，要把百分比與 MB 進度回報給 DownloadSession。 */
public class Issue1197MavenBundleProgressTest {

    private static Path buildBundle(long[] expectedCompressedTotal) throws Exception {
        Path zip = Files.createTempFile("driver-bundle-progress-", ".zip");
        byte[] node = new byte[5 * 1024 * 1024 + 123];
        new Random(1197).nextBytes(node);
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("driver/mac/package/cli.js"));
            out.write("console.log('cli');".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("driver/mac/node"));
            out.write(node);
            out.closeEntry();
            out.putNextEntry(new ZipEntry("driver/linux/node"));
            out.write(new byte[]{1, 2, 3});
            out.closeEntry();
        }
        long total = 0;
        try (ZipFile file = new ZipFile(zip.toFile())) {
            for (ZipEntry e : java.util.Collections.list(file.entries())) {
                if (e.getName().startsWith("driver/mac/") && !e.isDirectory()) {
                    total += e.getCompressedSize();
                }
            }
        }
        expectedCompressedTotal[0] = total;
        return zip;
    }

    /** 模擬 HttpRangeSource：每次 read 都是一次獨立的 Range 請求。 */
    private static final class CountingRangeSource implements PlaywrightNodeSupport.RangeSource {
        final PlaywrightNodeSupport.FileRangeSource delegate;
        final List<long[]> reads = new ArrayList<>();

        CountingRangeSource(Path zip) throws IOException {
            this.delegate = new PlaywrightNodeSupport.FileRangeSource(zip);
        }

        @Override
        public long length() throws IOException {
            return delegate.length();
        }

        @Override
        public byte[] read(long startInclusive, long endInclusive) throws IOException {
            reads.add(new long[]{startInclusive, endInclusive});
            return delegate.read(startInclusive, endInclusive);
        }
    }

    @Test
    public void rangeDownloadReportsIncreasingTransferredAndCorrectTotal() throws Exception {
        long[] expected = new long[1];
        Path zip = buildBundle(expected);
        CountingRangeSource source = new CountingRangeSource(zip);
        List<long[]> calls = new ArrayList<>();
        List<String> logs = new ArrayList<>();
        PlaywrightNodeSupport.DownloadSession session = PlaywrightNodeSupport.DownloadSession.of(
                logs::add, (transferred, total) -> calls.add(new long[]{transferred, total}), null);
        Path out = Files.createTempDirectory("driver-progress-out");

        PlaywrightNodeSupport.extractDriverPlatformFromBundle(source, "mac", out, session);

        assertTrue(Files.isRegularFile(out.resolve("node")));
        assertTrue(Files.isRegularFile(out.resolve("package").resolve("cli.js")));
        assertTrue("應多次分段回報：" + calls.size(), calls.size() >= 4);
        assertEquals("第一筆為 0", 0L, calls.get(0)[0]);
        long previous = -1;
        for (long[] call : calls) {
            assertEquals("total 必須是待取檔案壓縮大小總和", expected[0], call[1]);
            assertTrue("transferred 不可倒退 " + call[0] + " < " + previous, call[0] >= previous);
            assertTrue(call[0] <= call[1]);
            previous = call[0];
        }
        long[] last = calls.get(calls.size() - 1);
        assertEquals("最後要回報到 100%", last[1], last[0]);
        long distinctSteps = calls.stream().map(c -> c[0]).distinct().count();
        assertTrue("node 大檔應拆成多段遞增：" + distinctSteps, distinctSteps >= 4);
        assertTrue("應記錄百分比 log：" + logs, logs.stream().anyMatch(l -> l.contains("100%")));
        // 大檔 node 真的被拆成多次 Range 讀取，每段不超過分段大小。
        int chunked = 0;
        for (long[] read : source.reads) {
            long size = read[1] - read[0] + 1;
            if (size == PlaywrightNodeSupport.RANGE_CHUNK_BYTES) {
                chunked++;
            }
            assertTrue(size <= Math.max(PlaywrightNodeSupport.RANGE_CHUNK_BYTES, 65557));
        }
        assertTrue("應有多段 2MiB Range：" + chunked, chunked >= 2);
    }

    @Test
    public void withoutSessionExtractionStillWorks() throws Exception {
        long[] expected = new long[1];
        Path zip = buildBundle(expected);
        Path out = Files.createTempDirectory("driver-progress-nosession");
        PlaywrightNodeSupport.extractDriverPlatformFromBundle(
                new PlaywrightNodeSupport.FileRangeSource(zip), "mac", out);
        assertEquals(5L * 1024 * 1024 + 123, Files.size(out.resolve("node")));
    }

    @Test
    public void cancelDuringRangeDownloadStopsWithCancelledException() throws Exception {
        long[] expected = new long[1];
        Path zip = buildBundle(expected);
        TransferCancel cancel = new TransferCancel();
        List<long[]> calls = new ArrayList<>();
        PlaywrightNodeSupport.DownloadSession session = PlaywrightNodeSupport.DownloadSession.of(
                null, (transferred, total) -> {
                    calls.add(new long[]{transferred, total});
                    if (transferred > 0) {
                        cancel.cancel();
                    }
                }, cancel);
        Path out = Files.createTempDirectory("driver-progress-cancel");
        try {
            PlaywrightNodeSupport.extractDriverPlatformFromBundle(
                    new PlaywrightNodeSupport.FileRangeSource(zip), "mac", out, session);
            fail("expected cancel");
        } catch (TransferIo.CancelledException expectedCancel) {
            assertTrue(calls.size() >= 2);
        }
    }
}
