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

/** PDF 標籤外掛：新增「清除 DTO」按鈕，可清掉已匯入的 DTO 欄位。 */
public class PdfTaggerClearDtoTest {

    private static String html() throws Exception {
        try (InputStream in = PdfTaggerClearDtoTest.class.getResourceAsStream(PdfTaggerServer.PAGE_RESOURCE)) {
            assertNotNull(in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    @Test
    public void clearButtonSitsNextToImportFolderAndIsDisabledByDefault() throws Exception {
        String html = html();
        int folder = html.indexOf("id=\"btnDtoFolder\"");
        int clear = html.indexOf("id=\"btnDtoClear\"");
        assertTrue("有「清除 DTO」按鈕", clear > 0);
        assertTrue("「清除 DTO」緊接在「匯入 DTO 資料夾」之後", folder > 0 && clear > folder
                && html.substring(folder, clear).indexOf("</button>") == html.substring(folder, clear).lastIndexOf("</button>"));
        assertTrue(html.contains(">清除 DTO</button>"));
        assertTrue("尚未匯入時停用", html.substring(clear, html.indexOf('>', clear)).contains(" disabled"));
        assertTrue(html.contains("localStorage.removeItem(DTO_STORE)"));
        assertTrue(html.contains("已清除已匯入的 DTO 欄位"));
        assertFalse("文案中性", html.contains("打卡"));
    }

    /** 有 node 時實際執行 editor.html 的 DTO 函式，驗證清除行為與手動屬性清單不受影響。 */
    @Test
    public void clearDtoBehaviorInNode() throws Exception {
        String node = findNode();
        Assume.assumeTrue("找不到 node，略過行為測試", node != null);
        URL script = PdfTaggerClearDtoTest.class.getResource("/js/clear-dto.test.mjs");
        assertNotNull("測試腳本 clear-dto.test.mjs", script);
        URL page = PdfTaggerClearDtoTest.class.getResource(PdfTaggerServer.PAGE_RESOURCE);
        assertNotNull(page);
        Path out = Files.createTempFile("clear-dto", ".log");
        Process p = new ProcessBuilder(node, Paths.get(script.toURI()).toString(), Paths.get(page.toURI()).toString())
                .redirectErrorStream(true).redirectOutput(out.toFile()).start();
        assertTrue("node 測試逾時", p.waitFor(60, TimeUnit.SECONDS));
        String log = Files.readString(out, StandardCharsets.UTF_8);
        Files.deleteIfExists(out);
        assertEquals(log, 0, p.exitValue());
        assertTrue(log, log.contains("17/17 passed"));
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
