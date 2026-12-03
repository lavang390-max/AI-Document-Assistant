package com.aidoc.service;

import com.aidoc.model.ChatMessageItem;
import com.aidoc.model.Conversation;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConversationServiceTest {

    @TempDir
    Path tempDir;

    private ConversationService createService() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        ConversationService service = new ConversationService(mapper);
        ReflectionTestUtils.setField(service, "baseStorageDir", tempDir.resolve("uploads").toString());
        service.init();
        return service;
    }

    @Test
    void saveConversation_preventsCrossUserOverwrite() {
        ConversationService service = createService();
        Conversation savedA = service.saveConversation("userA", Conversation.builder()
                .title("Hoi thoai cua A")
                .messages(List.of(ChatMessageItem.builder().id("m1").role("user").content("Hi").build()))
                .build());

        assertThrows(IllegalArgumentException.class, () ->
                service.saveConversation("userB", Conversation.builder()
                        .id(savedA.getId())
                        .title("User B co tinh ghi de")
                        .build())
        );

        Conversation stillA = service.getConversation("userA", savedA.getId());
        assertNotNull(stillA);
        assertEquals("Hoi thoai cua A", stillA.getTitle());
        assertNull(service.getConversation("userB", savedA.getId()));
    }

    @Test
    void deleteAndGet_enforceUserOwnership() {
        ConversationService service = createService();
        Conversation saved = service.saveConversation("userA", Conversation.builder().title("Test").build());

        assertFalse(service.deleteConversation("userB", saved.getId()));
        assertTrue(service.deleteConversation("userA", saved.getId()));
        assertTrue(service.getUserConversations("userA").isEmpty());
    }
}

