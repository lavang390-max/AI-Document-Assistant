package com.aidoc.controller;

import com.aidoc.model.Conversation;
import com.aidoc.model.User;
import com.aidoc.service.ConversationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/conversations")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Conversation History", description = "APIs lưu trữ và quản lý lịch sử trao đổi theo phiên hội thoại")
public class ConversationController {

    private final ConversationService conversationService;

    @Operation(summary = "Lấy danh sách các cuộc hội thoại của người dùng")
    @GetMapping
    public ResponseEntity<List<Conversation>> getConversations(@AuthenticationPrincipal User user) {
        String userId = user != null ? user.getId() : "";
        return ResponseEntity.ok(conversationService.getUserConversations(userId));
    }

    @Operation(summary = "Lấy chi tiết một cuộc hội thoại kèm lịch sử tin nhắn")
    @GetMapping("/{id}")
    public ResponseEntity<?> getConversation(@AuthenticationPrincipal User user, @PathVariable String id) {
        String userId = user != null ? user.getId() : "";
        Conversation conv = conversationService.getConversation(userId, id);
        if (conv == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Không tìm thấy cuộc hội thoại"));
        }
        return ResponseEntity.ok(conv);
    }

    @Operation(summary = "Lưu hoặc cập nhật cuộc hội thoại")
    @PostMapping
    public ResponseEntity<Conversation> saveConversation(
            @AuthenticationPrincipal User user,
            @RequestBody Conversation conversation) {
        String userId = user != null ? user.getId() : "";
        Conversation saved = conversationService.saveConversation(userId, conversation);
        return ResponseEntity.ok(saved);
    }

    @Operation(summary = "Xóa một cuộc hội thoại")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteConversation(@AuthenticationPrincipal User user, @PathVariable String id) {
        String userId = user != null ? user.getId() : "";
        boolean deleted = conversationService.deleteConversation(userId, id);
        if (!deleted) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Không tìm thấy cuộc hội thoại để xóa"));
        }
        return ResponseEntity.ok(Map.of("message", "Đã xóa hội thoại thành công", "id", id));
    }
}
