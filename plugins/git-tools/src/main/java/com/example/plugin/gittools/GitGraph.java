package com.example.plugin.gittools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 分支線圖的欄位配置（#1545），概念同 {@code git log --graph}：
 * 依拓撲順序一筆一筆餵 commit，每列記下節點所在欄與上半／下半要畫的線段。
 * 可以分頁續餵（捲到底再載更多時，線會接續上一頁）。
 */
public final class GitGraph {

    /** 線段端點的垂直位置：列頂、節點中心、列底。 */
    public enum Y { TOP, MID, BOTTOM }

    /** 一條線段（欄號 + 垂直位置），color 為顏色序號。 */
    public static final class Segment {
        public final int fromCol;
        public final Y fromY;
        public final int toCol;
        public final Y toY;
        public final int color;

        Segment(int fromCol, Y fromY, int toCol, Y toY, int color) {
            this.fromCol = fromCol;
            this.fromY = fromY;
            this.toCol = toCol;
            this.toY = toY;
            this.color = color;
        }

        @Override
        public String toString() {
            return fromCol + fromY.name().substring(0, 1) + "-" + toCol + toY.name().substring(0, 1) + "c" + color;
        }
    }

    /** 一列的繪圖資料。 */
    public static final class Row {
        public final GitCommit commit;
        public final int col;
        public final int color;
        public final List<Segment> segments;
        /** 這列用到的總欄數（畫圖寬度用）。 */
        public final int width;

        Row(GitCommit commit, int col, int color, List<Segment> segments, int width) {
            this.commit = commit;
            this.col = col;
            this.color = color;
            this.segments = Collections.unmodifiableList(segments);
            this.width = width;
        }

        /** 從節點往下的線段數（merge 會有兩條以上）。 */
        public int edgesDownFromNode() {
            int n = 0;
            for (Segment s : segments) {
                if (s.fromY == Y.MID && s.fromCol == col) {
                    n++;
                }
            }
            return n;
        }

        /** 從上方匯進節點的線段數。 */
        public int edgesIntoNode() {
            int n = 0;
            for (Segment s : segments) {
                if (s.toY == Y.MID && s.toCol == col) {
                    n++;
                }
            }
            return n;
        }
    }

    /** 每欄目前在等哪個 commit（null＝空欄）。 */
    private final List<String> lanes = new ArrayList<>();
    private final List<Integer> colors = new ArrayList<>();
    private int nextColor;

    /** 餵下一筆（必須依 --topo-order 順序，子在父之前）。 */
    public Row add(GitCommit c) {
        List<Segment> segs = new ArrayList<>();
        int col = lanes.indexOf(c.hash);
        if (col < 0) {
            col = lanes.indexOf(null);
            if (col < 0) {
                col = lanes.size();
                lanes.add(null);
                colors.add(0);
            }
            colors.set(col, nextColor++);
        }
        int color = colors.get(col);
        // 上半：等這個 commit 的欄匯進節點；其他欄直直往下
        List<Integer> pass = new ArrayList<>();
        for (int i = 0; i < lanes.size(); i++) {
            String h = lanes.get(i);
            if (h == null) {
                continue;
            }
            if (h.equals(c.hash)) {
                segs.add(new Segment(i, Y.TOP, col, Y.MID, colors.get(i)));
                if (i != col) {
                    lanes.set(i, null);
                }
            } else {
                pass.add(i);
            }
        }
        lanes.set(col, null);
        // 下半：父 commit
        for (int k = 0; k < c.parents.size(); k++) {
            String p = c.parents.get(k);
            int j = lanes.indexOf(p);
            if (j >= 0 && k == 0 && j > col && pass.contains(j)) {
                // 右邊那欄也在等同一個父 commit：收回到節點這欄（像 git 的「|/」），主線不往右跑
                lanes.set(col, p);
                colors.set(col, color);
                lanes.set(j, null);
                pass.remove(Integer.valueOf(j));
                segs.add(new Segment(col, Y.MID, col, Y.BOTTOM, color));
                segs.add(new Segment(j, Y.TOP, col, Y.BOTTOM, colors.get(j)));
                continue;
            }
            if (j >= 0) {
                segs.add(new Segment(col, Y.MID, j, Y.BOTTOM, colors.get(j)));
                continue;
            }
            if (k == 0) {
                lanes.set(col, p);
                colors.set(col, color);
                segs.add(new Segment(col, Y.MID, col, Y.BOTTOM, color));
            } else {
                int slot = -1;
                for (int i = col + 1; i < lanes.size(); i++) {
                    if (lanes.get(i) == null && !pass.contains(i)) {
                        slot = i;
                        break;
                    }
                }
                if (slot < 0) {
                    slot = lanes.size();
                    lanes.add(null);
                    colors.add(0);
                }
                lanes.set(slot, p);
                colors.set(slot, nextColor++);
                segs.add(new Segment(col, Y.MID, slot, Y.BOTTOM, colors.get(slot)));
            }
        }
        for (int i : pass) {
            segs.add(new Segment(i, Y.TOP, i, Y.BOTTOM, colors.get(i)));
        }
        int width = col + 1;
        for (Segment s : segs) {
            width = Math.max(width, Math.max(s.fromCol, s.toCol) + 1);
        }
        // 尾端空欄收掉，避免線圖越來越寬
        while (!lanes.isEmpty() && lanes.get(lanes.size() - 1) == null) {
            lanes.remove(lanes.size() - 1);
            colors.remove(colors.size() - 1);
        }
        return new Row(c, col, color, segs, width);
    }

    public List<Row> addAll(List<GitCommit> commits) {
        List<Row> rows = new ArrayList<>(commits.size());
        for (GitCommit c : commits) {
            rows.add(add(c));
        }
        return rows;
    }
}
