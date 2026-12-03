package com.aidoc.model;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatRequest {
    @NotBlank(message = "Nội dung câu hỏi không được để trống")
    private String message;

    private String documentId; // null hoặc rỗng = tìm trên toàn bộ kho tài liệu

    private List<ChatMessage> conversationHistory;

    private Integer topK; // số lượng chunks ngữ cảnh lấy ra (mặc định lấy từ cấu hình)

    private Double minSimilarity; // ngưỡng độ tương đồng tối thiểu (vd: 0.4)

    private String mode; // "qa" (Hỏi đáp), "summarize" (Tóm tắt), "explain" (Giải thích), "compare" (So sánh)
}
