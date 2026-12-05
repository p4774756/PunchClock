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

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
