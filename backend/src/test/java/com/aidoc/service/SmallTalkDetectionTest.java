package com.aidoc.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmallTalkDetectionTest {

    @Test
    void detectsGreetingsAndThanks() {
        assertTrue(DocumentService.isSmallTalk("xin chào"));
        assertTrue(DocumentService.isSmallTalk("chào bạn!"));
        assertTrue(DocumentService.isSmallTalk("cảm ơn bạn nhiều"));
        assertTrue(DocumentService.isSmallTalk("xin chào, bạn có thể giúp gì cho tôi?"));
        assertTrue(DocumentService.isSmallTalk("bạn là ai?"));
    }

    @Test
    void doesNotTreatRealQuestionsAsSmallTalk() {
        assertFalse(DocumentService.isSmallTalk("chào bạn, điều kiện tốt nghiệp là gì?"));
        assertFalse(DocumentService.isSmallTalk("điều kiện để làm đồ án tốt nghiệp"));
        assertFalse(DocumentService.isSmallTalk("hi, tóm tắt tài liệu này"));
        assertFalse(DocumentService.isSmallTalk(""));
    }
}
