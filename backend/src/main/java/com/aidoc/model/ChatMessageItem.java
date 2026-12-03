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
public class ChatMessageItem {
    private String id;
    private String role; // "user" hoặc "assistant"
    private String content;
    private String timestamp;
    private List<CitationDto> citations;
    private String mode;
    private String modelUsed;
}
