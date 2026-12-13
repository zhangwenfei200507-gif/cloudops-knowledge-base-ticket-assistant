package com.zwf.aisupport.service.agent;

import java.math.BigDecimal;
import java.util.List;

/**
 * 进入自主知识整理 Agent 的标准化待整理知识输入。
 */
public record KnowledgeCurationInput(
        String sourceType,
        Long sourceId,
        String sourceOrigin,
        String title,
        String question,
        String content,
        String category,
        String sourceDomain,
        String answerMode,
        String answerEngine,
        String feedback,
        BigDecimal initialCredibilityScore,
        boolean officialSource,
        List<String> evidenceUrls,
        String referenceEvidenceExcerpt,
        Long relatedWebEvidenceId,
        Long relatedDocumentCandidateId,
        Long relatedQuestionLogId,
        Long triggeredByUserId
) {
    public String combinedText() {
        return String.join(" ",
                title == null ? "" : title,
                question == null ? "" : question,
                content == null ? "" : content,
                category == null ? "" : category,
                sourceDomain == null ? "" : sourceDomain
        );
    }

    public List<String> safeEvidenceUrls() {
        return evidenceUrls == null ? List.of() : evidenceUrls.stream()
                .filter(url -> url != null && !url.isBlank())
                .distinct()
                .toList();
    }
}
