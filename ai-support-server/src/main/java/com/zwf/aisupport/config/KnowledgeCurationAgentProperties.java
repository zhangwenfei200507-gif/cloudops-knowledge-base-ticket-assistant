package com.zwf.aisupport.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 知识库自主整理 Agent 的可信度门禁、核验工具与调度策略配置。
 */
@Component
@ConfigurationProperties(prefix = "app.ai.steward")
public class KnowledgeCurationAgentProperties {
    /** 是否启用大模型辅助进行知识提炼、冲突判定与章节级语义融合。 */
    private boolean llmEnabled = true;

    /** 是否启用免人工审核的自动归纳发布能力（达到可信度门禁与安全红线后直接入库）。 */
    private boolean autoPublishEnabled = true;

    /** 触发问答记录自动整理的异步开关（主问答链路非阻塞）。 */
    private boolean asyncEnabled = true;

    /** 当待整理回答为纯模型兜底（AI_ONLY）且缺乏外部佐证时，是否主动调用外部检索工具进行交叉核验。 */
    private boolean externalVerificationEnabled = true;

    /** 自动发布所需的最低综合可信度分数（0.00 - 1.00）。 */
    private BigDecimal autoPublishThreshold = new BigDecimal("0.75");

    /** 判定为高重复知识并跳过入库的重复风险阈值（0.00 - 1.00）。 */
    private BigDecimal duplicateSkipThreshold = new BigDecimal("0.85");

    /** 重构已有知识包时，允许的最低旧知识要点保留率，防止大模型改写误删已有权威内容。 */
    private BigDecimal minContentRetentionRatio = new BigDecimal("0.65");

    /** 自我质检未通过时允许的最大自动修复重试次数。 */
    private int maxSelfRepairAttempts = 1;

    /** 是否启用定时巡检漏网高价值回答记录与待整理证据。 */
    private boolean scheduledEnabled = false;

    /** 每次定时巡检最多扫描的候选条数。 */
    private int scheduledBatchLimit = 10;

    /** 定时巡检周期（毫秒），默认每 10 分钟一次。 */
    private long scheduledFixedDelayMs = 600_000L;

    public boolean isLlmEnabled() {
        return llmEnabled;
    }

    public void setLlmEnabled(boolean llmEnabled) {
        this.llmEnabled = llmEnabled;
    }

    public boolean isAutoPublishEnabled() {
        return autoPublishEnabled;
    }

    public void setAutoPublishEnabled(boolean autoPublishEnabled) {
        this.autoPublishEnabled = autoPublishEnabled;
    }

    public boolean isAsyncEnabled() {
        return asyncEnabled;
    }

    public void setAsyncEnabled(boolean asyncEnabled) {
        this.asyncEnabled = asyncEnabled;
    }

    public boolean isExternalVerificationEnabled() {
        return externalVerificationEnabled;
    }

    public void setExternalVerificationEnabled(boolean externalVerificationEnabled) {
        this.externalVerificationEnabled = externalVerificationEnabled;
    }

    public BigDecimal getAutoPublishThreshold() {
        return autoPublishThreshold;
    }

    public void setAutoPublishThreshold(BigDecimal autoPublishThreshold) {
        if (autoPublishThreshold != null) {
            this.autoPublishThreshold = clampUnit(autoPublishThreshold);
        }
    }

    public BigDecimal getDuplicateSkipThreshold() {
        return duplicateSkipThreshold;
    }

    public void setDuplicateSkipThreshold(BigDecimal duplicateSkipThreshold) {
        if (duplicateSkipThreshold != null) {
            this.duplicateSkipThreshold = clampUnit(duplicateSkipThreshold);
        }
    }

    public BigDecimal getMinContentRetentionRatio() {
        return minContentRetentionRatio;
    }

    public void setMinContentRetentionRatio(BigDecimal minContentRetentionRatio) {
        if (minContentRetentionRatio != null) {
            this.minContentRetentionRatio = clampUnit(minContentRetentionRatio);
        }
    }

    public int getMaxSelfRepairAttempts() {
        return maxSelfRepairAttempts;
    }

    public void setMaxSelfRepairAttempts(int maxSelfRepairAttempts) {
        this.maxSelfRepairAttempts = Math.max(0, Math.min(2, maxSelfRepairAttempts));
    }

    public boolean isScheduledEnabled() {
        return scheduledEnabled;
    }

    public void setScheduledEnabled(boolean scheduledEnabled) {
        this.scheduledEnabled = scheduledEnabled;
    }

    public int getScheduledBatchLimit() {
        return scheduledBatchLimit;
    }

    public void setScheduledBatchLimit(int scheduledBatchLimit) {
        this.scheduledBatchLimit = Math.max(1, Math.min(50, scheduledBatchLimit));
    }

    public long getScheduledFixedDelayMs() {
        return scheduledFixedDelayMs;
    }

    public void setScheduledFixedDelayMs(long scheduledFixedDelayMs) {
        this.scheduledFixedDelayMs = Math.max(30_000L, scheduledFixedDelayMs);
    }

    private BigDecimal clampUnit(BigDecimal value) {
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return value;
    }
}
