package com.aidoc.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CitationDto {
    private int citationNumber;
    private String documentId;
    private String documentName;
    private int pageNumber;
    private int chunkIndex;
    private String snippet;
    private double score;
}
