package com.example.plugin.pdftagger;

import org.junit.Assume;
import org.junit.Test;

import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** PDF 標籤外掛 1.4.3：欄位名稱小標籤置中；位置欄改 Acrobat 風格 左／右／上／下／寬／高＋單位切換。 */
public class PdfTaggerPosAcrobatTest {

    private static String html() throws Exception {
        try (InputStream in = PdfTaggerPosAcrobatTest.class.getResourceAsStream(PdfTaggerServer.PAGE_RESOURCE)) {
            assertNotNull(in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    @Test
    public void labelBadgeCenteredAndPositionPanelUsesAcrobatEdges() throws Exception {
        String html = html();
        int i = html.indexOf("  .box span {");
        String span = html.substring(i, html.indexOf("\n  }", i));
        assertTrue("標籤水平垂直置中", span.contains("left: 50%") && span.contains("top: 50%")
                && span.contains("transform: translate(-50%, -50%)"));
        assertTrue("標籤不攔截滑鼠", span.contains("pointer-events: none"));
        assertTrue("標籤超出省略", span.contains("text-overflow: ellipsis") && span.contains("max-width: 100%"));
        for (String id : new String[] {"posLeft", "posRight", "posTop", "posBottom", "posWidth", "posHeight", "posUnit"}) {
            assertTrue("有 " + id, html.contains("id=\"" + id + "\""));
        }
        assertFalse("不再顯示 X／Y 輸入格", html.contains("<input id=\"x\"") || html.contains("<input id=\"y\""));
        assertTrue(html.contains("pdf-tagger-pos-unit"));
        assertFalse("文案中性", html.contains("打卡"));
    }

    /** 有 node 時實際執行 editor.html 的 DTO 函式，驗證位置換算、六格連動與單位切換。 */
    @Test
    public void clearDtoBehaviorInNode() throws Exception {
        String node = findNode();
        Assume.assumeTrue("找不到 node，略過行為測試", node != null);
        URL script = PdfTaggerPosAcrobatTest.class.getResource("/js/pos-acrobat.test.mjs");
        assertNotNull("測試腳本 pos-acrobat.test.mjs", script);
        URL page = PdfTaggerPosAcrobatTest.class.getResource(PdfTaggerServer.PAGE_RESOURCE);
        assertNotNull(page);
        Path out = Files.createTempFile("pos-acrobat", ".log");
        Process p = new ProcessBuilder(node, Paths.get(script.toURI()).toString(), Paths.get(page.toURI()).toString())
                .redirectErrorStream(true).redirectOutput(out.toFile()).start();
        assertTrue("node 測試逾時", p.waitFor(60, TimeUnit.SECONDS));
        String log = Files.readString(out, StandardCharsets.UTF_8);
        Files.deleteIfExists(out);
        assertEquals(log, 0, p.exitValue());
        assertTrue(log, log.contains("57/57 passed"));
    }

    private static String findNode() {
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String dir : path.split(java.io.File.pathSeparator)) {
            for (String name : new String[] {"node", "node.exe"}) {
                Path c = Paths.get(dir.isEmpty() ? "." : dir, name);
                if (Files.isRegularFile(c) && Files.isExecutable(c)) return c.toString();
            }
        }
        return null;
    }
}
