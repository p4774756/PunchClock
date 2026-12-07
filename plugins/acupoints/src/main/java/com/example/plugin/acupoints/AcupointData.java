package com.example.plugin.acupoints;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * #1462 穴位資料（jar 內的 {@code acupoints.json}，由 {@code scripts/acupoints-bake/bake.py} 產生）。
 * 依部位＝講義「陸、基準穴」12 區；依經絡＝十四經＋奇穴，依講義編號排序。
 */
public final class AcupointData {

    static final String RESOURCE = "acupoints.json";

    /** 圖上的一個點：view 是圖的 id（front／back／side／head-front…），x、y 是圖片寬高的比例（0～1）。 */
    public static final class Mark {
        String view;
        double x;
        double y;

        public String view() {
            return view;
        }

        public boolean front() {
            return "front".equals(view);
        }

        public boolean on(String viewId) {
            return viewId != null && viewId.equals(view);
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }
    }

    public static final class Point {
        String code;
        String name;
        String zhuyin;
        String meridianId;
        String meridian;
        String meridianShort;
        String handout;
        String loc;
        String fx;
        String fxLine;
        List<Mark> marks;

        public String code() {
            return code;
        }

        public String name() {
            return name;
        }

        public String zhuyin() {
            return zhuyin;
        }

        public String meridianId() {
            return meridianId;
        }

        public String meridian() {
            return meridian;
        }

        public String meridianShort() {
            return meridianShort;
        }

        public String handout() {
            return handout == null ? "" : handout;
        }

        public String loc() {
            return loc == null ? "" : loc;
        }

        public String fx() {
            return fx == null ? "" : fx;
        }

        public String fxLine() {
            return fxLine == null ? fx() : fxLine;
        }

        public List<Mark> marks() {
            return marks == null ? Collections.emptyList() : marks;
        }

        /** 這個穴位在指定的圖上有沒有點。 */
        public boolean hasMark(String viewId) {
            for (Mark m : marks()) {
                if (m.on(viewId)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** #1490 一張圖（正面、背面、側面或特寫）。 */
    public static final class View {
        String id;
        String name;
        String file;

        View() {
        }

        View(String id, String name, String file) {
            this.id = id;
            this.name = name;
            this.file = file;
        }

        public String id() {
            return id;
        }

        public String name() {
            return name == null ? id : name;
        }

        public String file() {
            return file;
        }
    }

    /** #1490 右邊一次顯示的一組圖（全身＝正面＋背面；頭頸、手、足、側面特寫）。 */
    public static final class ViewSet {
        String id;
        String name;
        List<String> views;

        ViewSet() {
        }

        ViewSet(String id, String name, List<String> views) {
            this.id = id;
            this.name = name;
            this.views = views;
        }

        public String id() {
            return id;
        }

        public String name() {
            return name == null ? id : name;
        }

        public List<String> views() {
            return views == null ? Collections.emptyList() : views;
        }

        /** 全身圖以外的特寫圖。 */
        public List<String> closeupViews() {
            List<String> out = new ArrayList<>();
            for (String v : views()) {
                if (!BODY_VIEWS.contains(v)) {
                    out.add(v);
                }
            }
            return out;
        }
    }

    /** 全身正面＋背面那一組（選全身或沒有特寫的部位時的退路）。 */
    public static final String BODY_SET = "body";
    static final List<String> BODY_VIEWS = List.of("front", "back");

    /** 一個分類（一區或一條經）。背部另附背俞穴（extraTitle／extraCodes）。 */
    public static final class Group {
        String id;
        String name;
        String full;
        List<String> codes;
        String extraTitle;
        List<String> extraCodes;

        public String id() {
            return id;
        }

        public String name() {
            return name;
        }

        public String full() {
            return full == null ? name : full;
        }

        public List<String> codes() {
            return codes == null ? Collections.emptyList() : codes;
        }

        public String extraTitle() {
            return extraTitle == null ? "" : extraTitle;
        }

        public List<String> extraCodes() {
            return extraCodes == null ? Collections.emptyList() : extraCodes;
        }

        /** 這一組要亮的所有穴位代碼（不重複，保留順序）。 */
        public List<String> allCodes() {
            List<String> all = new ArrayList<>(codes());
            for (String c : extraCodes()) {
                if (!all.contains(c)) {
                    all.add(c);
                }
            }
            return all;
        }
    }

    private final List<Group> regions;
    private final List<Group> meridians;
    private final List<Point> points;
    private final Map<String, Point> byCode = new LinkedHashMap<>();
    private final List<View> views;
    private final List<ViewSet> sets;
    private final Map<String, String> regionSets;

    private AcupointData(List<Group> regions, List<Group> meridians, List<Point> points,
                         List<View> views, List<ViewSet> sets, Map<String, String> regionSets) {
        this.regions = Collections.unmodifiableList(regions);
        this.meridians = Collections.unmodifiableList(meridians);
        this.points = Collections.unmodifiableList(points);
        this.views = Collections.unmodifiableList(views);
        this.sets = Collections.unmodifiableList(sets);
        this.regionSets = Collections.unmodifiableMap(regionSets);
        for (Point p : points) {
            byCode.put(p.code, p);
        }
    }

    public static AcupointData load() {
        try (InputStream in = AcupointData.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("找不到穴位資料 " + RESOURCE);
            }
            return parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static AcupointData parse(Reader reader) {
        com.google.gson.JsonObject root = new Gson().fromJson(reader, com.google.gson.JsonObject.class);
        Gson gson = new Gson();
        Group[] regions = gson.fromJson(root.get("regions"), Group[].class);
        Group[] meridians = gson.fromJson(root.get("meridians"), Group[].class);
        Point[] points = gson.fromJson(root.get("points"), Point[].class);
        List<View> views = new ArrayList<>();
        if (root.has("views")) {
            views.addAll(List.of(gson.fromJson(root.get("views"), View[].class)));
        } else {
            views.add(new View("front", "正面", "figure-front.jpg"));
            views.add(new View("back", "背面", "figure-back.jpg"));
        }
        List<ViewSet> sets = new ArrayList<>();
        if (root.has("sets")) {
            sets.addAll(List.of(gson.fromJson(root.get("sets"), ViewSet[].class)));
        }
        boolean hasBody = false;
        for (ViewSet vs : sets) {
            hasBody |= BODY_SET.equals(vs.id);
        }
        if (!hasBody) {
            sets.add(new ViewSet(BODY_SET, "全身", BODY_VIEWS));
        }
        Map<String, String> regionSets = new LinkedHashMap<>();
        if (root.has("regionSets") && root.get("regionSets").isJsonObject()) {
            for (Map.Entry<String, com.google.gson.JsonElement> e : root.getAsJsonObject("regionSets").entrySet()) {
                regionSets.put(e.getKey(), e.getValue().getAsString());
            }
        }
        return new AcupointData(List.of(regions), List.of(meridians), List.of(points), views, sets, regionSets);
    }

    public List<View> views() {
        return views;
    }

    public View view(String id) {
        for (View v : views) {
            if (v.id.equals(id)) {
                return v;
            }
        }
        return null;
    }

    /** 所有圖組，依特寫優先順序排（全身最後）。 */
    public List<ViewSet> sets() {
        return sets;
    }

    public ViewSet set(String id) {
        for (ViewSet vs : sets) {
            if (vs.id.equals(id)) {
                return vs;
            }
        }
        return null;
    }

    /** 這個部位預設顯示的圖組；沒有特寫的部位回全身。 */
    public ViewSet setForRegion(String regionId) {
        ViewSet vs = set(regionSets.getOrDefault(regionId == null ? "" : regionId, BODY_SET));
        return vs == null ? set(BODY_SET) : vs;
    }

    /** 這條經的總覽：有 3 個以上的點標在側面圖上（例如膽經）就用側面組，否則全身。 */
    public ViewSet setForMeridian(Group meridian) {
        ViewSet side = set("side");
        if (meridian != null && side != null) {
            int n = 0;
            for (String code : meridian.allCodes()) {
                Point p = find(code);
                if (p != null && p.hasMark("side")) {
                    n++;
                }
            }
            if (n >= 3) {
                return side;
            }
        }
        return set(BODY_SET);
    }

    /** 單一穴位看得最清楚的圖組：依序找第一組在特寫圖上有這個點的，都沒有就全身。 */
    public ViewSet bestSetFor(Point p) {
        if (p != null) {
            for (ViewSet vs : sets) {
                for (String v : vs.closeupViews()) {
                    if (p.hasMark(v)) {
                        return vs;
                    }
                }
            }
        }
        return set(BODY_SET);
    }

    public List<Group> regions() {
        return regions;
    }

    public List<Group> meridians() {
        return meridians;
    }

    public List<Point> points() {
        return points;
    }

    public Point find(String code) {
        return code == null ? null : byCode.get(code);
    }

    public Group region(String id) {
        return findGroup(regions, id);
    }

    public Group meridian(String id) {
        return findGroup(meridians, id);
    }

    private static Group findGroup(List<Group> list, String id) {
        for (Group g : list) {
            if (g.id.equals(id)) {
                return g;
            }
        }
        return null;
    }

    /** 搜尋穴名、注音（可省略聲調與空白）、代碼（不分大小寫）。空字串回傳空清單。 */
    public List<Point> search(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            return Collections.emptyList();
        }
        String qCode = q.toUpperCase(Locale.ROOT).replace(" ", "");
        String qZhuyin = normalizeZhuyin(q);
        List<Point> exact = new ArrayList<>();
        List<Point> other = new ArrayList<>();
        for (Point p : points) {
            boolean nameHit = p.name.contains(q);
            boolean codeHit = p.code.toUpperCase(Locale.ROOT).startsWith(qCode);
            boolean zhuyinHit = !qZhuyin.isEmpty() && normalizeZhuyin(p.zhuyin).contains(qZhuyin);
            if (p.name.equals(q) || p.code.equalsIgnoreCase(qCode)) {
                exact.add(p);
            } else if (nameHit || codeHit || zhuyinHit) {
                other.add(p);
            }
        }
        exact.addAll(other);
        return exact;
    }

    /** 拿掉聲調符號與空白，只留注音符號（不是注音的字元會被去掉）。 */
    static String normalizeZhuyin(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u3105' && c <= '\u312F') {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
