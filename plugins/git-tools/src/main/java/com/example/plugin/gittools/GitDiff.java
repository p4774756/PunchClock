package com.example.plugin.gittools;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 差異檢視的資料（#1570）：把 unified diff 解析成一行一行，附舊／新行號；未追蹤檔整份標成新增。 */
public final class GitDiff {

    /** 超過就只顯示前段並註明已截斷。 */
    static final int MAX_LINES = 5000;
    static final long MAX_BYTES = 1024L * 1024L;

    public enum Kind { META, HUNK, ADD, DEL, CTX, NOTE }

    /** 差異的一行。行號 0＝沒有。 */
    public static final class Line {
        public final Kind kind;
        public final int oldNo;
        public final int newNo;
        public final String text;

        Line(Kind kind, int oldNo, int newNo, String text) {
            this.kind = kind;
            this.oldNo = oldNo;
            this.newNo = newNo;
            this.text = text;
        }

        /** 複製時用：保留 +/- 前綴。 */
        @Override
        public String toString() {
            switch (kind) {
                case ADD:
                    return "+" + text;
                case DEL:
                    return "-" + text;
                case CTX:
                    return " " + text;
                default:
                    return text;
            }
        }
    }

    public final String title;
    public final List<Line> lines;
    public final boolean binary;
    public final boolean truncated;

    GitDiff(String title, List<Line> lines, boolean binary, boolean truncated) {
        this.title = title;
        this.lines = Collections.unmodifiableList(lines);
        this.binary = binary;
        this.truncated = truncated;
    }

    public int count(Kind k) {
        int n = 0;
        for (Line l : lines) {
            if (l.kind == k) {
                n++;
            }
        }
        return n;
    }

    static GitDiff note(String title, String text) {
        List<Line> l = new ArrayList<>();
        l.add(new Line(Kind.NOTE, 0, 0, text));
        return new GitDiff(title, l, false, false);
    }

    private static final Pattern HUNK = Pattern.compile("^@@ -(\\d+)(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*");

    /** 解析 git diff／git log -p 的輸出。sections 可以多段接起來（已暫存＋未暫存）。 */
    static List<Line> parseUnified(String text, int maxLines, boolean[] truncatedOut, boolean[] binaryOut) {
        List<Line> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        int oldNo = 0;
        int newNo = 0;
        boolean inHunk = false;
        String[] raw = text.split("\n", -1);
        int n = raw.length;
        if (n > 0 && raw[n - 1].isEmpty()) {
            n--;
        }
        for (int i = 0; i < n; i++) {
            if (out.size() >= maxLines) {
                truncatedOut[0] = true;
                break;
            }
            String l = raw[i];
            if (l.endsWith("\r")) {
                l = l.substring(0, l.length() - 1);
            }
            if (l.isEmpty()) {
                continue; // 空白的 context 行 git 會輸出成一個空格；真的空行是段落之間的分隔
            }
            if (l.startsWith("diff --git ")) {
                inHunk = false;
                continue;
            }
            if (!inHunk) {
                if (l.startsWith("Binary files ") || l.equals("GIT binary patch")) {
                    binaryOut[0] = true;
                    continue;
                }
                if (l.startsWith("index ") || l.startsWith("similarity index") || l.startsWith("dissimilarity index")) {
                    continue;
                }
                if (l.startsWith("--- ") || l.startsWith("+++ ") || l.startsWith("new file mode")
                        || l.startsWith("deleted file mode") || l.startsWith("old mode") || l.startsWith("new mode")
                        || l.startsWith("rename from") || l.startsWith("rename to")
                        || l.startsWith("copy from") || l.startsWith("copy to")) {
                    out.add(new Line(Kind.META, 0, 0, l));
                    continue;
                }
            }
            Matcher m = HUNK.matcher(l);
            if (m.matches()) {
                oldNo = Integer.parseInt(m.group(1));
                newNo = Integer.parseInt(m.group(2));
                inHunk = true;
                out.add(new Line(Kind.HUNK, 0, 0, l));
                continue;
            }
            if (!inHunk) {
                out.add(new Line(Kind.META, 0, 0, l));
                continue;
            }
            if (l.startsWith("+")) {
                out.add(new Line(Kind.ADD, 0, newNo++, l.substring(1)));
            } else if (l.startsWith("-")) {
                out.add(new Line(Kind.DEL, oldNo++, 0, l.substring(1)));
            } else if (l.startsWith("\\")) {
                out.add(new Line(Kind.NOTE, 0, 0, l));
            } else {
                out.add(new Line(Kind.CTX, oldNo++, newNo++, l.substring(1)));
            }
        }
        return out;
    }

    /** 由一或多段 diff 文字組成；每段可以加一行說明（例如「已暫存的變更」）。 */
    static GitDiff fromSections(String title, List<String[]> sections, Path binarySizeOf) {
        List<Line> all = new ArrayList<>();
        boolean[] trunc = {false};
        boolean[] bin = {false};
        for (String[] sec : sections) {
            if (sec[1] == null || sec[1].isEmpty()) {
                continue;
            }
            if (sec[1].length() > MAX_BYTES) {
                sec[1] = sec[1].substring(0, (int) MAX_BYTES);
                trunc[0] = true;
            }
            if (sec[0] != null && sections.size() > 1) {
                all.add(new Line(Kind.NOTE, 0, 0, sec[0]));
            }
            all.addAll(parseUnified(sec[1], MAX_LINES - all.size(), trunc, bin));
            if (all.size() >= MAX_LINES) {
                trunc[0] = true;
                break;
            }
        }
        if (bin[0]) {
            List<Line> l = new ArrayList<>();
            l.add(new Line(Kind.NOTE, 0, 0, binaryText(binarySizeOf)));
            return new GitDiff(title, l, true, false);
        }
        if (all.isEmpty()) {
            all.add(new Line(Kind.NOTE, 0, 0, "沒有內容差異（可能只有權限或空白變更）"));
        }
        if (trunc[0]) {
            all.add(new Line(Kind.NOTE, 0, 0, truncatedText()));
        }
        return new GitDiff(title, all, false, trunc[0]);
    }

    static String truncatedText() {
        return "（內容太大，只顯示前 " + MAX_LINES + " 行或 1 MB，已截斷）";
    }

    static String binaryText(Path file) {
        if (file != null && Files.isRegularFile(file)) {
            try {
                return "二進位檔案（" + humanSize(Files.size(file)) + "）";
            } catch (IOException ignored) {
                // 讀不到大小就只寫二進位
            }
        }
        return "二進位檔案";
    }

    /** 未追蹤的新檔：整份標成新增；二進位只顯示大小，不讀內容；太大只讀前段。 */
    static GitDiff untracked(String title, Path file) throws IOException {
        if (Files.isDirectory(file)) {
            return note(title, "未追蹤的資料夾（裡面的檔案請個別加入）");
        }
        long size = Files.size(file);
        byte[] head;
        try (InputStream in = Files.newInputStream(file)) {
            head = in.readNBytes((int) Math.min(size, MAX_BYTES));
        }
        if (looksBinary(head)) {
            List<Line> l = new ArrayList<>();
            l.add(new Line(Kind.NOTE, 0, 0, "二進位檔案（" + humanSize(size) + "）"));
            return new GitDiff(title, l, true, false);
        }
        String text = new String(head, StandardCharsets.UTF_8);
        boolean trunc = size > MAX_BYTES;
        List<Line> out = new ArrayList<>();
        out.add(new Line(Kind.HUNK, 0, 0, "新檔案（未追蹤），共 " + humanSize(size)));
        String[] raw = text.split("\n", -1);
        int n = raw.length;
        if (n > 0 && raw[n - 1].isEmpty()) {
            n--;
        }
        for (int i = 0; i < n; i++) {
            if (i >= MAX_LINES) {
                trunc = true;
                break;
            }
            String l = raw[i].endsWith("\r") ? raw[i].substring(0, raw[i].length() - 1) : raw[i];
            out.add(new Line(Kind.ADD, 0, i + 1, l));
        }
        if (n == 0) {
            out.add(new Line(Kind.NOTE, 0, 0, "（空檔案）"));
        }
        if (trunc) {
            out.add(new Line(Kind.NOTE, 0, 0, truncatedText()));
        }
        return new GitDiff(title, out, false, trunc);
    }

    /** 和 git 的判斷一樣：前 8000 bytes 裡有 NUL 就當二進位。 */
    static boolean looksBinary(byte[] head) {
        int n = Math.min(head.length, 8000);
        for (int i = 0; i < n; i++) {
            if (head[i] == 0) {
                return true;
            }
        }
        return false;
    }

    static String humanSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L) {
            return String.format("%.1f KB", bytes / 1024.0);
        }
        return String.format("%.1f MB", bytes / 1024.0 / 1024.0);
    }
}
