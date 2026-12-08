package com.example.plugin.pdftagger;

import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.json.JSONArray;
import org.json.JSONObject;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 用 PDFBox 分析版面，找出底線、空白框、勾選方框與等寬小格（不寫入 PDF）。 */
public final class PdfFieldDetector {

    private static final float LINE_TOL = 1.5f;
    private static final float MIN_LINE_LEN = 24f;
    private static final float MIN_BOX_W = 16f;
    private static final float MIN_BOX_H = 6f;
    private static final float MAX_CHECK = 20f;
    private static final float OVERLAP = 0.35f;

    private PdfFieldDetector() {
    }

    public static JSONArray detect(PDDocument document, JSONArray existingFields) throws IOException {
        List<TextChunk> texts = extractText(document);
        List<ShapeBox> shapes = extractShapes(document);
        List<ExistingBox> existing = parseExisting(existingFields);
        List<Draft> drafts = new ArrayList<>();
        int seq = 0;

        List<ShapeBox> ordered = new ArrayList<>(shapes);
        ordered.sort(Comparator.comparingInt((ShapeBox s) -> s.underline ? 1 : 0));
        for (ShapeBox s : ordered) {
            if (s.underline && onBoxEdge(s, shapes)) {
                continue;
            }
            if (s.checkbox) {
                if (overlapsAny(s, existing, drafts)) {
                    continue;
                }
                Draft d = draft(s, "checkbox", "w", seq++);
                d.label = nearestLabel(texts, s.page, s.x - 80, s.x, s.y, s.y + s.h);
                drafts.add(d);
                continue;
            }
            if (s.underline) {
                if (overlapsAny(s, existing, drafts)) {
                    continue;
                }
                Draft d = draft(s, "text", "u", seq++);
                d.label = nearestLabel(texts, s.page, s.x - 120, s.x, s.y, s.y + s.h + 4);
                drafts.add(d);
                continue;
            }
            if (s.rectField) {
                if (overlapsAny(s, existing, drafts)) {
                    continue;
                }
                Draft d = draft(s, "text", "r", seq++);
                d.label = nearestLabel(texts, s.page, s.x - 120, s.x, s.y, s.y + s.h);
                drafts.add(d);
            }
        }

        drafts.addAll(detectCellRows(shapes, texts, existing, drafts, seq));
        drafts.sort(Comparator
                .comparingInt((Draft d) -> d.page)
                .thenComparing((Draft d) -> -d.y)
                .thenComparing(d -> d.x));

        JSONArray out = new JSONArray();
        for (Draft d : drafts) {
            JSONObject row = new JSONObject();
            row.put("id", d.id);
            row.put("page", d.page);
            row.put("x", round(d.x));
            row.put("y", round(d.y));
            row.put("w", round(d.w));
            row.put("h", round(d.h));
            row.put("type", d.type);
            row.put("label", d.label == null ? "" : d.label);
            row.put("suggestedKey", d.suggestedKey == null ? "" : d.suggestedKey);
            row.put("confidence", d.confidence);
            row.put("lowConfidence", d.lowConfidence);
            row.put("cellIndex", d.cellIndex);
            out.put(row);
        }
        return out;
    }

    private static List<Draft> detectCellRows(List<ShapeBox> shapes, List<TextChunk> texts,
            List<ExistingBox> existing, List<Draft> already, int seqStart) {
        List<Draft> added = new ArrayList<>();
        List<ShapeBox> cells = new ArrayList<>();
        for (ShapeBox s : shapes) {
            if (s.cellCandidate) {
                cells.add(s);
            }
        }
        cells.sort(Comparator.comparingInt((ShapeBox s) -> s.page).thenComparing(s -> -s.y).thenComparing(s -> s.x));
        int seq = seqStart;
        int i = 0;
        while (i < cells.size()) {
            ShapeBox first = cells.get(i);
            List<ShapeBox> row = new ArrayList<>();
            row.add(first);
            int j = i + 1;
            while (j < cells.size()) {
                ShapeBox next = cells.get(j);
                if (next.page != first.page || Math.abs(next.y - first.y) > 3f) {
                    break;
                }
                float avgW = avgWidth(row);
                if (Math.abs(next.w - avgW) > Math.max(6f, avgW * 0.25f)) {
                    break;
                }
                float gap = next.x - (row.get(row.size() - 1).x + row.get(row.size() - 1).w);
                if (gap < -2f || gap > avgW * 0.6f) {
                    break;
                }
                row.add(next);
                j++;
            }
            if (row.size() >= 3) {
                String baseLabel = nearestLabel(texts, first.page, first.x - 200, first.x,
                        first.y - 24, first.y + first.h + 12);
                String baseKey = baseLabel.isEmpty() ? "field" : FieldKeyMatcher.normalize(baseLabel);
                if (!baseKey.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                    baseKey = "field";
                }
                for (int k = 0; k < row.size(); k++) {
                    ShapeBox s = row.get(k);
                    if (overlapsAny(s, existing, already) || overlapsAny(s, existing, added)) {
                        continue;
                    }
                    Draft d = draft(s, "text", "c", seq++);
                    d.label = baseLabel;
                    d.cellIndex = k;
                    d.suggestedKey = "#data." + baseKey + "#" + k;
                    // 只是暫定 key：之後由 FieldKeyMatcher 依 DTO／字典換成真正路徑，換不到就維持低信心。
                    d.confidence = 0;
                    d.lowConfidence = true;
                    added.add(d);
                }
                i = j;
            } else {
                i++;
            }
        }
        return added;
    }

    /** 方框（含表格格線）的上下邊不是底線；只有單獨畫的線才算底線欄。 */
    private static boolean onBoxEdge(ShapeBox line, List<ShapeBox> shapes) {
        for (ShapeBox b : shapes) {
            if (b == line || b.page != line.page || b.fromLine || b.h < MIN_BOX_H) {
                continue;
            }
            float lineY = line.y + 1f;
            boolean onEdge = Math.abs(lineY - b.y) <= 2f || Math.abs(lineY - (b.y + b.h)) <= 2f;
            boolean inside = line.x >= b.x - 2f && line.x + line.w <= b.x + b.w + 2f;
            if (onEdge && inside) {
                return true;
            }
        }
        return false;
    }

    private static float avgWidth(List<ShapeBox> row) {
        float sum = 0;
        for (ShapeBox s : row) {
            sum += s.w;
        }
        return sum / row.size();
    }

    private static Draft draft(ShapeBox s, String type, String prefix, int seq) {
        Draft d = new Draft();
        d.id = "d" + prefix + seq;
        d.page = s.page;
        d.x = s.x;
        d.y = s.y;
        d.w = s.w;
        d.h = s.h;
        d.type = type;
        d.cellIndex = -1;
        return d;
    }

    private static boolean overlapsAny(ShapeBox s, List<ExistingBox> existing, List<Draft> drafts) {
        for (ExistingBox e : existing) {
            if (e.page == s.page && overlapRatio(s, e) >= OVERLAP) {
                return true;
            }
        }
        for (Draft d : drafts) {
            if (d.page == s.page && overlapRatio(s, d.x, d.y, d.w, d.h) >= OVERLAP) {
                return true;
            }
        }
        return false;
    }

    private static float overlapRatio(ShapeBox a, ExistingBox b) {
        return overlapRatio(a, b.x, b.y, b.w, b.h);
    }

    private static float overlapRatio(ShapeBox a, float x, float y, float w, float h) {
        float ix = Math.max(a.x, x);
        float iy = Math.max(a.y, y);
        float ax2 = a.x + a.w;
        float ay2 = a.y + a.h;
        float bx2 = x + w;
        float by2 = y + h;
        float iw = Math.min(ax2, bx2) - ix;
        float ih = Math.min(ay2, by2) - iy;
        if (iw <= 0 || ih <= 0) {
            return 0;
        }
        float inter = iw * ih;
        float area = Math.min(a.w * a.h, w * h);
        return area <= 0 ? 0 : inter / area;
    }

    private static String nearestLabel(List<TextChunk> texts, int page, float minX, float maxX, float minY, float maxY) {
        String best = "";
        float bestDist = Float.MAX_VALUE;
        for (TextChunk t : texts) {
            if (t.page != page) {
                continue;
            }
            if (t.x > maxX + 4 || t.x + t.w < minX - 80) {
                continue;
            }
            float cy = t.y + t.h / 2f;
            if (cy < minY - 16 || cy > maxY + 16) {
                continue;
            }
            float dist = maxX - (t.x + t.w);
            if (dist < -8) {
                continue;
            }
            if (dist < bestDist) {
                bestDist = dist;
                best = t.text;
            }
        }
        return best.trim();
    }

    private static List<ExistingBox> parseExisting(JSONArray fields) {
        List<ExistingBox> out = new ArrayList<>();
        if (fields == null) {
            return out;
        }
        for (int i = 0; i < fields.length(); i++) {
            JSONObject f = fields.getJSONObject(i);
            ExistingBox b = new ExistingBox();
            b.page = f.optInt("page", -1);
            b.x = (float) f.optDouble("x");
            b.y = (float) f.optDouble("y");
            b.w = (float) f.optDouble("w");
            b.h = (float) f.optDouble("h");
            if (b.page >= 0 && b.w > 0 && b.h > 0) {
                out.add(b);
            }
        }
        return out;
    }

    private static List<TextChunk> extractText(PDDocument document) throws IOException {
        List<TextChunk> out = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> positions) throws IOException {
                if (positions.isEmpty()) {
                    return;
                }
                TextPosition first = positions.get(0);
                TextPosition last = positions.get(positions.size() - 1);
                TextChunk c = new TextChunk();
                c.page = getCurrentPageNo() - 1;
                c.text = text;
                // DirAdj 的 y 是由頁面上緣往下量；轉成與線段／方框相同的 PDF 座標（由下往上）。
                org.apache.pdfbox.pdmodel.common.PDRectangle crop = getCurrentPage().getCropBox();
                c.x = first.getXDirAdj() + crop.getLowerLeftX();
                c.y = crop.getUpperRightY() - first.getYDirAdj();
                c.w = last.getXDirAdj() + last.getWidthDirAdj() - first.getXDirAdj();
                c.h = first.getHeightDir();
                out.add(c);
            }
        };
        stripper.setSortByPosition(true);
        for (int i = 0; i < document.getNumberOfPages(); i++) {
            stripper.setStartPage(i + 1);
            stripper.setEndPage(i + 1);
            stripper.getText(document);
        }
        return out;
    }

    private static List<ShapeBox> extractShapes(PDDocument document) throws IOException {
        List<ShapeBox> out = new ArrayList<>();
        for (int i = 0; i < document.getNumberOfPages(); i++) {
            PDPage page = document.getPage(i);
            ShapeCollector collector = new ShapeCollector(page);
            collector.processPage(page);
            for (ShapeBox s : collector.shapes) {
                s.page = i;
                classify(s);
                if (s.underline || s.checkbox || s.rectField || s.cellCandidate
                        || (!s.fromLine && s.h >= MIN_BOX_H && s.w >= MIN_BOX_W)) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    private static void classify(ShapeBox s) {
        s.underline = false;
        s.checkbox = false;
        s.rectField = false;
        s.cellCandidate = false;
        if (s.w >= MIN_LINE_LEN && s.h <= 3f && s.fromLine) {
            s.underline = true;
            s.h = Math.max(s.h, 10f);
            return;
        }
        if (s.w >= 8f && s.h >= 8f && s.w <= 14f && s.h <= 14f && Math.abs(s.w - s.h) <= 3f) {
            s.checkbox = true;
            return;
        }
        if (s.w >= MIN_BOX_W && s.h >= MIN_BOX_H && s.w <= 26f && s.h <= 26f
                && Math.abs(s.w - s.h) <= 3f) {
            s.cellCandidate = true;
            return;
        }
        if (s.w >= MIN_BOX_W && s.h >= MIN_BOX_H && s.h <= 28f) {
            s.rectField = true;
        }
    }

    private static double round(float v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static final class Draft {
        String id;
        int page;
        float x;
        float y;
        float w;
        float h;
        String type;
        String label;
        String suggestedKey = "";
        int confidence;
        boolean lowConfidence = true;
        int cellIndex = -1;
    }

    private static final class ExistingBox {
        int page;
        float x;
        float y;
        float w;
        float h;
    }

    private static final class TextChunk {
        int page;
        String text;
        float x;
        float y;
        float w;
        float h;
    }

    static final class ShapeBox {
        int page;
        float x;
        float y;
        float w;
        float h;
        boolean fromLine;
        boolean underline;
        boolean checkbox;
        boolean rectField;
        boolean cellCandidate;
    }

    private static final class ShapeCollector extends PDFGraphicsStreamEngine {
        private final List<ShapeBox> shapes = new ArrayList<>();
        private final List<Point2D.Float> path = new ArrayList<>();
        private Point2D.Float current;

        ShapeCollector(PDPage page) {
            super(page);
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) throws IOException {
            float minX = (float) Math.min(Math.min(p0.getX(), p1.getX()), Math.min(p2.getX(), p3.getX()));
            float maxX = (float) Math.max(Math.max(p0.getX(), p1.getX()), Math.max(p2.getX(), p3.getX()));
            float minY = (float) Math.min(Math.min(p0.getY(), p1.getY()), Math.min(p2.getY(), p3.getY()));
            float maxY = (float) Math.max(Math.max(p0.getY(), p1.getY()), Math.max(p2.getY(), p3.getY()));
            addBox(minX, minY, maxX - minX, maxY - minY, false);
        }

        @Override
        public void moveTo(float x, float y) throws IOException {
            current = new Point2D.Float(x, y);
            path.clear();
            path.add(current);
        }

        @Override
        public void lineTo(float x, float y) throws IOException {
            if (current != null) {
                ShapeBox line = lineBox(current.x, current.y, x, y);
                if (line != null) {
                    shapes.add(line);
                }
            }
            current = new Point2D.Float(x, y);
            path.add(current);
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) throws IOException {
            current = new Point2D.Float(x3, y3);
            path.add(current);
        }

        @Override
        public Point2D getCurrentPoint() throws IOException {
            return current == null ? new Point2D.Float(0, 0) : current;
        }

        @Override
        public void closePath() throws IOException {
            if (path.size() >= 2) {
                Point2D.Float a = path.get(0);
                Point2D.Float b = path.get(path.size() - 1);
                ShapeBox line = lineBox(a.x, a.y, b.x, b.y);
                if (line != null) {
                    shapes.add(line);
                }
            }
        }

        @Override
        public void endPath() throws IOException {
            path.clear();
            current = null;
        }

        @Override
        public void strokePath() throws IOException {
            if (path.size() >= 2) {
                float minX = Float.MAX_VALUE;
                float minY = Float.MAX_VALUE;
                float maxX = -Float.MAX_VALUE;
                float maxY = -Float.MAX_VALUE;
                for (Point2D.Float p : path) {
                    minX = Math.min(minX, p.x);
                    minY = Math.min(minY, p.y);
                    maxX = Math.max(maxX, p.x);
                    maxY = Math.max(maxY, p.y);
                }
                addBox(minX, minY, maxX - minX, maxY - minY, false);
            }
            endPath();
        }

        @Override
        public void fillPath(int windingRule) throws IOException {
            strokePath();
        }

        @Override
        public void fillAndStrokePath(int windingRule) throws IOException {
            strokePath();
        }

        @Override
        public void clip(int windingRule) throws IOException {
        }

        @Override
        public void drawImage(PDImage pdImage) throws IOException {
        }

        @Override
        public void shadingFill(COSName shadingName) throws IOException {
        }

        private void addBox(float x, float y, float w, float h, boolean fromLine) {
            if (w < 2f && h < 2f) {
                return;
            }
            if (w < 1f && h >= MIN_BOX_H) {
                w = 1f;
            }
            ShapeBox s = new ShapeBox();
            s.x = x;
            s.y = y;
            s.w = w;
            s.h = h;
            s.fromLine = fromLine;
            shapes.add(s);
        }

        private static ShapeBox lineBox(float x1, float y1, float x2, float y2) {
            if (Math.abs(y1 - y2) <= LINE_TOL && Math.abs(x2 - x1) >= MIN_LINE_LEN) {
                float x = Math.min(x1, x2);
                float y = Math.min(y1, y2);
                ShapeBox s = new ShapeBox();
                s.x = x;
                s.y = y - 1f;
                s.w = Math.abs(x2 - x1);
                s.h = 2f;
                s.fromLine = true;
                return s;
            }
            return null;
        }
    }
}