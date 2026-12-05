package com.example.plugin.punch;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1292 打卡瞄準特效：極簡聚光＋四角 L 型對焦框（只檢查腳本內容，不需要瀏覽器）。 */
public class HighlightRenderScriptTest {

    private static String script() throws IOException {
        try (InputStream in = HighlightRenderScriptTest.class.getClassLoader().getResourceAsStream("highlight-render.js")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    public void oldComicLinesBlinkingFrameAndBigArrowAreGone() throws IOException {
        String js = script();
        assertFalse(js.contains("manga"));
        assertFalse(js.contains("punchclock-poke-arrow"));
        assertFalse(js.contains("punchclock-blink"));
        assertFalse(js.contains("#ff2d2d"));
    }

    @Test
    public void spotlightMaskWindowGlowAndFourCornersExist() throws IOException {
        String js = script();
        assertTrue(js.contains("rgba(15, 23, 42, 0.52)"));
        assertTrue(js.contains("punchclock-spot-glow"));
        for (String c : new String[]{"tl", "tr", "bl", "br"}) {
            assertTrue("corner " + c, js.contains("data-c=\"" + c + "\"") || js.contains("'" + c + "'"));
        }
        assertTrue(js.contains("const pad = 12"));
    }

    @Test
    public void staysClickThroughAndOnTop() throws IOException {
        String js = script();
        assertTrue(js.contains("pointer-events: none"));
        assertTrue(js.contains("z-index: 2147483647"));
        assertFalse("不可蓋住點擊", js.contains("pointer-events: auto"));
    }
}
