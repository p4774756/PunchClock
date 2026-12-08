package com.example.plugin.pdftagger;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PdfFieldDetectorTest {

    @Test
    public void detectsLinesBoxesCheckboxAndTenCells() throws Exception {
        try (PDDocument doc = Loader.loadPDF(DetectSamplePdf.bytes())) {
            JSONArray drafts = PdfFieldDetector.detect(doc, new JSONArray());
            assertTrue(drafts.length() >= 4);
            int cells = 0;
            boolean underline = false;
            boolean rect = false;
            boolean check = false;
            for (int i = 0; i < drafts.length(); i++) {
                JSONObject d = drafts.getJSONObject(i);
                if ("checkbox".equals(d.getString("type"))) {
                    check = true;
                }
                if ("text".equals(d.getString("type"))) {
                    if (d.getDouble("w") >= 100 && d.getDouble("h") <= 25) {
                        rect = true;
                    }
                    if (d.optInt("cellIndex", -1) >= 0) {
                        cells++;
                    } else if (d.getDouble("w") >= 120) {
                        underline = true;
                    }
                }
            }
            assertTrue(underline);
            assertTrue(rect);
            assertTrue(check);
            assertEquals(10, cells);
            for (int i = 0; i < drafts.length(); i++) {
                JSONObject d = drafts.getJSONObject(i);
                int idx = d.optInt("cellIndex", -1);
                if (idx >= 0) {
                    assertEquals("#data.code#" + idx, d.getString("suggestedKey"));
                    assertEquals("code", d.getString("label"));
                    assertTrue(d.getBoolean("lowConfidence"));
                }
            }
        }
    }

    @Test
    public void labelsComeFromTextLeftOfTheBlank() throws Exception {
        try (PDDocument doc = Loader.loadPDF(DetectSamplePdf.bytes())) {
            JSONArray drafts = PdfFieldDetector.detect(doc, new JSONArray());
            int textNotCell = 0;
            for (int i = 0; i < drafts.length(); i++) {
                JSONObject d = drafts.getJSONObject(i);
                if (d.optInt("cellIndex", -1) >= 0 || !"text".equals(d.getString("type"))) {
                    continue;
                }
                textNotCell++;
                if (d.getDouble("y") > 700) {
                    assertEquals("name:", d.getString("label"));
                } else {
                    assertEquals("note", d.getString("label"));
                }
            }
            // 底線一個、矩形框一個；矩形框的上下邊不可再被當成底線
            assertEquals(2, textNotCell);
        }
    }

    @Test
    public void dtoTurnsLabelsIntoKeysAndCellsIntoIndexedPaths() throws Exception {
        JSONArray dto = JavaDtoParser.parseSources(java.util.Collections.singletonMap("Fake.java", ""
                + "package fake;\n"
                + "public class Fake {\n"
                + "  private static final long serialVersionUID = 1L;\n"
                + "  /** name */\n"
                + "  private String holderName;\n"
                + "  /** code */\n"
                + "  private String idNo = \"\";\n"
                + "}\n"));
        assertEquals(2, dto.length());
        try (PdfSession session = PdfSession.open("sample.pdf", DetectSamplePdf.bytes(), "")) {
            JSONArray drafts = session.detectDraftFields(dto, new JSONObject());
            boolean nameMatched = false;
            int cells = 0;
            for (int i = 0; i < drafts.length(); i++) {
                JSONObject d = drafts.getJSONObject(i);
                int idx = d.optInt("cellIndex", -1);
                if (idx >= 0) {
                    assertEquals("#data.idNo#" + idx, d.getString("suggestedKey"));
                    assertFalse(d.getBoolean("lowConfidence"));
                    cells++;
                } else if ("name:".equals(d.getString("label"))) {
                    assertEquals("#data.holderName", d.getString("suggestedKey"));
                    assertFalse(d.getBoolean("lowConfidence"));
                    nameMatched = true;
                }
            }
            assertTrue(nameMatched);
            assertEquals(10, cells);
        }
    }

    @Test
    public void skipsOverlappingExistingFields() throws Exception {
        byte[] pdf = DetectSamplePdf.bytes();
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDAcroForm form = new PDAcroForm(doc);
            doc.getDocumentCatalog().setAcroForm(form);
            PDPage page = doc.getPage(0);
            PDTextField field = new PDTextField(form);
            field.setPartialName("code0");
            field.getWidgets().get(0).setRectangle(new PDRectangle(130, 558, 18, 18));
            field.getWidgets().get(0).setPage(page);
            page.getAnnotations().add(field.getWidgets().get(0));
            form.getFields().add(field);

            JSONArray existing = new JSONArray();
            JSONObject box = new JSONObject();
            box.put("page", 0);
            box.put("x", 130);
            box.put("y", 558);
            box.put("w", 18);
            box.put("h", 18);
            existing.put(box);

            JSONArray drafts = PdfFieldDetector.detect(doc, existing);
            int cells = 0;
            for (int i = 0; i < drafts.length(); i++) {
                if (drafts.getJSONObject(i).optInt("cellIndex", -1) >= 0) {
                    cells++;
                }
            }
            assertEquals(9, cells);
        }
    }

    @Test
    public void acceptCreatesFieldsAndSaveKeepsThem() throws Exception {
        try (PdfSession session = PdfSession.open("sample.pdf", DetectSamplePdf.bytes(), "")) {
            JSONArray drafts = session.detectDraftFields(new JSONArray(), new JSONObject());
            assertTrue(drafts.length() > 0);
            JSONObject first = null;
            for (int i = 0; i < drafts.length(); i++) {
                JSONObject d = drafts.getJSONObject(i);
                if (d.optInt("cellIndex", -1) < 0 && "text".equals(d.getString("type"))
                        && d.getDouble("w") >= 120) {
                    first = d;
                    break;
                }
            }
            assertTrue(first != null);
            session.createField("text", "#data.fullName", first.getInt("page"),
                    (float) first.getDouble("x"), (float) first.getDouble("y"),
                    (float) first.getDouble("w"), (float) first.getDouble("h"), "");
            byte[] saved = session.pdfBytes();
            try (PDDocument again = Loader.loadPDF(saved)) {
                PDAcroForm form = again.getDocumentCatalog().getAcroForm();
                assertTrue(form != null && form.getField("#data.fullName") != null);
            }
            try (PdfSession reopened = PdfSession.open("sample.pdf", saved, "")) {
                JSONArray again = reopened.detectDraftFields(new JSONArray(), new JSONObject());
                assertEquals(drafts.length() - 1, again.length());
            }
        }
    }
}