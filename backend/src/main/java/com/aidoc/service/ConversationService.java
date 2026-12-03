package com.aidoc.service;

import com.aidoc.model.Conversation;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationService {

    private final ObjectMapper objectMapper;

    @Value("${storage.upload-dir:data/uploads}")
    private String baseStorageDir;

    private final Map<String, Conversation> conversationMap = new ConcurrentHashMap<>();
    private Path storageFilePath;

    @PostConstruct
    public void init() {
        try {
            Path baseDir = Paths.get(baseStorageDir).toAbsolutePath().normalize().getParent();
            if (baseDir == null) {
                baseDir = Paths.get("data").toAbsolutePath();
            }
            if (!Files.exists(baseDir)) {
                Files.createDirectories(baseDir);
            }
            storageFilePath = baseDir.resolve("conversations.json");
            loadConversations();
        } catch (Exception e) {
            log.error("Failed to init conversation service: {}", e.getMessage(), e);
        }
    }

    public List<Conversation> getUserConversations(String userId) {
        if (userId == null || userId.isBlank()) {
            return Collections.emptyList();
        }
        return conversationMap.values().stream()
                .filter(c -> userId.equals(c.getUserId()))
                .sorted((a, b) -> {
                    LocalDateTime ua = a.getUpdatedAt() != null ? a.getUpdatedAt() : LocalDateTime.MIN;
                    LocalDateTime ub = b.getUpdatedAt() != null ? b.getUpdatedAt() : LocalDateTime.MIN;
                    return ub.compareTo(ua);
                })
                .collect(Collectors.toList());
    }

    public Conversation getConversation(String userId, String conversationId) {
        if (userId == null || userId.isBlank() || conversationId == null) {
            return null;
        }
        Conversation conv = conversationMap.get(conversationId);
        if (conv != null && userId.equals(conv.getUserId())) {
            return conv;
        }
        return null;
    }

    public Conversation saveConversation(String userId, Conversation conversation) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("Chưa xác thực người dùng");
        }
        LocalDateTime now = LocalDateTime.now();
        if (conversation.getId() != null && !conversation.getId().isEmpty()) {
            Conversation existing = conversationMap.get(conversation.getId());
            if (existing != null) {
                if (!userId.equals(existing.getUserId())) {
                    // Ngăn user khác ghi đè lên hội thoại không thuộc quyền sở hữu
                    throw new IllegalArgumentException("Không có quyền cập nhật cuộc hội thoại này");
                }
                conversation.setCreatedAt(existing.getCreatedAt() != null ? existing.getCreatedAt() : now);
            } else if (conversation.getCreatedAt() == null) {
                conversation.setCreatedAt(now);
            }
        } else {
            conversation.setId(UUID.randomUUID().toString());
            conversation.setCreatedAt(now);
        }

        if (conversation.getMessages() == null) {
            conversation.setMessages(new ArrayList<>());
        }
        conversation.setUserId(userId);
        conversation.setUpdatedAt(now);
        conversationMap.put(conversation.getId(), conversation);
        saveToDisk();
        return conversation;
    }

    public boolean deleteConversation(String userId, String conversationId) {
        if (userId == null || userId.isBlank() || conversationId == null) {
            return false;
        }
        Conversation conv = conversationMap.get(conversationId);
        if (conv != null && userId.equals(conv.getUserId())) {
            conversationMap.remove(conversationId);
            saveToDisk();
            return true;
        }
        return false;
    }

    // ======================= THỐNG KÊ & QUẢN TRỊ (ADMIN) =======================

    public int getTotalConversations() {
        return conversationMap.size();
    }

    public long getTotalMessages() {
        return conversationMap.values().stream()
                .mapToLong(c -> c.getMessages() != null ? c.getMessages().size() : 0)
                .sum();
    }

    /** Số câu hỏi người dùng đã gửi (tin nhắn role=user) trong toàn hệ thống. */
    public long getTotalQuestions() {
        return conversationMap.values().stream()
                .filter(c -> c.getMessages() != null)
                .flatMap(c -> c.getMessages().stream())
                .filter(m -> "user".equalsIgnoreCase(m.getRole()))
                .count();
    }

    public Map<String, Long> countConversationsByUser() {
        return conversationMap.values().stream()
                .filter(c -> c.getUserId() != null)
                .collect(Collectors.groupingBy(Conversation::getUserId, Collectors.counting()));
    }

    public Map<String, LocalDateTime> lastActivityByUser() {
        Map<String, LocalDateTime> result = new HashMap<>();
        for (Conversation c : conversationMap.values()) {
            if (c.getUserId() == null || c.getUpdatedAt() == null) continue;
            result.merge(c.getUserId(), c.getUpdatedAt(), (a, b) -> a.isAfter(b) ? a : b);
        }
        return result;
    }

    public int deleteAllForUser(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        List<String> ids = conversationMap.values().stream()
                .filter(c -> userId.equals(c.getUserId()))
                .map(Conversation::getId)
                .collect(Collectors.toList());
        ids.forEach(conversationMap::remove);
        if (!ids.isEmpty()) {
            saveToDisk();
        }
        return ids.size();
    }

    private synchronized void saveToDisk() {
        try {
            if (storageFilePath != null) {
                objectMapper.writerWithDefaultPrettyPrinter().writeValue(storageFilePath.toFile(), new ArrayList<>(conversationMap.values()));
            }
        } catch (IOException e) {
            log.error("Failed to save conversations: {}", e.getMessage(), e);
        }
    }

    private synchronized void loadConversations() {
        if (storageFilePath == null || !Files.exists(storageFilePath)) return;
        try {
            List<Conversation> list = objectMapper.readValue(storageFilePath.toFile(), new TypeReference<List<Conversation>>() {});
            for (Conversation c : list) {
                conversationMap.put(c.getId(), c);
            }
            log.info("Loaded {} conversations from storage", list.size());
        } catch (IOException e) {
            log.warn("Failed to load conversations: {}", e.getMessage());
        }
    }
}
