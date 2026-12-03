package com.aidoc.service;

import com.aidoc.config.GeminiConfig;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Lưu bền vững các thay đổi cấu hình AI mà quản trị viên thực hiện trên giao diện
 * (model, mức suy luận, API Key) vào data/runtime-config.json để không bị mất khi khởi động lại server.
 * File nằm trong thư mục data/ đã được .gitignore bỏ qua.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RuntimeConfigService {

    public static final Set<String> THINKING_LEVELS = Set.of("MINIMAL", "LOW", "MEDIUM", "HIGH");

    private final GeminiConfig geminiConfig;
    private final ObjectMapper objectMapper;

    @Value("${storage.upload-dir:data/uploads}")
    private String baseStorageDir;

    private Path configPath;
    /** API Key do quản trị viên nhập trên giao diện (null = dùng key từ biến môi trường / application-local.yml). */
    private String apiKeyOverride;

    @PostConstruct
    public void init() {
        try {
            Path baseDir = Paths.get(baseStorageDir).toAbsolutePath().normalize().getParent();
            if (baseDir == null) {
                baseDir = Paths.get("data").toAbsolutePath();
            }
            Files.createDirectories(baseDir);
            configPath = baseDir.resolve("runtime-config.json");
            if (!Files.exists(configPath)) {
                return;
            }
            Map<String, String> saved = objectMapper.readValue(configPath.toFile(), new TypeReference<Map<String, String>>() {});
            if (notBlank(saved.get("model"))) geminiConfig.setModel(saved.get("model").trim());
            if (notBlank(saved.get("thinkingLevel"))) geminiConfig.setThinkingLevel(saved.get("thinkingLevel").trim().toUpperCase());
            if (notBlank(saved.get("apiKey"))) {
                apiKeyOverride = saved.get("apiKey").trim();
                geminiConfig.setApiKey(apiKeyOverride);
            }
            log.info("Applied runtime AI config overrides from {} (model={}, thinkingLevel={})",
                    configPath, geminiConfig.getModel(), geminiConfig.getThinkingLevel());
        } catch (Exception e) {
            log.warn("Could not load runtime config: {}", e.getMessage());
        }
    }

    public synchronized void updateModel(String model, String thinkingLevel) {
        if (notBlank(model)) {
            geminiConfig.setModel(model.trim());
        }
        if (notBlank(thinkingLevel)) {
            String level = thinkingLevel.trim().toUpperCase();
            if (!THINKING_LEVELS.contains(level)) {
                throw new IllegalArgumentException("Mức suy luận không hợp lệ. Chọn một trong: MINIMAL, LOW, MEDIUM, HIGH");
            }
            geminiConfig.setThinkingLevel(level);
        }
        persist();
    }

    public synchronized void updateApiKey(String apiKey) {
        apiKeyOverride = apiKey == null ? "" : apiKey.trim();
        geminiConfig.setApiKey(apiKeyOverride);
        persist();
    }

    private void persist() {
        if (configPath == null) return;
        try {
            Map<String, String> data = new LinkedHashMap<>();
            data.put("model", geminiConfig.getModel());
            data.put("thinkingLevel", geminiConfig.getThinkingLevel());
            if (apiKeyOverride != null) {
                data.put("apiKey", apiKeyOverride);
            }
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(configPath.toFile(), data);
        } catch (Exception e) {
            log.warn("Could not persist runtime config: {}", e.getMessage());
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
