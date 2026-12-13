package com.zwf.aisupport.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class DocumentKnowledgeCandidateVO {
    private Long id;
    private Long documentId;
    private Long chunkId;
    private String originalFilename;
    private String title;
    private String content;
    private String category;
    private BigDecimal importanceScore;
    private Long suggestedArticleId;
    private String suggestedAction;
    private String suggestedArticleTitle;
    private String status;
    private Long createdBy;
    private Long reviewedBy;
    private Long convertedArticleId;
    private LocalDateTime createdTime;
    private LocalDateTime reviewedTime;
}
