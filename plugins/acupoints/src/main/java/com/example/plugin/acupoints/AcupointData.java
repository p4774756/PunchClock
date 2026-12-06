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

    /** 圖上的一個點：view 是 front／back，x、y 是圖片寬高的比例（0～1）。 */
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
    }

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

    private AcupointData(List<Group> regions, List<Group> meridians, List<Point> points) {
        this.regions = Collections.unmodifiableList(regions);
        this.meridians = Collections.unmodifiableList(meridians);
        this.points = Collections.unmodifiableList(points);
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
        return new AcupointData(List.of(regions), List.of(meridians), List.of(points));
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
