package com.aidoc.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentChunk {
    private String id;
    private String userId;
    private String documentId;
    private String documentName;
    private int chunkIndex;
    private int pageNumber;
    private String content;

    // Lưu trực tiếp vào vector store (chunks.json) để không mất dữ liệu tìm kiếm khi restart
    private List<Float> embedding;
}
