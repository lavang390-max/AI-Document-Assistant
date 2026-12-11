package com.aidoc.service;

import com.aidoc.config.GeminiConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Khi Gemini Embedding API lỗi tạm thời, các đoạn văn được lưu bằng vector TF-IDF dự phòng (128 chiều),
 * làm giảm chất lượng tìm kiếm ngữ nghĩa. Job này định kỳ index lại các đoạn đó bằng Gemini khi API hoạt động trở lại,
 * để quản trị viên không phải tự bấm "Index lại".
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmbeddingMaintenanceJob {

    /** Số đoạn tối đa mỗi lượt để không giữ khóa DocumentService quá lâu. */
    private static final int MAX_CHUNKS_PER_RUN = 200;

    private final GeminiConfig geminiConfig;
    private final DocumentService documentService;

    @Value("${app.embedding.auto-reindex:true}")
    private boolean enabled;

    @Scheduled(initialDelayString = "${app.embedding.auto-reindex-initial-delay-ms:120000}",
            fixedDelayString = "${app.embedding.auto-reindex-interval-ms:900000}")
    public void reindexFallbackEmbeddings() {
        // Chỉ chạy khi có Gemini API Key: không bao giờ hạ vector Gemini xuống TF-IDF tự động
        if (!enabled || !geminiConfig.hasApiKey()) {
            return;
        }
        try {
            int fixed = documentService.reindexMismatchedEmbeddings(MAX_CHUNKS_PER_RUN);
            if (fixed > 0) {
                log.info("Tự động index lại {} đoạn văn bằng Gemini Embedding.", fixed);
            }
        } catch (Exception e) {
            log.warn("Tự động index lại embedding thất bại: {}", e.getMessage());
        }
    }
}
