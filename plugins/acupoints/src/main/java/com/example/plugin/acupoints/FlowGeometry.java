package com.example.plugin.acupoints;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * #1506 一張圖上的走向連線：把「照走向排好的穴位路線」換算成這張圖上的線段（座標是圖片寬高的比例），
 * 路線離開這張圖、或從別張圖接進來的地方，記一個「往○○／自○○」的接續標示。
 * 只算幾何，不畫圖，方便測試。
 */
final class FlowGeometry {

    /** 一小段連線，方向是 (x1,y1) → (x2,y2)。 */
    static final class Seg {
        final double x1;
        final double y1;
        final double x2;
        final double y2;

        Seg(double x1, double y1, double x2, double y2) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
        }
    }

    /** 跨圖接續標示：在穴位旁邊、朝最近的圖邊那一側。 */
    static final class Tag {
        /** 穴位在圖上的位置（比例）。 */
        final double x;
        final double y;
        /** 朝最近圖邊的方向（單位向量：左右或上下）。 */
        final int dx;
        final int dy;
        /** 「往背面」或「自正面」。 */
        final String text;
        /** true＝路線從這裡離開這張圖；false＝從別張圖接進來。 */
        final boolean outgoing;

        Tag(double x, double y, int dx, int dy, String text, boolean outgoing) {
            this.x = x;
            this.y = y;
            this.dx = dx;
            this.dy = dy;
            this.text = text;
            this.outgoing = outgoing;
        }
    }

    final List<Seg> segs;
    final List<Tag> tags;

    private FlowGeometry(List<Seg> segs, List<Tag> tags) {
        this.segs = Collections.unmodifiableList(segs);
        this.tags = Collections.unmodifiableList(tags);
    }

    static final FlowGeometry EMPTY = new FlowGeometry(new ArrayList<>(), new ArrayList<>());

    /**
     * @param paths    照走向排好的路線
     * @param viewId   這張圖的 id
     * @param aspect   圖寬／圖高（算「最近的圖邊」用）
     * @param viewName 圖 id → 顯示名稱（正面、背面…）
     */
    static FlowGeometry compute(List<List<AcupointData.Point>> paths, String viewId, double aspect,
                                Function<String, String> viewName) {
        if (paths == null || paths.isEmpty() || viewId == null) {
            return EMPTY;
        }
        List<Seg> segs = new ArrayList<>();
        List<Tag> tags = new ArrayList<>();
        for (List<AcupointData.Point> path : paths) {
            for (int i = 0; i + 1 < path.size(); i++) {
                AcupointData.Point a = path.get(i);
                AcupointData.Point b = path.get(i + 1);
                List<AcupointData.Mark> ma = marksOn(a, viewId);
                List<AcupointData.Mark> mb = marksOn(b, viewId);
                if (!ma.isEmpty() && !mb.isEmpty()) {
                    connect(ma, mb, segs);
                } else if (!ma.isEmpty()) {
                    String other = otherView(b, viewId, viewName);
                    if (other != null) {
                        for (AcupointData.Mark m : ma) {
                            addTag(tags, m, aspect, "往" + other, true);
                        }
                    }
                } else if (!mb.isEmpty()) {
                    String other = otherView(a, viewId, viewName);
                    if (other != null) {
                        for (AcupointData.Mark m : mb) {
                            addTag(tags, m, aspect, "自" + other, false);
                        }
                    }
                }
            }
        }
        return new FlowGeometry(segs, tags);
    }

    /** 這個穴位在這張圖上的點，由左到右排（成對的左右兩點才能一對一連起來）。 */
    static List<AcupointData.Mark> marksOn(AcupointData.Point p, String viewId) {
        List<AcupointData.Mark> out = new ArrayList<>();
        for (AcupointData.Mark m : p.marks()) {
            if (m.on(viewId)) {
                out.add(m);
            }
        }
        out.sort((m1, m2) -> Double.compare(m1.x(), m2.x()));
        return out;
    }

    private static void connect(List<AcupointData.Mark> a, List<AcupointData.Mark> b, List<Seg> out) {
        if (a.size() == b.size()) {
            for (int i = 0; i < a.size(); i++) {
                out.add(new Seg(a.get(i).x(), a.get(i).y(), b.get(i).x(), b.get(i).y()));
            }
        } else if (a.size() == 1) {
            for (AcupointData.Mark m : b) {
                out.add(new Seg(a.get(0).x(), a.get(0).y(), m.x(), m.y()));
            }
        } else if (b.size() == 1) {
            for (AcupointData.Mark m : a) {
                out.add(new Seg(m.x(), m.y(), b.get(0).x(), b.get(0).y()));
            }
        }
    }

    /** 路線另一端的穴位在哪張圖上看得到（優先正面、背面、側面）。 */
    private static String otherView(AcupointData.Point p, String exceptViewId, Function<String, String> viewName) {
        String best = null;
        int bestRank = Integer.MAX_VALUE;
        for (AcupointData.Mark m : p.marks()) {
            if (m.view() == null || m.view().equals(exceptViewId)) {
                continue;
            }
            int rank = rank(m.view());
            if (rank < bestRank) {
                bestRank = rank;
                best = m.view();
            }
        }
        if (best == null) {
            return null;
        }
        String name = viewName == null ? null : viewName.apply(best);
        return name == null || name.isEmpty() ? best : name;
    }

    private static int rank(String viewId) {
        switch (viewId) {
            case "front":
                return 0;
            case "back":
                return 1;
            case "side":
                return 2;
            default:
                return 3;
        }
    }

    private static void addTag(List<Tag> tags, AcupointData.Mark m, double aspect, String text, boolean outgoing) {
        double dl = m.x() * aspect;
        double dr = (1 - m.x()) * aspect;
        double dt = m.y();
        double db = 1 - m.y();
        double min = Math.min(Math.min(dl, dr), Math.min(dt, db));
        int dx = 0;
        int dy = 0;
        if (min == dl) {
            dx = -1;
        } else if (min == dr) {
            dx = 1;
        } else if (min == dt) {
            dy = -1;
        } else {
            dy = 1;
        }
        for (Tag t : tags) {
            if (t.outgoing == outgoing && t.text.equals(text)
                    && Math.abs(t.x - m.x()) < 0.12 && Math.abs(t.y - m.y()) < 0.06) {
                return;
            }
        }
        tags.add(new Tag(m.x(), m.y(), dx, dy, text, outgoing));
    }
}
