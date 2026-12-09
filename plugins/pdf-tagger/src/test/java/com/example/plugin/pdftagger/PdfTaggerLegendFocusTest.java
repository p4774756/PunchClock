package com.example.plugin.pdftagger;

import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1536：圖例做成可點選的型態按鈕，凸顯該型態欄位並篩選清單。 */
public class PdfTaggerLegendFocusTest {

    private static String html() throws Exception {
        try (InputStream in = PdfTaggerLegendFocusTest.class.getResourceAsStream(PdfTaggerServer.PAGE_RESOURCE)) {
            assertNotNull(in);
            // #1603 Windows 簽出時資源可能是 CRLF，測試裡用 "\n" 找位置，統一成 LF。
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    private static String legend(String html) {
        int start = html.indexOf("<div class=\"legend\" id=\"legend\"");
        assertTrue("legend 容器要有 id", start >= 0);
        return html.substring(start, html.indexOf("</div>", start));
    }

    @Test
    public void legendIsTabButtonsForAllFourTypesWithCounts() throws Exception {
        String legend = legend(html());
        assertTrue(legend.contains("role=\"tablist\""));
        assertFalse("不用核取方塊", legend.contains("<input"));
        assertTrue(legend.contains("data-type=\"\"") && legend.contains("全部"));
        String[][] types = { { "text", "文字" }, { "checkbox", "勾選" }, { "radio", "單選" }, { "signature", "簽名" } };
        for (String[] t : types) {
            assertTrue(t[0], legend.contains("data-type=\"" + t[0] + "\""));
            assertTrue(t[0], legend.contains("<i class=\"sw " + t[0] + "\"></i>" + t[1] + " <b data-count=\"" + t[0] + "\">"));
        }
        assertEquals("五顆按鈕", 5, legend.split("<button type=\"button\" class=\"lg").length - 1);
        assertFalse("文案中性", legend.contains("打卡"));
    }

    @Test
    public void swatchesMatchRealBoxColors() throws Exception {
        String html = html();
        assertTrue(html.contains(".box.checkbox { border-color: var(--check); background: rgba(27, 127, 78, 0.14); }"));
        assertTrue(html.contains(".sw.checkbox { border-color: var(--check); background: linear-gradient(rgba(27, 127, 78, 0.14)"));
        assertTrue(html.contains(".sw.radio { border-color: var(--radio); background: linear-gradient(rgba(107, 63, 160, 0.14)"));
        assertTrue(html.contains(".sw.signature { border-color: var(--sign); background: linear-gradient(rgba(177, 92, 18, 0.16)"));
        assertTrue(html.contains(".legend .lg.on {"));
    }

    @Test
    public void focusHighlightsTypeDimsOthersAndKeepsThemClickable() throws Exception {
        String html = html();
        assertTrue(html.contains("#boxes.focusing .box { opacity: 0.28; }"));
        assertTrue(html.contains("#boxes.focusing .box.hl { opacity: 1; border-width: 3px;"));
        int dim = html.indexOf("#boxes.focusing .box {");
        assertFalse("淡化的框仍可點選", html.substring(dim, html.indexOf("}", dim)).contains("pointer-events"));
        assertTrue(html.contains("layer.classList.toggle(\"focusing\", !!focusType);"));
        assertTrue(html.contains("(focusType && field.type === focusType ? \" hl\" : \"\")"));
    }

    @Test
    public void zoomIsCenteredAndAnchored() throws Exception {
        String html = html();
        assertTrue("頁面外包一層置中容器", html.contains("<div id=\"stageCenter\">"));
        assertTrue(html.contains("width: max-content;"));
        assertTrue(html.contains("justify-content: center;"));
        assertTrue(html.contains("function zoomAnchor(anchor)"));
        assertTrue(html.contains("function restoreZoomAnchor(a)"));
        assertTrue("捏合以游標為錨點", html.contains("setZoom(zoom * (e.deltaY < 0 ? 1.1 : 1 / 1.1), { x: e.clientX, y: e.clientY });"));
        assertTrue("縮放按鈕不搶焦點，避免捲動位置被歸零", html.contains("$(id).addEventListener(\"mousedown\", e => e.preventDefault());"));
    }

    @Test
    public void boxesAreDrawnOnlyAfterPageImageLoads() throws Exception {
        String html = html();
        int start = html.indexOf("async function showPage(");
        String body = html.substring(start, html.indexOf("function prefetchNeighbors", start));
        int clear = body.indexOf("$(\"boxes\").innerHTML = \"\";");
        int load = body.indexOf("await loadImage(");
        int draw = body.indexOf("drawBoxes();");
        assertTrue(clear >= 0 && load > clear && draw > load);
        assertFalse("不再用時間戳破壞瀏覽器快取", html.contains("&t=\"" + " + Date.now()"));
        assertTrue(html.contains("&v=\" + encodeURIComponent((doc && doc.version) || \"\")"));
        assertTrue("換檔不清掉伺服器上的那份", html.contains("if (doc && abandon) await discardOnServer(doc.token);"));
    }

    @Test
    public void listFiltersAndToggleResetsOnlyOnClose() throws Exception {
        String html = html();
        assertTrue(html.contains("(!focusType || f.type === focusType)"));
        assertTrue("再點一次或點全部就恢復",
                html.contains("focusType = !type || type === focusType ? \"\" : type;"));
        assertTrue(html.contains("const btn = e.target.closest(\".lg\");"));
        assertTrue("只在關閉檔案時重設", html.contains("if (!silent) focusType = \"\";"));
        int show = html.indexOf("function showOpened(");
        assertFalse("開新檔保留選擇", html.substring(show, html.indexOf("\n}", show)).contains("focusType"));
        assertTrue(html.contains("if (f.type in counts) counts[f.type]++;"));
    }
}
