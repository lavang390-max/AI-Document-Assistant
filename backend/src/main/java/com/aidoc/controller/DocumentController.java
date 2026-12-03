package com.aidoc.controller;

import com.aidoc.model.DocumentChunk;
import com.aidoc.model.DocumentMetadata;
import com.aidoc.model.SearchRequest;
import com.aidoc.model.SearchResult;
import com.aidoc.model.User;
import com.aidoc.service.DocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Document Management", description = "APIs quản lý tải lên, lập chỉ mục và phân tích tài liệu theo từng người dùng")
public class DocumentController {

    private final DocumentService documentService;

    @Operation(summary = "Tải lên và xử lý tài liệu thông minh (PDF, DOCX, PPTX, XLSX, CSV, TXT)")
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadDocument(
            @AuthenticationPrincipal User user,
            @RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "File tải lên không được rỗng"));
        }

        try {
            String userId = user != null ? user.getId() : "anonymous";
            DocumentMetadata metadata = documentService.processAndStoreDocument(userId, file);
            return ResponseEntity.status(HttpStatus.CREATED).body(metadata);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            log.error("Upload error: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Lỗi xử lý tài liệu: " + e.getMessage()));
        }
    }

    @Operation(summary = "Lấy danh sách tất cả tài liệu trong kho tri thức cá nhân của người dùng")
    @GetMapping
    public ResponseEntity<List<DocumentMetadata>> getAllDocuments(@AuthenticationPrincipal User user) {
        String userId = user != null ? user.getId() : null;
        return ResponseEntity.ok(documentService.getAllDocuments(userId));
    }

    @Operation(summary = "Xem thông tin chi tiết của một tài liệu")
    @GetMapping("/{id}")
    public ResponseEntity<?> getDocument(@AuthenticationPrincipal User user, @PathVariable String id) {
        String userId = user != null ? user.getId() : null;
        DocumentMetadata doc = documentService.getDocumentById(userId, id);
        if (doc == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Không tìm thấy tài liệu hoặc không có quyền"));
        }
        return ResponseEntity.ok(doc);
    }

    @Operation(summary = "Lấy danh sách các đoạn chunks của một tài liệu")
    @GetMapping("/{id}/chunks")
    public ResponseEntity<List<DocumentChunk>> getDocumentChunks(@AuthenticationPrincipal User user, @PathVariable String id) {
        String userId = user != null ? user.getId() : null;
        return ResponseEntity.ok(documentService.getDocumentChunks(userId, id));
    }

    @Operation(summary = "Xóa một tài liệu và toàn bộ vector embedding liên quan")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteDocument(@AuthenticationPrincipal User user, @PathVariable String id) {
        String userId = user != null ? user.getId() : null;
        boolean deleted = documentService.deleteDocument(userId, id);
        if (!deleted) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Không tìm thấy tài liệu để xóa"));
        }
        return ResponseEntity.ok(Map.of("message", "Đã xóa tài liệu thành công", "id", id));
    }

    @Operation(summary = "Tìm kiếm ngữ nghĩa (Semantic search) các đoạn văn bản tương đồng trong phạm vi user")
    @PostMapping("/search")
    public ResponseEntity<List<SearchResult>> searchChunks(@AuthenticationPrincipal User user, @RequestBody SearchRequest request) {
        String userId = user != null ? user.getId() : null;
        return ResponseEntity.ok(documentService.searchChunks(userId, request));
    }
}
