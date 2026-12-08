package com.example.plugin.gittools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 歷史分頁的一筆 commit（#1545）：由 {@code git log --format=...} 解析而來，只讀。 */
public final class GitCommit {

    /** 欄位分隔 0x1f、筆與筆之間 0x1e；訊息首行不會含這兩個控制字元。 */
    static final String FORMAT = "%H%x1f%P%x1f%D%x1f%an%x1f%at%x1f%s%x1e";

    /** commit 上的標籤種類。 */
    public enum RefKind { HEAD, BRANCH, REMOTE, TAG }

    /** 標在 commit 上的一個小標籤（分支、tag、HEAD、origin/*）。 */
    public static final class Ref {
        public final RefKind kind;
        public final String name;

        Ref(RefKind kind, String name) {
            this.kind = kind;
            this.name = name;
        }

        @Override
        public String toString() {
            return kind + ":" + name;
        }
    }

    public final String hash;
    public final List<String> parents;
    public final List<Ref> refs;
    public final String author;
    /** 秒（Unix time）。 */
    public final long time;
    public final String subject;

    GitCommit(String hash, List<String> parents, List<Ref> refs, String author, long time, String subject) {
        this.hash = hash;
        this.parents = Collections.unmodifiableList(parents);
        this.refs = Collections.unmodifiableList(refs);
        this.author = author;
        this.time = time;
        this.subject = subject;
    }

    public String shortHash() {
        return hash.length() > 7 ? hash.substring(0, 7) : hash;
    }

    public boolean isMerge() {
        return parents.size() > 1;
    }

    /** 解析 {@link #FORMAT} 的輸出（搭配 {@code --decorate=full}）。壞掉的筆直接略過。 */
    static List<GitCommit> parseLog(String out) {
        List<GitCommit> list = new ArrayList<>();
        if (out == null || out.isEmpty()) {
            return list;
        }
        for (String rec : out.split("\u001e")) {
            String r = rec.replace("\r", "");
            while (r.startsWith("\n")) {
                r = r.substring(1);
            }
            if (r.isEmpty()) {
                continue;
            }
            String[] f = r.split("\u001f", -1);
            if (f.length < 6 || !f[0].matches("[0-9a-f]{7,64}")) {
                continue;
            }
            List<String> parents = new ArrayList<>();
            for (String p : f[1].trim().split(" ")) {
                if (!p.isEmpty()) {
                    parents.add(p);
                }
            }
            long t;
            try {
                t = Long.parseLong(f[4].trim());
            } catch (NumberFormatException e) {
                t = 0;
            }
            list.add(new GitCommit(f[0], parents, parseRefs(f[2]), f[3], t, f[5]));
        }
        return list;
    }

    /**
     * 解析 {@code %D}（full）：例如 {@code HEAD -> refs/heads/main, tag: refs/tags/v1, refs/remotes/origin/main}。
     * {@code origin/HEAD} 這種遠端 HEAD 指標略過，避免畫面太雜。
     */
    static List<Ref> parseRefs(String d) {
        List<Ref> refs = new ArrayList<>();
        if (d == null || d.trim().isEmpty()) {
            return refs;
        }
        for (String raw : d.split(",")) {
            String s = raw.trim();
            if (s.isEmpty()) {
                continue;
            }
            if (s.startsWith("HEAD -> ")) {
                refs.add(new Ref(RefKind.HEAD, "HEAD"));
                s = s.substring("HEAD -> ".length()).trim();
            } else if (s.equals("HEAD")) {
                refs.add(new Ref(RefKind.HEAD, "HEAD"));
                continue;
            }
            if (s.startsWith("tag: ")) {
                refs.add(new Ref(RefKind.TAG, strip(s.substring(5).trim(), "refs/tags/")));
            } else if (s.startsWith("refs/heads/")) {
                refs.add(new Ref(RefKind.BRANCH, s.substring("refs/heads/".length())));
            } else if (s.startsWith("refs/remotes/")) {
                String n = s.substring("refs/remotes/".length());
                if (!n.endsWith("/HEAD")) {
                    refs.add(new Ref(RefKind.REMOTE, n));
                }
            } else if (s.startsWith("refs/stash")) {
                continue;
            } else {
                refs.add(new Ref(RefKind.BRANCH, s));
            }
        }
        return refs;
    }

    private static String strip(String s, String prefix) {
        return s.startsWith(prefix) ? s.substring(prefix.length()) : s;
    }

    /** 相對時間：「3 分鐘前」「2 天前」…；nowSec 由呼叫端給，方便測試。 */
    static String relativeTime(long timeSec, long nowSec) {
        long d = Math.max(0, nowSec - timeSec);
        if (d < 60) {
            return "剛剛";
        }
        if (d < 3600) {
            return (d / 60) + " 分鐘前";
        }
        if (d < 86400) {
            return (d / 3600) + " 小時前";
        }
        if (d < 86400L * 30) {
            return (d / 86400) + " 天前";
        }
        if (d < 86400L * 365) {
            return (d / (86400L * 30)) + " 個月前";
        }
        return (d / (86400L * 365)) + " 年前";
    }
}
