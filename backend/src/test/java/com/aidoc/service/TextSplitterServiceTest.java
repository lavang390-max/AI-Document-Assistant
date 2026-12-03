package com.aidoc.service;

import com.aidoc.model.DocumentChunk;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TextSplitterServiceTest {

    private final TextSplitterService splitter = new TextSplitterService();

    @Test
    void splitText_handlesEmptyAndNullSafely() {
        assertTrue(splitter.splitText(null, 750, 120).isEmpty());
        assertTrue(splitter.splitText("   ", 750, 120).isEmpty());
    }

    @Test
    void splitText_keepsShortTextIntact() {
        List<String> pieces = splitter.splitText("Hello AI", 750, 120);
        assertEquals(1, pieces.size());
        assertEquals("Hello AI", pieces.get(0));
    }

    @Test
    void splitText_splitsLongTextWithOverlap() {
        String sentence = "Day la mot cau dai de kiem tra chia doan van ban co goi dau hop ly. ";
        String longText = sentence.repeat(30);
        List<String> pieces = splitter.splitText(longText, 300, 50);

        assertTrue(pieces.size() > 3);
        for (String p : pieces) {
            assertFalse(p.isBlank());
            assertTrue(p.length() <= 300);
        }
    }

    @Test
    void splitPagesIntoChunks_preservesShortValidSlidesAndSkipsBlank() {
        List<DocumentParserService.ParsedPage> pages = List.of(
                new DocumentParserService.ParsedPage(1, "   "),
                new DocumentParserService.ParsedPage(2, "OK"),
                new DocumentParserService.ParsedPage(3, "Ket luan")
        );
        List<DocumentChunk> chunks = splitter.splitPagesIntoChunks("doc-1", "test.pptx", pages);
        assertEquals(1, chunks.size());
        assertEquals(3, chunks.get(0).getPageNumber());
        assertEquals("Ket luan", chunks.get(0).getContent());
    }
}

