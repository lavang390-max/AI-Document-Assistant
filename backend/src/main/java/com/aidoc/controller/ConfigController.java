package com.aidoc.controller;

import com.aidoc.config.GeminiConfig;
import com.aidoc.model.SystemStatusDto;
import com.aidoc.service.DocumentService;
import com.aidoc.service.GeminiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/config")
@RequiredArgsConstructor
@Tag(name = "Configuration & Status", description = "APIs kiểm tra trạng thái hệ thống và cấu hình mô hình AI")
public class ConfigController {

    private final DocumentService documentService;
    private final GeminiConfig geminiConfig;
    private final GeminiService geminiService;

    @Operation(summary = "Lấy trạng thái hệ thống và thông tin cấu hình AI")
    @GetMapping
    public ResponseEntity<SystemStatusDto> getStatus(@org.springframework.security.core.annotation.AuthenticationPrincipal com.aidoc.model.User user) {
        String userId = user != null ? user.getId() : null;
        return ResponseEntity.ok(documentService.getSystemStatus(userId));
    }

    @Operation(summary = "Cập nhật Google Gemini API Key tại runtime mà không cần restart server")
    @PostMapping("/api-key")
    public ResponseEntity<?> updateApiKey(@RequestBody Map<String, String> payload) {
        String apiKey = payload.get("apiKey");
        if (apiKey == null) {
            apiKey = "";
        }
        geminiConfig.setApiKey(apiKey.trim());
        return ResponseEntity.ok(Map.of(
                "message", "Cập nhật API Key thành công",
                "geminiConfigured", geminiConfig.hasApiKey()
        ));
    }

    @Operation(summary = "Đổi mô hình Gemini và mức độ suy luận (LOW, MEDIUM, HIGH)")
    @PostMapping("/model")
    public ResponseEntity<?> updateModel(@RequestBody Map<String, String> payload) {
        String model = payload.get("model");
        if (model != null && !model.trim().isEmpty()) {
            geminiConfig.setModel(model.trim());
        }
        String thinkingLevel = payload.get("thinkingLevel");
        if (thinkingLevel != null && !thinkingLevel.trim().isEmpty()) {
            geminiConfig.setThinkingLevel(thinkingLevel.trim().toUpperCase());
        }
        return ResponseEntity.ok(Map.of(
                "message", "Đã cập nhật mô hình",
                "currentModel", geminiConfig.getModel(),
                "thinkingLevel", geminiConfig.getThinkingLevel()
        ));
    }

    @Operation(summary = "Kiểm tra kết nối trực tiếp tới Google Gemini API")
    @PostMapping("/test")
    public ResponseEntity<Map<String, Object>> testConnection() {
        return ResponseEntity.ok(geminiService.testConnection());
    }
}
