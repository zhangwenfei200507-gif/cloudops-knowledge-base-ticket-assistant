package com.zwf.aisupport.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 知识整理 Agent 运行状态与可信度治理总览。
 */
@Data
public class KnowledgeStewardSummaryVO {
    private long totalTasks;
    private long autoPublishedCount;
    private long approvedCount;
    private long quarantinedCount;
    private long pendingReviewCount;
    private long skippedDuplicateCount;
    private long rejectedCount;
    private long rolledBackCount;
    private BigDecimal avgTrustScore;
    private boolean autoPublishEnabled;
    private boolean externalVerificationEnabled;
    private boolean scheduledEnabled;
    private BigDecimal autoPublishThreshold;
}
