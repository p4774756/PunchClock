package com.example.plugin.pdftagger;

import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1539：左右側欄可拖拉調整寬度。 */
public class PdfTaggerColumnResizeTest {

    private static String html() throws Exception {
        try (InputStream in = PdfTaggerColumnResizeTest.class.getResourceAsStream(PdfTaggerServer.PAGE_RESOURCE)) {
            assertNotNull(in);
            // #1603 Windows 簽出時資源可能是 CRLF，測試裡用 "\n" 找位置，統一成 LF。
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    @Test
    public void layoutHasTwoVerticalSplittersAroundStage() throws Exception {
        String html = html();
        int aside = html.indexOf("<aside>");
        int left = html.indexOf("id=\"leftColSplitter\"");
        int stage = html.indexOf("<main id=\"stageWrap\">");
        int right = html.indexOf("id=\"rightColSplitter\"");
        int inspector = html.indexOf("<section id=\"inspector\">");
        assertTrue(aside >= 0 && left > aside && stage > left && right > stage && inspector > right);
        assertTrue(html.contains("grid-template-columns: var(--left-col, 240px) var(--col-split, 6px) minmax(0, 1fr) var(--col-split, 6px) var(--right-col, 360px);"));
        assertTrue("游標左右箭頭", html.contains(".col-splitter {\n    position: relative;\n    z-index: 3;\n    cursor: ew-resize;"));
        assertTrue(html.contains("左右拖曳調整寬度，雙擊恢復預設"));
        assertFalse("文案中性", html.contains("打卡"));
    }

    @Test
    public void widthsAreClampedStoredAndResetOnDoubleClick() throws Exception {
        String html = html();
        assertTrue(html.contains("const COL_SIDE_MIN = 180;"));
        assertTrue(html.contains("const COL_SIDE_MAX_RATIO = 0.45;"));
        assertTrue("中間 PDF 區保留最小寬度", html.contains("const COL_PDF_MIN = 320;"));
        assertTrue(html.contains("const COL_LEFT_KEY = \"pdf-tagger-left-width\";"));
        assertTrue(html.contains("const COL_RIGHT_KEY = \"pdf-tagger-right-width\";"));
        assertTrue(html.contains("localStorage.setItem(side === \"left\" ? COL_LEFT_KEY : COL_RIGHT_KEY"));
        assertTrue(html.contains("splitter.addEventListener(\"dblclick\", e => { e.preventDefault(); resetColumnWidth(side); });"));
        assertTrue("放開才存", html.contains("const move = (ev) => setColumnWidth(side, widthAt(ev), false);"));
    }

    @Test
    public void collapseHidesLeftSplitterAndExpandRestoresWantedWidth() throws Exception {
        String html = html();
        assertTrue(html.contains(".layout.files-hidden #leftColSplitter { visibility: hidden; pointer-events: none; }"));
        assertTrue(html.contains(".layout.files-hidden {\n    grid-template-columns: 36px 0 minmax(0, 1fr)"));
        int click = html.indexOf("$(\"toggleFiles\").onclick");
        String body = html.substring(click, html.indexOf("};", click));
        assertTrue("展開後依記住的寬度重新套用", body.contains("applyColumnWidths(true, center);"));
        assertTrue("重新套用用使用者想要的寬度", html.contains("let L = Math.min(cap, colWanted.left);"));
    }

    @Test
    public void draggingKeepsZoomAndRecentersWithoutRedraw() throws Exception {
        String html = html();
        assertTrue(html.contains("function stageCenterAnchor()"));
        assertTrue(html.contains("function restoreStageCenterAnchor(a)"));
        int start = html.indexOf("function startColumnDrag(side, e) {");
        String body = html.substring(start, html.indexOf("\n}\n", start));
        assertFalse("拖曳不重畫頁面", body.contains("showPage("));
        assertFalse("拖曳不改縮放", body.contains("setZoom("));
        assertFalse(body.contains("ensureSharp("));
        int fit = html.indexOf("function fitWidth() {");
        assertTrue("符合寬度以新的中間寬度計算",
                html.substring(fit, html.indexOf("}", fit)).contains("$(\"stageWrap\").clientWidth"));
    }
}
