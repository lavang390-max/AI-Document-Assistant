package com.aidoc.controller;

import com.aidoc.model.ChatRequest;
import com.aidoc.model.ChatResponse;
import com.aidoc.model.CitationDto;
import com.aidoc.model.DocumentChunk;
import com.aidoc.model.User;
import com.aidoc.service.DocumentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "AI Chat & Q&A", description = "APIs hỏi đáp thông minh dựa trên tài liệu (RAG Q&A)")
public class ChatController {

    private final DocumentService documentService;
    private final ObjectMapper objectMapper;

    /** Pool riêng cho các luồng SSE (tránh chiếm ForkJoin common pool vốn rất nhỏ trên máy ít nhân). */
    private static final ExecutorService STREAM_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "chat-stream");
        t.setDaemon(true);
        return t;
    });

    @Operation(summary = "Hỏi đáp tài liệu thông minh (Đồng bộ) có kiểm soát quyền truy cập")
    @PostMapping
    public ResponseEntity<ChatResponse> askQuestion(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody ChatRequest request) {
        String userId = user != null ? user.getId() : null;
        ChatResponse response = documentService.askQuestion(userId, request);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Hỏi đáp tài liệu thông minh theo thời gian thực (SSE Streaming)")
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamQuestion(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody ChatRequest request) {
        // Timeout 3 phút cho các tài liệu lớn hoặc câu hỏi phức tạp
        SseEmitter emitter = new SseEmitter(180_000L);
        String userId = user != null ? user.getId() : null;
        AtomicBoolean cancelled = new AtomicBoolean(false);

        emitter.onTimeout(() -> {
            cancelled.set(true);
            emitter.complete();
        });
        emitter.onCompletion(() -> cancelled.set(true));
        emitter.onError(e -> {
            cancelled.set(true);
            log.warn("SSE emitter error: {}", e.getMessage());
        });

        CompletableFuture.runAsync(() -> {
            try {
                List<DocumentChunk> contextChunks = new ArrayList<>();
                // BẢO MẬT: Chỉ lấy ngữ cảnh từ các tài liệu mà người dùng có quyền truy cập
                List<CitationDto> citations = documentService.prepareStreamingContext(userId, request, contextChunks);

                if (cancelled.get()) return;

                // Gửi sự kiện citations trước để UI hiển thị các nguồn tài liệu
                emitter.send(SseEmitter.event()
                        .name("citations")
                        .data(objectMapper.writeValueAsString(citations)));

                // Bắt đầu stream từng token câu trả lời từ AI (dừng ngay nếu client bấm Dừng / ngắt kết nối)
                String modelUsed = documentService.streamAnswer(request.getMessage(), contextChunks, request.getMode(), request.getConversationHistory(), textChunk -> {
                    if (cancelled.get()) return;
                    try {
                        emitter.send(SseEmitter.event()
                                .name("token")
                                .data(objectMapper.writeValueAsString(Map.of("text", textChunk))));
                    } catch (Exception e) {
                        cancelled.set(true);
                        log.warn("SSE client disconnected while streaming: {}", e.getMessage());
                    }
                }, cancelled::get);

                if (!cancelled.get()) {
                    emitter.send(SseEmitter.event()
                            .name("meta")
                            .data(objectMapper.writeValueAsString(Map.of(
                                    "modelUsed", modelUsed != null ? modelUsed : "",
                                    "contextFound", !contextChunks.isEmpty()))));
                    emitter.send(SseEmitter.event().name("done").data("[DONE]"));
                    emitter.complete();
                }
            } catch (Exception e) {
                if (!cancelled.get()) {
                    log.error("SSE stream error: {}", e.getMessage(), e);
                    try {
                        emitter.send(SseEmitter.event().name("error").data(objectMapper.writeValueAsString(
                                Map.of("message", "Lỗi xử lý câu hỏi: " + String.valueOf(e.getMessage())))));
                    } catch (Exception ignored) {}
                    emitter.completeWithError(e);
                }
            }
        }, STREAM_EXECUTOR);

        return emitter;
    }
}
