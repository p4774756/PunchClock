package com.example.plugin.bbs;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class UrlDetectorTest {

    @Test
    public void findsUrlsAndTrimsPunctuation() {
        List<UrlDetector.Span> s = UrlDetector.find(0, "see https://example.com/a?b=1. and (http://x.org/y_(z)) end", null);
        assertEquals(2, s.size());
        assertEquals("https://example.com/a?b=1", s.get(0).url);
        assertEquals(4, s.get(0).startCol);
        assertEquals("http://x.org/y_(z)", s.get(1).url);
        assertEquals(0, UrlDetector.find(0, "bbs://Talk/1 ftp: no", null).size());
    }

    @Test
    public void columnsAccountForWideCharacters() {
        TerminalBuffer buf = new TerminalBuffer();
        AnsiParser p = new AnsiParser(buf, null);
        p.feed("網址：https://ptt.cc/bbs 結束".getBytes(StandardCharsets.UTF_8));
        List<UrlDetector.Span> spans = UrlDetector.scan(buf);
        assertEquals(1, spans.size());
        UrlDetector.Span s = spans.get(0);
        assertEquals("https://ptt.cc/bbs", s.url);
        assertEquals("「網址：」佔 6 格", 6, s.startCol);
        assertEquals(6 + 18, s.endCol);

        TerminalCanvas canvas = new TerminalCanvas(buf, b -> { }, t -> { });
        assertEquals(s.url, canvas.urlAt(10, 0).url);
        assertNull(canvas.urlAt(2, 0));
        assertNull(canvas.urlAt(10, 1));
    }
}
