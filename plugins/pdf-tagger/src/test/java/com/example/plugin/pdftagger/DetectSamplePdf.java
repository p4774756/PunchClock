package com.example.plugin.pdftagger;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** 測試用假 PDF：底線、矩形框、勾選方框、一排 10 格。 */
final class DetectSamplePdf {

    private DetectSamplePdf() {
    }

    static byte[] bytes() throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.setFont(font, 12);
                cs.beginText();
                cs.newLineAtOffset(72, 720);
                cs.showText("name:");
                cs.endText();

                cs.setLineWidth(0.6f);
                cs.moveTo(130, 718);
                cs.lineTo(280, 718);
                cs.stroke();

                cs.beginText();
                cs.newLineAtOffset(72, 680);
                cs.showText("note");
                cs.endText();
                cs.addRect(130, 668, 150, 20);
                cs.stroke();

                cs.addRect(72, 620, 12, 12);
                cs.stroke();

                cs.beginText();
                cs.newLineAtOffset(72, 570);
                cs.showText("code");
                cs.endText();
                float startX = 130;
                float y = 558;
                for (int i = 0; i < 10; i++) {
                    cs.addRect(startX + i * 20, y, 18, 18);
                    cs.stroke();
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }
}