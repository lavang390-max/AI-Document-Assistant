package com.aidoc.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentMetadata {
    private String id;
    private String userId;
    private String filename;
    private String fileType;
    private long fileSize;
    private int chunkCount;
    private int pageCount;
    private LocalDateTime uploadDate;
    private String status; // "INDEXED", "PROCESSING", "ERROR"
    private String summary;
    private List<String> suggestedQuestions;
}
