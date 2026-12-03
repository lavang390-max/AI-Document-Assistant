package com.aidoc.service;

import com.aidoc.model.DocumentChunk;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class TextSplitterService {

    private static final int DEFAULT_CHUNK_SIZE = 750; // Kích thước đoạn mục tiêu (ký tự)
    private static final int DEFAULT_OVERLAP = 120;     // Số ký tự gối đầu (overlap)

    public List<DocumentChunk> splitPagesIntoChunks(String documentId, String documentName, List<DocumentParserService.ParsedPage> pages) {
        List<DocumentChunk> chunks = new ArrayList<>();
        int chunkIndex = 0;

        for (DocumentParserService.ParsedPage page : pages) {
            String pageText = page.getText();
            if (pageText == null || pageText.trim().isEmpty()) {
                continue;
            }

            List<String> textPieces = splitText(pageText, DEFAULT_CHUNK_SIZE, DEFAULT_OVERLAP);
            for (String piece : textPieces) {
                if (piece.trim().length() < 3) {
                    continue; // Bỏ qua các đoạn rỗng hoặc ký tự rác
                }
                chunkIndex++;
                chunks.add(DocumentChunk.builder()
                        .id(UUID.randomUUID().toString())
                        .documentId(documentId)
                        .documentName(documentName)
                        .chunkIndex(chunkIndex)
                        .pageNumber(page.getPageNumber())
                        .content(piece.trim())
                        .build());
            }
        }

        return chunks;
    }

    public List<String> splitText(String text, int chunkSize, int overlap) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) {
            return chunks;
        }

        text = text.replaceAll("\\r\\n", "\n").replaceAll("\\r", "\n");
        if (text.length() <= chunkSize) {
            chunks.add(text);
            return chunks;
        }

        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + chunkSize, text.length());

            if (end < text.length()) {
                // Tìm vị trí ngắt câu đẹp nhất gần điểm cuối
                int bestBreak = findBestBreakPoint(text, start, end);
                if (bestBreak > start) {
                    end = bestBreak;
                }
            }

            String chunk = text.substring(start, end).trim();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }

            if (end >= text.length()) {
                break;
            }

            // Dịch bước tiếp theo với độ gối đầu
            start = Math.max(start + 1, end - overlap);
        }

        return chunks;
    }

    private int findBestBreakPoint(String text, int start, int targetEnd) {
        int window = Math.min(100, (targetEnd - start) / 2);
        int searchStart = Math.max(start, targetEnd - window);

        // Ưu tiên 1: Xuống dòng đôi \n\n
        int pos = text.lastIndexOf("\n\n", targetEnd);
        if (pos >= searchStart) return pos + 2;

        // Ưu tiên 2: Xuống dòng đơn \n
        pos = text.lastIndexOf("\n", targetEnd);
        if (pos >= searchStart) return pos + 1;

        // Ưu tiên 3: Dấu chấm, chấm than, hỏi chấm
        for (int i = targetEnd; i >= searchStart; i--) {
            char c = text.charAt(i - 1);
            if ((c == '.' || c == '!' || c == '?' || c == ';') && (i == text.length() || Character.isWhitespace(text.charAt(i)))) {
                return i;
            }
        }

        // Ưu tiên 4: Dấu phẩy hoặc khoảng trắng
        pos = text.lastIndexOf(" ", targetEnd);
        if (pos >= searchStart) return pos + 1;

        return targetEnd;
    }
}
