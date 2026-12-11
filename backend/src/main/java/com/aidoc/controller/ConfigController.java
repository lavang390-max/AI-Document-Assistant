package com.aidoc.controller;

import com.aidoc.config.GeminiConfig;
import com.aidoc.model.SystemStatusDto;
import com.aidoc.service.DocumentService;
import com.aidoc.service.GeminiService;
import com.aidoc.service.RuntimeConfigService;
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
    private final RuntimeConfigService runtimeConfigService;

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
        runtimeConfigService.updateApiKey(apiKey);
        return ResponseEntity.ok(Map.of(
                "message", "Cập nhật API Key thành công",
                "geminiConfigured", geminiConfig.hasApiKey()
        ));
    }

    @Operation(summary = "Đổi mô hình Gemini và mức độ suy luận (LOW, MEDIUM, HIGH)")
    @PostMapping("/model")
    public ResponseEntity<?> updateModel(@RequestBody Map<String, String> payload) {
        String model = payload.get("model");
        if (model != null && !model.isBlank() && !model.trim().matches("[A-Za-z0-9._-]{3,80}")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Tên model không hợp lệ"));
        }
        if (model != null && !model.isBlank() && !model.trim().equalsIgnoreCase(geminiConfig.getModel())) {
            String problem = geminiService.validateGenerationModel(model.trim());
            if (problem != null) {
                return ResponseEntity.badRequest().body(Map.of("error", problem));
            }
        }
        try {
            runtimeConfigService.updateModel(model, payload.get("thinkingLevel"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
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
