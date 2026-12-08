package com.example.plugin.pdftagger;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDCheckBox;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.pdmodel.interactive.form.PDNonTerminalField;
import org.apache.pdfbox.pdmodel.interactive.form.PDPushButton;
import org.apache.pdfbox.pdmodel.interactive.form.PDRadioButton;
import org.apache.pdfbox.pdmodel.interactive.form.PDTerminalField;
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.json.JSONArray;
import org.json.JSONObject;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一份打開中的 PDF（只在記憶體）。欄位以 AcroForm 儲存，存檔時不壓平。
 * SysHelper 本機外掛（#1276）：從本機資料夾讀進來，存回同一個檔案；PDFBox 暫存只放記憶體。
 */
public final class PdfSession implements AutoCloseable {

    private static final int PRINT_FLAG = 4;
    private static final int RADIO_FLAG = 1 << 15;
    private static final int PUSH_FLAG = 1 << 16;
    /** 每份最多快取幾頁預覽 PNG。 */
    static final int MAX_CACHED_PAGES = 5;
    private static final int RENDER_DPI = 110;

    static {
        // ImageIO 預設會把編碼中的影像暫存到 java.io.tmpdir；關掉才能保證預覽不落地。
        ImageIO.setUseCache(false);
    }

    private final String fileName;
    private final PDDocument document;
    private final IdentityHashMap<COSDictionary, String> ids = new IdentityHashMap<>();
    private final Map<Integer, byte[]> pagePng = new LinkedHashMap<Integer, byte[]>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, byte[]> eldest) {
            return size() > MAX_CACHED_PAGES;
        }
    };
    private int seq;

    private PdfSession(String fileName, PDDocument document) {
        this.fileName = fileName;
        this.document = document;
    }

    /** 從上傳的位元組開啟（只用記憶體暫存）。 */
    public static PdfSession open(String fileName, byte[] bytes, String password) throws IOException {
        PDDocument document;
        try {
            document = Loader.loadPDF(bytes, password == null ? "" : password, null, null,
                    IOUtils.createMemoryOnlyStreamCache());
        } catch (InvalidPasswordException e) {
            throw new IllegalArgumentException("這份 PDF 有開啟密碼");
        }
        return new PdfSession(fileName, document);
    }

    public String fileName() {
        return fileName;
    }

    public JSONObject describe() throws IOException {
        JSONObject json = new JSONObject();
        json.put("fileName", fileName);
        JSONArray pages = new JSONArray();
        for (PDPage page : document.getPages()) {
            PDRectangle box = page.getCropBox();
            JSONObject p = new JSONObject();
            p.put("width", round(box.getWidth()));
            p.put("height", round(box.getHeight()));
            pages.put(p);
        }
        json.put("pages", pages);
        json.put("fields", fieldsJson());
        return json;
    }

    public byte[] pagePng(int pageIndex) throws IOException {
        if (pageIndex < 0 || pageIndex >= document.getNumberOfPages()) {
            throw new IllegalArgumentException("頁碼超出範圍");
        }
        synchronized (pagePng) {
            byte[] cached = pagePng.get(pageIndex);
            if (cached != null) {
                return cached;
            }
        }
        byte[] bytes = renderPage(pageIndex, RENDER_DPI);
        synchronized (pagePng) {
            pagePng.put(pageIndex, bytes);
        }
        return bytes;
    }

    static final int BASE_DPI = RENDER_DPI;
    static final int MAX_DPI = 330;

    int pageCount() {
        return document.getNumberOfPages();
    }

    /** 以指定解析度畫一頁（不經過本 session 的小快取；共用快取由 PdfTaggerServer 管理）。 */
    byte[] renderPage(int pageIndex, int dpi) throws IOException {
        if (pageIndex < 0 || pageIndex >= document.getNumberOfPages()) {
            throw new IllegalArgumentException("頁碼超出範圍");
        }
        PDFRenderer renderer = new PDFRenderer(document);
        BufferedImage image = renderer.renderImageWithDPI(pageIndex, dpi);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", out);
        image.flush();
        byte[] bytes = out.toByteArray();
        synchronized (pagePng) {
            pagePng.put(pageIndex, bytes);
        }
        return bytes;
    }

    public JSONArray createField(String type, String name, int page, float x, float y, float w, float h, String onValue)
            throws IOException {
        requireBox(page, w, h);
        String fq = normalizeName(name);
        String kind = normalizeType(type);
        if (("checkbox".equals(kind) || "radio".equals(kind)) && (onValue == null || onValue.trim().isEmpty())) {
            throw new IllegalArgumentException("勾選欄位要填匯出值，例如 Y、1、TW");
        }
        PDAcroForm form = ensureForm();
        COSDictionary parent = ensureParent(form, parentParts(fq));
        String partial = partialName(fq);
        PDField existing = findTerminal(fq);
        if (existing != null) {
            if (!kind.equals(typeOf(existing.getCOSObject()))) {
                throw new IllegalArgumentException("已有同名欄位，類型是 " + typeLabel(typeOf(existing.getCOSObject())));
            }
            if ("signature".equals(kind)) {
                throw new IllegalArgumentException("簽名不能共用名字。" + fq + " 已經有了，請改成 " + nextSignatureName());
            }
            addWidget(existing.getCOSObject(), page(page), rect(x, y, w, h), onValue, kind);
        } else {
            PDTerminalField created = newTerminal(form, kind);
            created.setPartialName(partial);
            PDAnnotationWidget widget = created.getWidgets().get(0);
            widget.setRectangle(rect(x, y, w, h));
            PDPage pdPage = page(page);
            widget.setPage(pdPage);
            widget.setPrinted(true);
            if ("checkbox".equals(kind) || "radio".equals(kind)) {
                writeOnValue(widget.getCOSObject(), onValue.trim());
            }
            pdPage.getAnnotations().add(widget);
            attach(created.getCOSObject(), parent, form);
        }
        return fieldsJson();
    }

    public JSONArray updateField(String id, String name, int page, float x, float y, float w, float h, String onValue)
            throws IOException {
        requireBox(page, w, h);
        COSDictionary widget = widget(id);
        COSDictionary field = owner(widget);
        String fq = normalizeName(name);
        String current = fullyQualified(field);
        if (!fq.equals(current)) {
            PDField other = findTerminal(fq);
            if (other != null && other.getCOSObject() != field) {
                throw new IllegalArgumentException("已有同名欄位 " + fq);
            }
            String kind = typeOf(field);
            if (("checkbox".equals(kind) || "radio".equals(kind))
                    && (onValue == null || onValue.trim().isEmpty())
                    && readOnValue(widget) == null) {
                throw new IllegalArgumentException("勾選欄位要填匯出值");
            }
            if ("signature".equals(kind) && widgetCount(field) > 1) {
                separateSignature(widget, field, fq);
            } else {
                retarget(field, fq);
            }
        }
        moveWidget(widget, page(page), rect(x, y, w, h));
        String kind = typeOf(field);
        if (("checkbox".equals(kind) || "radio".equals(kind)) && onValue != null && !onValue.trim().isEmpty()) {
            writeOnValue(widget, onValue.trim());
        }
        return fieldsJson();
    }

    public JSONArray deleteField(String id) throws IOException {
        COSDictionary widget = widget(id);
        COSDictionary field = owner(widget);
        removeAnnotation(widget);
        COSArray kids = field.getCOSArray(COSName.KIDS);
        if (kids != null) {
            removeFromArray(kids, widget);
            if (kids.size() == 0) {
                detach(field);
            }
        } else if (widget == field || widget.getCOSObject() == field.getCOSObject()) {
            detach(field);
        } else {
            detach(field);
        }
        return fieldsJson();
    }

    /** 分析版面產生草稿欄位（不寫入 PDF）；可依 DTO 與學習字典推薦 key。 */
    public JSONArray detectDraftFields(JSONArray dtoFields, JSONObject dictionary) throws IOException {
        JSONArray drafts = PdfFieldDetector.detect(document, fieldsJson());
        if (dtoFields == null) {
            dtoFields = new JSONArray();
        }
        if (dictionary == null) {
            dictionary = new JSONObject();
        }
        return FieldKeyMatcher.matchDrafts(drafts, dtoFields, dictionary);
    }

    public byte[] pdfBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    @Override
    public void close() throws IOException {
        synchronized (pagePng) {
            pagePng.clear();
        }
        document.close();
    }

    private JSONArray fieldsJson() throws IOException {
        PDAcroForm form = document.getDocumentCatalog().getAcroForm(null);
        List<JSONObject> rows = new ArrayList<>();
        if (form == null) {
            return new JSONArray();
        }
        Map<COSDictionary, Integer> pageIndex = pageIndex();
        for (PDField field : form.getFieldTree()) {
            if (field instanceof PDNonTerminalField) {
                continue;
            }
            String name = field.getFullyQualifiedName();
            String type = typeOf(field.getCOSObject());
            List<PDAnnotationWidget> widgets = field.getWidgets();
            if (widgets == null || widgets.isEmpty()) {
                continue;
            }
            int n = 0;
            for (PDAnnotationWidget widget : widgets) {
                PDRectangle box = widget.getRectangle();
                if (box == null) {
                    n++;
                    continue;
                }
                Integer page = pageIndex.get(widget.getCOSObject());
                if (page == null && widget.getPage() != null) {
                    page = indexOf(widget.getPage());
                }
                JSONObject row = new JSONObject();
                row.put("id", idOf(widget.getCOSObject()));
                row.put("name", name == null ? "" : name);
                row.put("type", type);
                row.put("page", page == null ? -1 : page);
                row.put("x", round(box.getLowerLeftX()));
                row.put("y", round(box.getLowerLeftY()));
                row.put("w", round(box.getWidth()));
                row.put("h", round(box.getHeight()));
                String on = readOnValue(widget.getCOSObject());
                row.put("onValue", on == null ? "" : on);
                row.put("widget", n);
                rows.add(row);
                n++;
            }
        }
        rows.sort(Comparator
                .comparingInt((JSONObject o) -> o.getInt("page"))
                .thenComparing(Comparator.comparingDouble((JSONObject o) -> o.getDouble("y")).reversed())
                .thenComparingDouble(o -> o.getDouble("x")));
        JSONArray array = new JSONArray();
        for (JSONObject row : rows) {
            array.put(row);
        }
        return array;
    }

    private PDAcroForm ensureForm() {
        PDAcroForm form = document.getDocumentCatalog().getAcroForm(null);
        if (form != null) {
            return form;
        }
        form = new PDAcroForm(document);
        document.getDocumentCatalog().setAcroForm(form);
        PDResources resources = new PDResources();
        COSDictionary fonts = new COSDictionary();
        COSDictionary helvetica = new COSDictionary();
        helvetica.setItem(COSName.TYPE, COSName.FONT);
        helvetica.setItem(COSName.SUBTYPE, COSName.TYPE1);
        helvetica.setName(COSName.BASE_FONT, "Helvetica");
        helvetica.setItem(COSName.ENCODING, COSName.WIN_ANSI_ENCODING);
        fonts.setItem(COSName.getPDFName("Helv"), helvetica);
        resources.getCOSObject().setItem(COSName.FONT, fonts);
        form.setDefaultResources(resources);
        form.setDefaultAppearance("/Helv 10 Tf 0 g");
        form.setNeedAppearances(false);
        return form;
    }

    private PDTerminalField newTerminal(PDAcroForm form, String kind) {
        switch (kind) {
            case "checkbox":
                return new PDCheckBox(form);
            case "radio":
                PDRadioButton radio = new PDRadioButton(form);
                radio.getCOSObject().setFlag(COSName.FF, RADIO_FLAG, true);
                return radio;
            case "signature":
                return new PDPushButton(form);
            case "text":
                return new PDTextField(form);
            default:
                throw new IllegalArgumentException("不支援的欄位類型");
        }
    }

    private void addWidget(COSDictionary field, PDPage pdPage, PDRectangle rectangle, String onValue, String kind)
            throws IOException {
        if (field.getCOSArray(COSName.KIDS) == null && isWidget(field)) {
            splitCombined(field);
        }
        COSArray kids = field.getCOSArray(COSName.KIDS);
        if (kids == null) {
            kids = new COSArray();
            field.setItem(COSName.KIDS, kids);
        }
        COSDictionary widget = new COSDictionary();
        widget.setItem(COSName.TYPE, COSName.ANNOT);
        widget.setItem(COSName.SUBTYPE, COSName.WIDGET);
        widget.setItem(COSName.RECT, rectangle);
        widget.setInt(COSName.F, PRINT_FLAG);
        widget.setItem(COSName.P, pdPage);
        widget.setItem(COSName.PARENT, field);
        if ("checkbox".equals(kind) || "radio".equals(kind)) {
            writeOnValue(widget, onValue.trim());
        }
        kids.add(widget);
        pdPage.getAnnotations().add(new PDAnnotationWidget(widget));
    }

    /**
     * 單一欄位同時也是註解時，要再加一格，先把註解拆成 Kid。
     */
    private void splitCombined(COSDictionary field) throws IOException {
        COSDictionary kid = new COSDictionary();
        kid.setItem(COSName.TYPE, COSName.ANNOT);
        kid.setItem(COSName.SUBTYPE, COSName.WIDGET);
        for (COSName key : new COSName[]{COSName.RECT, COSName.AP, COSName.AS, COSName.MK, COSName.BS, COSName.P, COSName.F, COSName.Q}) {
            if (field.containsKey(key)) {
                kid.setItem(key, field.getDictionaryObject(key));
                field.removeItem(key);
            }
        }
        field.removeItem(COSName.SUBTYPE);
        if (COSName.ANNOT.equals(field.getCOSName(COSName.TYPE))) {
            field.removeItem(COSName.TYPE);
        }
        kid.setItem(COSName.PARENT, field);
        replaceAnnotation(field, kid);
        COSArray kids = new COSArray();
        kids.add(kid);
        field.setItem(COSName.KIDS, kids);
    }

    private int widgetCount(COSDictionary field) {
        COSArray kids = field.getCOSArray(COSName.KIDS);
        if (kids == null) {
            return 1;
        }
        int count = 0;
        for (int i = 0; i < kids.size(); i++) {
            if (kids.getObject(i) instanceof COSDictionary) {
                count++;
            }
        }
        return count;
    }

    /** 同一個簽名欄位上的某一格改名時，只把那一格拆成自己的欄位。 */
    private void separateSignature(COSDictionary widget, COSDictionary field, String fq) throws IOException {
        COSArray kids = field.getCOSArray(COSName.KIDS);
        removeFromArray(kids, widget);
        if (kids == null || kids.size() == 0) {
            detach(field);
        }
        if (field.containsKey(COSName.FT)) {
            widget.setItem(COSName.FT, field.getItem(COSName.FT));
        }
        if (field.containsKey(COSName.FF)) {
            widget.setItem(COSName.FF, field.getItem(COSName.FF));
        }
        widget.removeItem(COSName.PARENT);
        widget.setString(COSName.T, partialName(fq));
        PDAcroForm form = ensureForm();
        attach(widget, ensureParent(form, parentParts(fq)), form);
    }

    private String nextSignatureName() {
        int n = 1;
        String name = signName(n);
        while (findTerminal(name) != null) {
            n++;
            name = signName(n);
        }
        return name;
    }

    private static String signName(int n) {
        return String.format("#SIGN_%02d", n);
    }

    private void retarget(COSDictionary field, String fq) throws IOException {
        PDAcroForm form = ensureForm();
        detach(field);
        field.setString(COSName.T, partialName(fq));
        COSDictionary parent = ensureParent(form, parentParts(fq));
        attach(field, parent, form);
    }

    private void moveWidget(COSDictionary widget, PDPage pdPage, PDRectangle rectangle) throws IOException {
        widget.setItem(COSName.RECT, rectangle);
        COSDictionary oldPage = pageDict(widget);
        if (oldPage != pdPage.getCOSObject()) {
            removeAnnotation(widget);
            widget.setItem(COSName.P, pdPage);
            pdPage.getAnnotations().add(new PDAnnotationWidget(widget));
        } else {
            widget.setItem(COSName.P, pdPage);
        }
    }

    private COSDictionary ensureParent(PDAcroForm form, List<String> parts) {
        COSArray fields = rootFields(form);
        COSDictionary parent = null;
        COSArray kids = fields;
        for (String part : parts) {
            COSDictionary found = findChild(kids, part);
            if (found == null) {
                found = new COSDictionary();
                found.setString(COSName.T, part);
                if (parent != null) {
                    found.setItem(COSName.PARENT, parent);
                }
                kids.add(found);
            }
            COSArray next = found.getCOSArray(COSName.KIDS);
            if (next == null) {
                next = new COSArray();
                found.setItem(COSName.KIDS, next);
            }
            parent = found;
            kids = next;
        }
        return parent;
    }

    private COSDictionary findChild(COSArray kids, String name) {
        if (kids == null) {
            return null;
        }
        for (int i = 0; i < kids.size(); i++) {
            COSBase base = kids.getObject(i);
            if (base instanceof COSDictionary) {
                COSDictionary dict = (COSDictionary) base;
                if (name.equals(dict.getString(COSName.T))) {
                    return dict;
                }
            }
        }
        return null;
    }

    private void attach(COSDictionary field, COSDictionary parent, PDAcroForm form) {
        if (parent == null) {
            rootFields(form).add(field);
            field.removeItem(COSName.PARENT);
        } else {
            COSArray kids = parent.getCOSArray(COSName.KIDS);
            if (kids == null) {
                kids = new COSArray();
                parent.setItem(COSName.KIDS, kids);
            }
            kids.add(field);
            field.setItem(COSName.PARENT, parent);
        }
    }

    private void detach(COSDictionary field) {
        COSDictionary parent = parentDict(field);
        if (parent != null) {
            removeFromArray(parent.getCOSArray(COSName.KIDS), field);
        }
        PDAcroForm form = document.getDocumentCatalog().getAcroForm(null);
        if (form != null) {
            removeFromArray(form.getCOSObject().getCOSArray(COSName.FIELDS), field);
        }
        field.removeItem(COSName.PARENT);
    }

    private COSArray rootFields(PDAcroForm form) {
        COSArray fields = form.getCOSObject().getCOSArray(COSName.FIELDS);
        if (fields == null) {
            fields = new COSArray();
            form.getCOSObject().setItem(COSName.FIELDS, fields);
        }
        return fields;
    }

    private PDField findTerminal(String fq) {
        PDAcroForm form = document.getDocumentCatalog().getAcroForm(null);
        if (form == null || fq == null) {
            return null;
        }
        for (PDField field : form.getFieldTree()) {
            if (field instanceof PDNonTerminalField) {
                continue;
            }
            if (fq.equals(field.getFullyQualifiedName())) {
                return field;
            }
        }
        return null;
    }

    private String fullyQualified(COSDictionary field) {
        String name = field.getString(COSName.T);
        COSDictionary parent = parentDict(field);
        if (parent == null) {
            return name == null ? "" : name;
        }
        String parentName = fullyQualified(parent);
        if (name == null || name.isEmpty()) {
            return parentName;
        }
        if (parentName.isEmpty()) {
            return name;
        }
        return parentName + "." + name;
    }

    private COSDictionary owner(COSDictionary widget) {
        COSDictionary current = widget;
        while (current != null) {
            if (current.containsKey(COSName.FT) || isWidget(current) && current.containsKey(COSName.T)) {
                if (current.containsKey(COSName.FT) || current.getCOSArray(COSName.KIDS) == null) {
                    return current;
                }
            }
            if (current.containsKey(COSName.FT)) {
                return current;
            }
            COSDictionary parent = parentDict(current);
            if (parent == null) {
                break;
            }
            current = parent;
        }
        return widget;
    }

    private static boolean isWidget(COSDictionary dict) {
        return COSName.WIDGET.equals(dict.getCOSName(COSName.SUBTYPE));
    }

    private String typeOf(COSDictionary field) {
        String ft = inheritedName(field, COSName.FT);
        int ff = inheritedInt(field, COSName.FF);
        if ("Btn".equals(ft)) {
            if ((ff & PUSH_FLAG) != 0) {
                return "signature";
            }
            if ((ff & RADIO_FLAG) != 0) {
                return "radio";
            }
            return "checkbox";
        }
        if ("Tx".equals(ft)) {
            return "text";
        }
        if ("Ch".equals(ft)) {
            return "choice";
        }
        if ("Sig".equals(ft)) {
            return "signature";
        }
        return "other";
    }

    private String inheritedName(COSDictionary dict, COSName key) {
        COSDictionary current = dict;
        while (current != null) {
            String name = current.getNameAsString(key);
            if (name != null) {
                return name;
            }
            current = parentDict(current);
        }
        return null;
    }

    private int inheritedInt(COSDictionary dict, COSName key) {
        COSDictionary current = dict;
        while (current != null) {
            if (current.containsKey(key)) {
                return current.getInt(key);
            }
            current = parentDict(current);
        }
        return 0;
    }

    private COSDictionary parentDict(COSDictionary dict) {
        COSBase parent = dict.getDictionaryObject(COSName.PARENT);
        if (parent instanceof COSDictionary && parent != dict) {
            return (COSDictionary) parent;
        }
        return null;
    }

    private void writeOnValue(COSDictionary widget, String onValue) throws IOException {
        String value = onValue.trim();
        if (value.isEmpty() || "Off".equalsIgnoreCase(value) || value.indexOf('.') >= 0 || value.indexOf(' ') >= 0) {
            throw new IllegalArgumentException("匯出值請用英文或數字，例如 Y、1、TW");
        }
        COSDictionary ap = widget.getCOSDictionary(COSName.AP);
        COSDictionary normal = ap == null ? null : ap.getCOSDictionary(COSName.N);
        if (normal != null) {
            COSName existing = null;
            for (COSName key : normal.keySet()) {
                if (!"Off".equals(key.getName())) {
                    existing = key;
                    break;
                }
            }
            if (existing != null && !existing.getName().equals(value)) {
                COSBase stream = normal.getDictionaryObject(existing);
                normal.removeItem(existing);
                normal.setItem(COSName.getPDFName(value), stream);
            } else if (existing == null) {
                normal.setItem(COSName.getPDFName("Off"), emptyForm(widget));
                normal.setItem(COSName.getPDFName(value), emptyForm(widget));
            }
        } else {
            normal = new COSDictionary();
            normal.setItem(COSName.getPDFName("Off"), emptyForm(widget));
            normal.setItem(COSName.getPDFName(value), emptyForm(widget));
            ap = new COSDictionary();
            ap.setItem(COSName.N, normal);
            widget.setItem(COSName.AP, ap);
        }
        widget.setName(COSName.AS, "Off");
    }

    private COSStream emptyForm(COSDictionary widget) throws IOException {
        PDRectangle box = rectangleOf(widget);
        float width = box == null ? 12 : Math.max(4, box.getWidth());
        float height = box == null ? 12 : Math.max(4, box.getHeight());
        COSStream stream = new COSStream();
        stream.setItem(COSName.TYPE, COSName.XOBJECT);
        stream.setName(COSName.SUBTYPE, "Form");
        COSArray bbox = new COSArray();
        bbox.add(COSInteger.get(0));
        bbox.add(COSInteger.get(0));
        bbox.add(COSInteger.get(Math.round(width)));
        bbox.add(COSInteger.get(Math.round(height)));
        stream.setItem(COSName.BBOX, bbox);
        try (OutputStream ignored = stream.createOutputStream()) {
            // 外觀留白。套印程式只讀 Off 以外的名稱來當匯出值。
        }
        return stream;
    }

    private String readOnValue(COSDictionary widget) {
        COSDictionary ap = widget.getCOSDictionary(COSName.AP);
        COSDictionary normal = ap == null ? null : ap.getCOSDictionary(COSName.N);
        if (normal == null) {
            return null;
        }
        for (COSName key : normal.keySet()) {
            if (!"Off".equals(key.getName())) {
                return key.getName();
            }
        }
        return null;
    }

    private void removeAnnotation(COSDictionary widget) throws IOException {
        for (PDPage pdPage : document.getPages()) {
            List<PDAnnotation> annotations = pdPage.getAnnotations();
            for (int i = annotations.size() - 1; i >= 0; i--) {
                if (annotations.get(i).getCOSObject() == widget) {
                    annotations.remove(i);
                }
            }
        }
    }

    private void replaceAnnotation(COSDictionary from, COSDictionary to) throws IOException {
        for (PDPage pdPage : document.getPages()) {
            List<PDAnnotation> annotations = pdPage.getAnnotations();
            for (int i = annotations.size() - 1; i >= 0; i--) {
                if (annotations.get(i).getCOSObject() == from) {
                    annotations.remove(i);
                    annotations.add(new PDAnnotationWidget(to));
                    if (!to.containsKey(COSName.P)) {
                        to.setItem(COSName.P, pdPage);
                    }
                }
            }
        }
    }

    private COSDictionary pageDict(COSDictionary widget) throws IOException {
        COSBase page = widget.getDictionaryObject(COSName.P);
        if (page instanceof COSDictionary) {
            return (COSDictionary) page;
        }
        for (PDPage pdPage : document.getPages()) {
            for (PDAnnotation annotation : pdPage.getAnnotations()) {
                if (annotation.getCOSObject() == widget) {
                    return pdPage.getCOSObject();
                }
            }
        }
        return null;
    }

    private Map<COSDictionary, Integer> pageIndex() throws IOException {
        Map<COSDictionary, Integer> map = new IdentityHashMap<>();
        int index = 0;
        for (PDPage pdPage : document.getPages()) {
            for (PDAnnotation annotation : pdPage.getAnnotations()) {
                map.put(annotation.getCOSObject(), index);
            }
            index++;
        }
        return map;
    }

    private int indexOf(PDPage target) {
        int index = 0;
        for (PDPage pdPage : document.getPages()) {
            if (pdPage.getCOSObject() == target.getCOSObject()) {
                return index;
            }
            index++;
        }
        return -1;
    }

    private PDPage page(int index) {
        if (index < 0 || index >= document.getNumberOfPages()) {
            throw new IllegalArgumentException("頁碼超出範圍");
        }
        return document.getPage(index);
    }

    private COSDictionary widget(String id) {
        for (Map.Entry<COSDictionary, String> entry : ids.entrySet()) {
            if (entry.getValue().equals(id)) {
                return entry.getKey();
            }
        }
        throw new IllegalArgumentException("找不到欄位，請重新整理");
    }

    private String idOf(COSDictionary dict) {
        String id = ids.get(dict);
        if (id == null) {
            id = "w" + (++seq);
            ids.put(dict, id);
        }
        return id;
    }

    private static void removeFromArray(COSArray array, COSDictionary target) {
        if (array == null) {
            return;
        }
        for (int i = array.size() - 1; i >= 0; i--) {
            if (array.getObject(i) == target) {
                array.remove(i);
            }
        }
    }

    private static PDRectangle rect(float x, float y, float w, float h) {
        return new PDRectangle(x, y, w, h);
    }

    private static PDRectangle rectangleOf(COSDictionary widget) {
        COSBase rect = widget.getDictionaryObject(COSName.RECT);
        if (rect instanceof COSArray) {
            return new PDRectangle((COSArray) rect);
        }
        return null;
    }

    private static void requireBox(int page, float w, float h) {
        if (page < 0) {
            throw new IllegalArgumentException("請先選頁面");
        }
        if (w < 4 || h < 4) {
            throw new IllegalArgumentException("欄位框太小");
        }
    }

    private static String normalizeName(String name) {
        if (name == null) {
            throw new IllegalArgumentException("請填欄位名稱");
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.startsWith(".") || trimmed.endsWith(".") || trimmed.contains("..")) {
            throw new IllegalArgumentException("欄位名稱不完整");
        }
        for (String part : trimmed.split("\\.", -1)) {
            if (part.isEmpty()) {
                throw new IllegalArgumentException("欄位名稱不完整");
            }
        }
        return trimmed;
    }

    private static String normalizeType(String type) {
        if ("text".equals(type) || "checkbox".equals(type) || "radio".equals(type) || "signature".equals(type)) {
            return type;
        }
        throw new IllegalArgumentException("類型請選文字、勾選、單選或簽名");
    }

    private static List<String> parentParts(String fq) {
        String[] parts = fq.split("\\.", -1);
        List<String> parents = new ArrayList<>();
        for (int i = 0; i < parts.length - 1; i++) {
            parents.add(parts[i]);
        }
        return parents;
    }

    private static String partialName(String fq) {
        int dot = fq.lastIndexOf('.');
        return dot < 0 ? fq : fq.substring(dot + 1);
    }

    private static String typeLabel(String type) {
        switch (type) {
            case "text":
                return "文字";
            case "checkbox":
                return "勾選";
            case "radio":
                return "單選";
            case "signature":
                return "簽名";
            default:
                return type;
        }
    }

    private static double round(float value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
