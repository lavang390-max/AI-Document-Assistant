package com.aidoc.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SystemStatusDto {
    private boolean geminiConfigured;
    private String model;
    private String embeddingModel;
    private String thinkingLevel;
    private int totalDocuments;
    private int totalChunks;
    private long totalStorageBytes;
    private String status;
}
