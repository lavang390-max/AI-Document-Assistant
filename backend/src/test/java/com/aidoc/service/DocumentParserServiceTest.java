package com.aidoc.service;

import com.aidoc.config.GeminiConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DocumentParserServiceTest {

    @TempDir
    Path tempDir;

    private DocumentParserService createParser() {
        GeminiConfig config = new GeminiConfig();
        config.setApiKey("");
        GeminiService geminiService = new GeminiService(config, new ObjectMapper());
        return new DocumentParserService(geminiService, config);
    }

    @Test
    void parseDocument_supportsTxtCsvDocxPptxXlsx() throws Exception {
        DocumentParserService parser = createParser();

        // TXT
        File txt = tempDir.resolve("note.txt").toFile();
        Files.writeString(txt.toPath(), "Noi dung TXT test", StandardCharsets.UTF_8);
        assertEquals("Noi dung TXT test", parser.parseDocument(txt, "note.txt").getPages().get(0).getText());

        // CSV
        File csv = tempDir.resolve("data.csv").toFile();
        Files.writeString(csv.toPath(), "Ma,Ten\nDT01,AI Doc\n", StandardCharsets.UTF_8);
        assertTrue(parser.parseDocument(csv, "data.csv").getPages().get(0).getText().contains("DT01"));

        // DOCX
        File docx = tempDir.resolve("sample.docx").toFile();
        try (XWPFDocument doc = new XWPFDocument(); FileOutputStream fos = new FileOutputStream(docx)) {
            doc.createParagraph().createRun().setText("Doan van Word DOCX");
            doc.write(fos);
        }
        assertTrue(parser.parseDocument(docx, "sample.docx").getPages().get(0).getText().contains("Doan van Word DOCX"));

        // PPTX
        File pptx = tempDir.resolve("slides.pptx").toFile();
        try (XMLSlideShow show = new XMLSlideShow(); FileOutputStream fos = new FileOutputStream(pptx)) {
            XSLFSlide slide = show.createSlide();
            XSLFTextBox box = slide.createTextBox();
            box.setText("Noi dung Slide 1");
            show.write(fos);
        }
        DocumentParserService.ParseResult pptxRes = parser.parseDocument(pptx, "slides.pptx");
        assertEquals(1, pptxRes.getTotalPages());
        assertTrue(pptxRes.getPages().get(0).getText().contains("Noi dung Slide 1"));

        // XLSX
        File xlsx = tempDir.resolve("sheet.xlsx").toFile();
        try (XSSFWorkbook wb = new XSSFWorkbook(); FileOutputStream fos = new FileOutputStream(xlsx)) {
            var sheet = wb.createSheet("BangDiem");
            var row = sheet.createRow(0);
            row.createCell(0).setCellValue("SinhVien");
            row.createCell(1).setCellValue("9.5");
            wb.write(fos);
        }
        DocumentParserService.ParseResult xlsxRes = parser.parseDocument(xlsx, "sheet.xlsx");
        assertTrue(xlsxRes.getPages().get(0).getText().contains("9.5"));
    }

    @Test
    void parseDocument_rejectsUnsupportedBinaryExtension() throws Exception {
        DocumentParserService parser = createParser();
        File bin = tempDir.resolve("archive.zip").toFile();
        Files.write(bin.toPath(), new byte[]{0x50, 0x4B, 0x03, 0x04});

        assertThrows(IllegalArgumentException.class, () -> parser.parseDocument(bin, "archive.zip"));
    }
}

