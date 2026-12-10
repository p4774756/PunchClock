package com.example.plugin.bbs;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 在終端機畫面的一列裡找網址（#1656），回傳欄位範圍；點一下用系統瀏覽器開。 */
final class UrlDetector {

    private static final Pattern URL = Pattern.compile(
            "(?i)\\b(?:https?|ftp)://[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+");

    /** 一段網址：從 {@code startCol}（含）到 {@code endCol}（不含）。 */
    static final class Span {
        final int row;
        final int startCol;
        final int endCol;
        final String url;

        Span(int row, int startCol, int endCol, String url) {
            this.row = row;
            this.startCol = startCol;
            this.endCol = endCol;
            this.url = url;
        }

        boolean contains(int col, int r) {
            return r == row && col >= startCol && col < endCol;
        }
    }

    private UrlDetector() {
    }

    /** 在一段文字裡找網址，{@code colOf[i]} 是第 i 個 char 所在欄。 */
    static List<Span> find(int row, String text, int[] colOf) {
        List<Span> out = new ArrayList<>();
        Matcher m = URL.matcher(text);
        while (m.find()) {
            int start = m.start();
            int end = m.end();
            while (end > start && ".,;:!?)]}'\"".indexOf(text.charAt(end - 1)) >= 0) {
                // 結尾的標點通常不是網址的一部分（括號成對時保留）
                char c = text.charAt(end - 1);
                if (c == ')' && count(text, start, end, '(') >= count(text, start, end, ')')) {
                    break;
                }
                end--;
            }
            if (end - start < 10) {
                continue;
            }
            int startCol = colOf == null ? start : colOf[start];
            int endCol = colOf == null ? end : colOf[end - 1] + 1;
            out.add(new Span(row, startCol, endCol, text.substring(start, end)));
        }
        return out;
    }

    static List<Span> scan(TerminalBuffer buf) {
        List<Span> out = new ArrayList<>();
        synchronized (buf) {
            for (int r = 0; r < buf.rows; r++) {
                int[] colOf = new int[buf.cols * 2 + 2];
                String text = buf.rowText(r, colOf);
                out.addAll(find(r, text, colOf));
            }
        }
        return out;
    }

    private static int count(String s, int from, int to, char c) {
        int n = 0;
        for (int i = from; i < to; i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }
}
