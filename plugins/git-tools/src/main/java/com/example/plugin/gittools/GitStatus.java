package com.example.plugin.gittools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 解析 {@code git status --porcelain=v1 --branch}（#1279）。 */
public final class GitStatus {

    /** 一個變更檔案。 */
    public static final class Change {
        public final String code;
        public final String path;

        Change(String code, String path) {
            this.code = code;
            this.path = path;
        }

        /** 簡短中文狀態。 */
        public String label() {
            if (code.equals("??")) {
                return "未追蹤";
            }
            char x = code.charAt(0);
            char y = code.charAt(1);
            if (x == 'U' || y == 'U' || (x == 'A' && y == 'A') || (x == 'D' && y == 'D')) {
                return "衝突";
            }
            char c = y != ' ' ? y : x;
            switch (c) {
                case 'M':
                    return x != ' ' && y == ' ' ? "已暫存修改" : "修改";
                case 'A':
                    return "新增";
                case 'D':
                    return "刪除";
                case 'R':
                    return "更名";
                case 'C':
                    return "複製";
                case 'T':
                    return "型態變更";
                default:
                    return code.trim();
            }
        }

        @Override
        public String toString() {
            return label() + "　" + path;
        }

        /** 未追蹤的新檔案。 */
        public boolean untracked() {
            return code.equals("??");
        }

        /** 有已暫存（index）的變更。 */
        public boolean staged() {
            char x = code.charAt(0);
            return x != ' ' && x != '?' && x != '!';
        }

        /** 有未暫存（工作區）的變更，含未追蹤。 */
        public boolean unstaged() {
            char y = code.charAt(1);
            return y != ' ';
        }

        /** 更名／複製（「舊 -> 新」）。 */
        public boolean renamed() {
            return (code.charAt(0) == 'R' || code.charAt(0) == 'C') && path.contains(" -> ");
        }

        /** 目前的路徑（更名時是新路徑），已去掉 git 的引號跳脫。 */
        public String newPath() {
            String p = renamed() ? path.substring(path.indexOf(" -> ") + 4) : path;
            return unquote(p);
        }

        /** 更名前的路徑；不是更名就等於 {@link #newPath()}。 */
        public String oldPath() {
            return renamed() ? unquote(path.substring(0, path.indexOf(" -> "))) : newPath();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Change && ((Change) o).code.equals(code) && ((Change) o).path.equals(path);
        }

        @Override
        public int hashCode() {
            return code.hashCode() * 31 + path.hashCode();
        }
    }

    public final String branch;
    public final String upstream;
    public final int ahead;
    public final int behind;
    public final boolean detached;
    public final List<Change> changes;

    private GitStatus(String branch, String upstream, int ahead, int behind, boolean detached, List<Change> changes) {
        this.branch = branch;
        this.upstream = upstream;
        this.ahead = ahead;
        this.behind = behind;
        this.detached = detached;
        this.changes = Collections.unmodifiableList(changes);
    }

    public boolean clean() {
        return changes.isEmpty();
    }

    /** 例如「main ↑1 ↓2」。 */
    public String summary() {
        StringBuilder sb = new StringBuilder(detached ? "（分離 HEAD）" : branch);
        if (upstream != null && !upstream.isEmpty()) {
            sb.append("　→ ").append(upstream);
            sb.append("　領先 ").append(ahead).append("・落後 ").append(behind);
        } else if (!detached) {
            sb.append("　（沒有追蹤遠端分支）");
        }
        return sb.toString();
    }

    public static GitStatus parse(String porcelain) {
        String branch = "";
        String upstream = null;
        int ahead = 0;
        int behind = 0;
        boolean detached = false;
        List<Change> changes = new ArrayList<>();
        for (String line : (porcelain == null ? "" : porcelain).split("\r?\n")) {
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("## ")) {
                String b = line.substring(3);
                int bracket = b.indexOf(" [");
                String counts = "";
                if (bracket >= 0) {
                    counts = b.substring(bracket + 2, b.length() - (b.endsWith("]") ? 1 : 0));
                    b = b.substring(0, bracket);
                }
                if (b.startsWith("HEAD (no branch)")) {
                    detached = true;
                    branch = "HEAD";
                } else if (b.startsWith("No commits yet on ")) {
                    branch = b.substring("No commits yet on ".length());
                } else if (b.startsWith("Initial commit on ")) {
                    branch = b.substring("Initial commit on ".length());
                } else {
                    int dots = b.indexOf("...");
                    if (dots >= 0) {
                        branch = b.substring(0, dots);
                        upstream = b.substring(dots + 3);
                    } else {
                        branch = b;
                    }
                }
                for (String part : counts.split(",")) {
                    String p = part.trim();
                    if (p.startsWith("ahead ")) {
                        ahead = parseInt(p.substring(6));
                    } else if (p.startsWith("behind ")) {
                        behind = parseInt(p.substring(7));
                    } else if (p.equals("gone")) {
                        upstream = upstream + "（遠端已不存在）";
                    }
                }
            } else if (line.length() > 3) {
                changes.add(new Change(line.substring(0, 2), line.substring(3)));
            }
        }
        return new GitStatus(branch, upstream, ahead, behind, detached, changes);
    }

    /** 去掉 git 的 C 風格引號（例如路徑含引號或反斜線時）；UTF-8 八進位跳脫也還原。 */
    static String unquote(String p) {
        if (p == null || p.length() < 2 || !p.startsWith("\"") || !p.endsWith("\"")) {
            return p;
        }
        String body = p.substring(1, p.length() - 1);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\\' && i + 1 < body.length()) {
                char n = body.charAt(++i);
                if (n >= '0' && n <= '7' && i + 2 < body.length()) {
                    out.write(Integer.parseInt(body.substring(i, i + 3), 8));
                    i += 2;
                    continue;
                }
                switch (n) {
                    case 'n': out.write('\n'); break;
                    case 't': out.write('\t'); break;
                    case 'r': out.write('\r'); break;
                    default: out.write(n); break;
                }
                continue;
            }
            int cp = body.codePointAt(i);
            i += Character.charCount(cp) - 1;
            byte[] b = new String(Character.toChars(cp)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            out.write(b, 0, b.length);
        }
        return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * 解析 {@code git status --porcelain=v1 -z}：每筆以 NUL 結尾，路徑不跳脫、不加引號，
     * 含空白或中文的檔名也能正確讀出。更名／複製是「XY 新路徑 NUL 舊路徑 NUL」，這裡組成「舊 -> 新」。
     */
    public static List<Change> parseZ(String raw) {
        List<Change> changes = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return changes;
        }
        String[] parts = raw.split("\u0000", -1);
        for (int i = 0; i < parts.length; i++) {
            String rec = parts[i];
            if (rec.length() < 4 || rec.startsWith("## ") || rec.charAt(2) != ' ') {
                continue;
            }
            String code = rec.substring(0, 2);
            String path = rec.substring(3);
            boolean rename = code.charAt(0) == 'R' || code.charAt(0) == 'C'
                    || code.charAt(1) == 'R' || code.charAt(1) == 'C';
            if (rename && i + 1 < parts.length) {
                String old = parts[++i];
                changes.add(new Change(code, old + " -> " + path));
            } else {
                changes.add(new Change(code, path));
            }
        }
        return changes;
    }
}
