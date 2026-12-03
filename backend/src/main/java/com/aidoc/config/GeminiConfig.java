package com.aidoc.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "gemini")
public class GeminiConfig {
    private String apiKey = "";
    private String model = "gemini-3.8-flash";
    private String embeddingModel = "gemini-embedding-001";
    private String thinkingLevel = "HIGH";
    private double temperature = 0.2;
    private int topK = 6;

    public boolean hasApiKey() {
        return apiKey != null && !apiKey.trim().isEmpty();
    }
}
