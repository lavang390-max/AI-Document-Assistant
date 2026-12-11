package com.aidoc.controller;

import com.aidoc.config.GeminiConfig;
import com.aidoc.model.DocumentMetadata;
import com.aidoc.model.User;
import com.aidoc.service.ConversationService;
import com.aidoc.service.DocumentService;
import com.aidoc.service.GeminiService;
import com.aidoc.service.UserService;
import com.aidoc.service.VectorStoreService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * APIs dành riêng cho quản trị viên (ROLE_ADMIN): thống kê hệ thống, quản lý người dùng và tài liệu.
 * Lưu ý: quản trị viên chỉ xem được METADATA tài liệu (tên, dung lượng, số đoạn...) và có thể xóa tài liệu,
 * nhưng không đọc nội dung hay hỏi đáp trên tài liệu của người khác — đảm bảo nguyên tắc cách ly dữ liệu.
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Administration", description = "APIs quản trị hệ thống (chỉ ROLE_ADMIN)")
public class AdminController {

    private final UserService userService;
    private final DocumentService documentService;
    private final VectorStoreService vectorStoreService;
    private final ConversationService conversationService;
    private final GeminiConfig geminiConfig;
    private final GeminiService geminiService;

    @Operation(summary = "Thống kê tổng quan toàn hệ thống")
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        List<User> users = userService.getAllUsers();
        List<DocumentMetadata> docs = documentService.getAllDocumentsForAdmin();

        Map<String, Long> docsByType = docs.stream()
                .collect(Collectors.groupingBy(d -> d.getFileType() == null || d.getFileType().isBlank() ? "KHÁC" : d.getFileType().toUpperCase(),
                        TreeMap::new, Collectors.counting()));
        Map<String, Long> docsByStatus = docs.stream()
                .collect(Collectors.groupingBy(d -> d.getStatus() == null ? "UNKNOWN" : d.getStatus(), TreeMap::new, Collectors.counting()));

        // Số tài liệu tải lên theo ngày trong 7 ngày gần nhất
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> uploadsLast7Days = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            java.time.LocalDate day = now.toLocalDate().minusDays(i);
            long count = docs.stream()
                    .filter(d -> d.getUploadDate() != null && d.getUploadDate().toLocalDate().equals(day))
                    .count();
            uploadsLast7Days.add(Map.of("date", day.toString(), "count", count));
        }

        Map<Integer, Long> dims = vectorStoreService.countChunksByEmbeddingDimension();
        int expectedDim = geminiConfig.hasApiKey() ? 3072 : 128;
        long mismatched = dims.entrySet().stream()
                .filter(e -> e.getKey() != expectedDim)
                .mapToLong(Map.Entry::getValue)
                .sum();

        Map<String, Object> ai = new LinkedHashMap<>();
        ai.put("geminiConfigured", geminiConfig.hasApiKey());
        ai.put("model", geminiConfig.getModel());
        ai.put("embeddingModel", geminiConfig.getEmbeddingModel());
        ai.put("thinkingLevel", geminiConfig.getThinkingLevel());
        ai.put("temperature", geminiConfig.getTemperature());
        ai.put("topK", geminiConfig.getTopK());
        ai.put("apiKeyMasked", maskKey(geminiConfig.getApiKey()));
        ai.put("coolingDownModels", geminiService.getCoolingDownModels());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalUsers", users.size());
        result.put("totalAdmins", users.stream().filter(u -> "ROLE_ADMIN".equals(u.getRole())).count());
        result.put("totalDocuments", docs.size());
        result.put("totalChunks", vectorStoreService.getTotalChunks());
        result.put("totalConversations", conversationService.getTotalConversations());
        result.put("totalMessages", conversationService.getTotalMessages());
        result.put("totalQuestions", conversationService.getTotalQuestions());
        result.put("totalStorageBytes", documentService.getTotalStorageBytes());
        result.put("documentsByType", docsByType);
        result.put("documentsByStatus", docsByStatus);
        result.put("uploadsLast7Days", uploadsLast7Days);
        result.put("embeddingDimensions", dims);
        result.put("chunksNeedingReindex", mismatched);
        result.put("ai", ai);
        result.put("serverTime", now.toString());
        return ResponseEntity.ok(result);
    }

    @Operation(summary = "Danh sách người dùng kèm thống kê sử dụng")
    @GetMapping("/users")
    public ResponseEntity<List<Map<String, Object>>> getUsers() {
        List<DocumentMetadata> docs = documentService.getAllDocumentsForAdmin();
        Map<String, Long> docCount = docs.stream()
                .filter(d -> d.getUserId() != null)
                .collect(Collectors.groupingBy(DocumentMetadata::getUserId, Collectors.counting()));
        Map<String, Long> storage = docs.stream()
                .filter(d -> d.getUserId() != null)
                .collect(Collectors.groupingBy(DocumentMetadata::getUserId, Collectors.summingLong(DocumentMetadata::getFileSize)));
        Map<String, Long> chunkCount = vectorStoreService.countChunksByUser();
        Map<String, Long> convCount = conversationService.countConversationsByUser();
        Map<String, LocalDateTime> lastActive = conversationService.lastActivityByUser();

        List<Map<String, Object>> result = new ArrayList<>();
        for (User u : userService.getAllUsers()) {
            Map<String, Object> m = toUserView(u);
            m.put("documentCount", docCount.getOrDefault(u.getId(), 0L));
            m.put("chunkCount", chunkCount.getOrDefault(u.getId(), 0L));
            m.put("conversationCount", convCount.getOrDefault(u.getId(), 0L));
            m.put("storageBytes", storage.getOrDefault(u.getId(), 0L));
            LocalDateTime last = lastActive.get(u.getId());
            m.put("lastActiveAt", last != null ? last.toString() : null);
            result.add(m);
        }
        return ResponseEntity.ok(result);
    }

    @Operation(summary = "Đổi vai trò người dùng (ROLE_USER / ROLE_ADMIN)")
    @PutMapping("/users/{id}/role")
    public ResponseEntity<?> updateRole(@AuthenticationPrincipal User admin,
                                        @PathVariable String id,
                                        @RequestBody Map<String, String> payload) {
        try {
            User updated = userService.updateRole(admin.getId(), id, payload.get("role"));
            return ResponseEntity.ok(toUserView(updated));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Đặt lại mật khẩu cho người dùng")
    @PutMapping("/users/{id}/password")
    public ResponseEntity<?> resetPassword(@PathVariable String id, @RequestBody Map<String, String> payload) {
        try {
            userService.resetPassword(id, payload.get("password"));
            return ResponseEntity.ok(Map.of("message", "Đã đặt lại mật khẩu thành công"));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Xóa người dùng cùng toàn bộ tài liệu, vector và lịch sử hội thoại của họ")
    @DeleteMapping("/users/{id}")
    public ResponseEntity<?> deleteUser(@AuthenticationPrincipal User admin, @PathVariable String id) {
        try {
            User deleted = userService.deleteUser(admin.getId(), id);
            int docs = documentService.deleteAllDocumentsOfUser(deleted.getId());
            int convs = conversationService.deleteAllForUser(deleted.getId());
            return ResponseEntity.ok(Map.of(
                    "message", "Đã xóa người dùng " + deleted.getUsername(),
                    "deletedDocuments", docs,
                    "deletedConversations", convs
            ));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Danh sách toàn bộ tài liệu trong hệ thống (chỉ metadata)")
    @GetMapping("/documents")
    public ResponseEntity<List<Map<String, Object>>> getDocuments() {
        Map<String, User> usersById = userService.getAllUsers().stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
        List<Map<String, Object>> result = new ArrayList<>();
        for (DocumentMetadata d : documentService.getAllDocumentsForAdmin()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.getId());
            m.put("filename", d.getFilename());
            m.put("fileType", d.getFileType());
            m.put("fileSize", d.getFileSize());
            m.put("chunkCount", d.getChunkCount());
            m.put("pageCount", d.getPageCount());
            m.put("uploadDate", d.getUploadDate() != null ? d.getUploadDate().toString() : null);
            m.put("status", d.getStatus());
            // Không trả về tóm tắt nội dung: quản trị viên chỉ xem metadata, nội dung được cách ly cho chủ sở hữu
            User owner = d.getUserId() != null ? usersById.get(d.getUserId()) : null;
            m.put("ownerId", d.getUserId());
            m.put("ownerUsername", owner != null ? owner.getUsername() : "(đã xóa)");
            m.put("ownerFullName", owner != null ? owner.getFullName() : "");
            result.add(m);
        }
        return ResponseEntity.ok(result);
    }

    @Operation(summary = "Quản trị viên xóa một tài liệu bất kỳ")
    @DeleteMapping("/documents/{id}")
    public ResponseEntity<?> deleteDocument(@PathVariable String id) {
        DocumentMetadata deleted = documentService.deleteDocumentAsAdmin(id);
        if (deleted == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Không tìm thấy tài liệu"));
        }
        return ResponseEntity.ok(Map.of("message", "Đã xóa tài liệu " + deleted.getFilename(), "id", id));
    }

    @Operation(summary = "Lập chỉ mục lại các vector bị thiếu hoặc lệch số chiều")
    @PostMapping("/reindex")
    public ResponseEntity<?> reindex() {
        int fixed = documentService.reindexMismatchedEmbeddings();
        return ResponseEntity.ok(Map.of(
                "message", fixed > 0 ? "Đã lập chỉ mục lại " + fixed + " đoạn văn bản" : "Không có đoạn nào cần lập chỉ mục lại",
                "reindexed", fixed
        ));
    }

    private Map<String, Object> toUserView(User u) {
        // KHÔNG trả về mật khẩu (hash) ra ngoài
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("fullName", u.getFullName());
        m.put("email", u.getEmail());
        m.put("role", u.getRole());
        m.put("createdAt", u.getCreatedAt() != null ? u.getCreatedAt().toString() : null);
        return m;
    }

    private static String maskKey(String key) {
        if (key == null || key.isBlank()) return "";
        String k = key.trim();
        if (k.length() <= 8) return "****";
        return k.substring(0, 4) + "••••••••" + k.substring(k.length() - 4);
    }
}
