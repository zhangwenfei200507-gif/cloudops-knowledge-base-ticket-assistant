package com.zwf.aisupport.service.agent;

import com.zwf.aisupport.service.KnowledgeStewardService;
import com.zwf.aisupport.vo.KnowledgeStewardRunVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 自主知识整理 Agent 定时巡检调度器。
 * 定期扫描尚未整理的 AI 回答记录、待处理 Web 证据与文档洞察，按可信度门禁自动完成知识沉淀。
 */
@Component
@ConditionalOnProperty(prefix = "app.ai.steward", name = "scheduled-enabled", havingValue = "true")
public class KnowledgeCurationScheduler {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeCurationScheduler.class);

    private final KnowledgeStewardService knowledgeStewardService;

    public KnowledgeCurationScheduler(KnowledgeStewardService knowledgeStewardService) {
        this.knowledgeStewardService = knowledgeStewardService;
    }

    @Scheduled(fixedDelayString = "${app.ai.steward.scheduled-fixed-delay-ms:600000}", initialDelay = 60_000L)
    public void runScheduledKnowledgeCuration() {
        try {
            KnowledgeStewardRunVO result = knowledgeStewardService.runAutonomousSweep();
            if (result.getAutoPublishedCount() > 0 || result.getQuarantinedCount() > 0) {
                log.info("Scheduled knowledge curation sweep finished: autoPublished={}, quarantined={}, duplicateSkipped={}, llmCalls={}",
                        result.getAutoPublishedCount(),
                        result.getQuarantinedCount(),
                        result.getSkippedDuplicateCount(),
                        result.getLlmCallsAllowed());
            }
        } catch (Exception exception) {
            log.warn("Scheduled knowledge curation sweep failed: {}", exception.getMessage());
        }
    }
}
