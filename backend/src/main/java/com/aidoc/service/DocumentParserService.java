package com.aidoc.service;

import com.aidoc.config.GeminiConfig;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xslf.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentParserService {

    private final GeminiService geminiService;
    private final GeminiConfig geminiConfig;

    private static final int MIN_TEXT_THRESHOLD_FOR_OCR = 30;
    private static final int MAX_OCR_PAGES = 12;
    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            ".txt", ".md", ".markdown", ".json", ".xml", ".html", ".htm", ".log", ".yaml", ".yml"
    );

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParsedPage {
        private int pageNumber;
        private String text;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParseResult {
        private int totalPages;
        private List<ParsedPage> pages;
    }

    public ParseResult parseDocument(File file, String filename) throws IOException {
        String lowerName = filename.toLowerCase();
        if (lowerName.endsWith(".pdf")) {
            return parsePdf(file);
        } else if (lowerName.endsWith(".docx")) {
            return parseDocx(file);
        } else if (lowerName.endsWith(".pptx")) {
            return parsePptx(file);
        } else if (lowerName.endsWith(".xlsx")) {
            return parseXlsx(file);
        } else if (lowerName.endsWith(".csv")) {
            return parseCsv(file);
        } else if (TEXT_EXTENSIONS.stream().anyMatch(lowerName::endsWith)) {
            return parseText(file);
        } else {
            throw new IllegalArgumentException(
                    "Định dạng file chưa được hỗ trợ (" + filename + "). Hỗ trợ: PDF, DOCX, PPTX, XLSX, CSV, TXT, MD."
            );
        }
    }

    private ParseResult parsePdf(File file) throws IOException {
        List<ParsedPage> pages = new ArrayList<>();
        List<Integer> pagesNeedingOcr = new ArrayList<>();
        List<byte[]> ocrImages = new ArrayList<>();

        try (PDDocument document = Loader.loadPDF(file)) {
            int totalPages = document.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            PDFRenderer renderer = null;

            for (int page = 1; page <= totalPages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(document).trim();

                if (pageText.replaceAll("\\s+", "").length() < MIN_TEXT_THRESHOLD_FOR_OCR
                        && geminiConfig.hasApiKey()
                        && pagesNeedingOcr.size() < MAX_OCR_PAGES) {
                    if (renderer == null) {
                        renderer = new PDFRenderer(document);
                    }
                    try {
                        BufferedImage image = renderer.renderImageWithDPI(page - 1, 120f);
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        ImageIO.write(image, "jpg", baos);
                        pagesNeedingOcr.add(page);
                        ocrImages.add(baos.toByteArray());
                    } catch (Exception e) {
                        log.warn("Failed to render PDF page {} for OCR: {}", page, e.getMessage());
                    }
                }

                pages.add(new ParsedPage(page, pageText));
            }

            // Chạy Gemini OCR song song tối đa 4 luồng để tránh chờ lâu
            if (!pagesNeedingOcr.isEmpty()) {
                ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, pagesNeedingOcr.size()));
                try {
                    List<Future<String>> futures = new ArrayList<>(pagesNeedingOcr.size());
                    for (int i = 0; i < pagesNeedingOcr.size(); i++) {
                        final int pageNum = pagesNeedingOcr.get(i);
                        final byte[] imgBytes = ocrImages.get(i);
                        futures.add(pool.submit(() -> geminiService.extractTextFromImage(imgBytes, "image/jpeg", pageNum)));
                    }
                    for (int i = 0; i < pagesNeedingOcr.size(); i++) {
                        int pageNum = pagesNeedingOcr.get(i);
                        try {
                            String ocrText = futures.get(i).get(35, TimeUnit.SECONDS);
                            if (ocrText != null && !ocrText.isBlank()) {
                                ParsedPage target = pages.get(pageNum - 1);
                                String existing = target.getText();
                                target.setText(existing.isEmpty() ? ocrText : existing + "\n\n" + ocrText);
                            }
                        } catch (Exception e) {
                            log.warn("Parallel OCR failed for page {}: {}", pageNum, e.getMessage());
                        }
                    }
                } finally {
                    pool.shutdownNow();
                }
            }

            pages.removeIf(p -> p.getText() == null || p.getText().trim().isEmpty());
            return new ParseResult(totalPages, pages);
        }
    }

    private ParseResult parsePptx(File file) throws IOException {
        List<ParsedPage> pages = new ArrayList<>();
        try (FileInputStream fis = new FileInputStream(file);
             XMLSlideShow pptx = new XMLSlideShow(fis)) {
            List<XSLFSlide> slides = pptx.getSlides();
            int totalSlides = slides.size();

            for (int i = 0; i < totalSlides; i++) {
                XSLFSlide slide = slides.get(i);
                StringBuilder sb = new StringBuilder();
                extractShapesText(slide.getShapes(), sb);

                // Đọc thêm ghi chú thuyết trình (Speaker Notes) nếu có
                if (slide.getNotes() != null) {
                    StringBuilder notesSb = new StringBuilder();
                    extractShapesText(slide.getNotes().getShapes(), notesSb);
                    String notes = notesSb.toString().trim();
                    if (!notes.isEmpty()) {
                        sb.append("\n[Ghi chú slide]: ").append(notes);
                    }
                }

                String slideText = sb.toString().trim();
                if (!slideText.isEmpty()) {
                    pages.add(new ParsedPage(i + 1, slideText));
                }
            }
            return new ParseResult(Math.max(1, totalSlides), pages);
        }
    }

    private void extractShapesText(List<XSLFShape> shapes, StringBuilder sb) {
        if (shapes == null) return;
        for (XSLFShape shape : shapes) {
            if (shape instanceof XSLFTextShape textShape) {
                String txt = textShape.getText();
                if (txt != null && !txt.isBlank()) {
                    sb.append(txt.trim()).append("\n");
                }
            } else if (shape instanceof XSLFTable table) {
                for (XSLFTableRow row : table.getRows()) {
                    List<String> cells = new ArrayList<>();
                    for (XSLFTableCell cell : row.getCells()) {
                        cells.add(cell.getText() != null ? cell.getText().replace("\n", " ").trim() : "");
                    }
                    sb.append(String.join(" | ", cells)).append("\n");
                }
            } else if (shape instanceof XSLFGroupShape group) {
                extractShapesText(group.getShapes(), sb);
            }
        }
    }

    private ParseResult parseXlsx(File file) throws IOException {
        List<ParsedPage> pages = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (FileInputStream fis = new FileInputStream(file);
             Workbook workbook = new XSSFWorkbook(fis)) {
            int totalSheets = workbook.getNumberOfSheets();
            for (int s = 0; s < totalSheets; s++) {
                Sheet sheet = workbook.getSheetAt(s);
                StringBuilder sb = new StringBuilder();
                sb.append("Sheet: ").append(sheet.getSheetName()).append("\n");
                for (Row row : sheet) {
                    List<String> values = new ArrayList<>();
                    for (Cell cell : row) {
                        String val = formatter.formatCellValue(cell).trim();
                        if (!val.isEmpty()) {
                            values.add(val);
                        }
                    }
                    if (!values.isEmpty()) {
                        sb.append(String.join(" | ", values)).append("\n");
                    }
                }
                String text = sb.toString().trim();
                if (!text.isEmpty()) {
                    pages.add(new ParsedPage(s + 1, text));
                }
            }
            return new ParseResult(Math.max(1, totalSheets), pages);
        }
    }

    private ParseResult parseDocx(File file) throws IOException {
        List<ParsedPage> pages = new ArrayList<>();
        try (FileInputStream fis = new FileInputStream(file);
             XWPFDocument docx = new XWPFDocument(fis);
             XWPFWordExtractor extractor = new XWPFWordExtractor(docx)) {

            String text = extractor.getText();
            if (text != null && !text.trim().isEmpty()) {
                pages.add(new ParsedPage(1, text.trim()));
            }
            return new ParseResult(Math.max(1, pages.size()), pages);
        }
    }

    private ParseResult parseCsv(File file) throws IOException {
        List<ParsedPage> pages = new ArrayList<>();
        StringBuilder sb = new StringBuilder();

        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8);
             CSVParser csvParser = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(reader)) {

            List<String> headers = csvParser.getHeaderNames();
            sb.append("Các cột trong bảng: ").append(String.join(", ", headers)).append("\n\n");

            int rowCount = 0;
            for (CSVRecord record : csvParser) {
                rowCount++;
                sb.append("Dòng ").append(rowCount).append(": ");
                for (String header : headers) {
                    if (record.isMapped(header)) {
                        sb.append(header).append("=").append(record.get(header)).append("; ");
                    }
                }
                sb.append("\n");

                // Gom mỗi 50 dòng thành 1 trang logic
                if (rowCount % 50 == 0) {
                    pages.add(new ParsedPage(pages.size() + 1, sb.toString().trim()));
                    sb.setLength(0);
                }
            }

            if (sb.length() > 0) {
                pages.add(new ParsedPage(pages.size() + 1, sb.toString().trim()));
            }
        }

        return new ParseResult(Math.max(1, pages.size()), pages);
    }

    private ParseResult parseText(File file) throws IOException {
        List<ParsedPage> pages = new ArrayList<>();
        StringBuilder sb = new StringBuilder();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
        }

        String fullText = sb.toString().trim();
        if (!fullText.isEmpty()) {
            pages.add(new ParsedPage(1, fullText));
        }

        return new ParseResult(1, pages);
    }
}
