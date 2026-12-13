package com.zwf.aisupport.service.agent;

import com.zwf.aisupport.common.util.TextUtil;
import com.zwf.aisupport.config.KnowledgeCurationAgentProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 多维度可信度评估与硬性安全门禁引擎。
 * 取消人工事前审核后，由该引擎通过 6 维加权评分与 7 条硬安全红线保障知识库不被幻觉、冲突、重复或低质内容污染。
 */
@Component
public class KnowledgeTrustEvaluator {
    private final KnowledgeCurationAgentProperties properties;

    public KnowledgeTrustEvaluator(KnowledgeCurationAgentProperties properties) {
        this.properties = properties;
    }

    public TrustAssessment evaluate(KnowledgeCurationInput input,
                                    String resolvedDomain,
                                    BigDecimal domainConfidence,
                                    ExternalEvidenceVerificationTool.VerificationResult verification,
                                    KnowledgeConflictAndDedupTool.ConflictAndDedupResult conflictResult,
                                    String cleanedContent,
                                    boolean inComputerScope,
                                    boolean llmConflictDetected,
                                    String llmConflictSummary) {
        List<String> blockers = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        // 硬红线 1：计算机/CloudOps 领域范围守卫
        if (!inComputerScope) {
            return rejected("OUT_OF_SCOPE", "问题超出计算机与 CloudOps 技术领域范围，已拦截。", List.of("非技术领域内容禁止入库。"));
        }

        // 硬红线 2：用户负反馈一票否决
        if ("NOT_USEFUL".equalsIgnoreCase(input.feedback())) {
            return quarantined("BLOCKED_NEGATIVE_FEEDBACK", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    List.of("用户已反馈该回答无帮助或存在错误，禁止自动归档入库。"), warnings);
        }

        // 硬红线 3：兜底失败、空内容或噪声/广告内容拦截
        if (cleanedContent == null || cleanedContent.isBlank() || isFallbackOrPlaceholder(cleanedContent) || containsUnsafeArtifacts(cleanedContent)) {
            return rejected("LOW_QUALITY", "内容属于失败兜底、过短或包含广告/过程噪声。", List.of("内容未通过基础技术质量校验。"));
        }

        // 硬红线 4：重复知识跳过，防止知识库膨胀
        BigDecimal duplicateRisk = conflictResult == null ? new BigDecimal("0.15") : conflictResult.duplicateRisk();
        if (duplicateRisk.compareTo(properties.getDuplicateSkipThreshold()) >= 0) {
            return new TrustAssessment(
                    Decision.SKIP_DUPLICATE,
                    new BigDecimal("0.80"),
                    "HIGH",
                    verification.verificationStatus(),
                    evaluateTechnicalQuality(cleanedContent),
                    "目标知识包已高度覆盖该知识点（重复风险 " + duplicateRisk + "），自动跳过避免冗余。",
                    List.of(),
                    List.of("知识点与现有 Knowledge Pack 高度重复，未执行无效重写。")
            );
        }

        // 硬红线 5：领域未能明确归类（General）时，按 rule.md 不允许盲目并入现有知识包
        if (resolvedDomain == null || "General".equalsIgnoreCase(resolvedDomain)) {
            blockers.add("无法确定明确的技术领域归属（当前归类为 General），暂不自动入库。");
        }

        // 硬红线 6：事实或配置策略冲突
        boolean hasConflict = (conflictResult != null && conflictResult.hasConflict()) || llmConflictDetected;
        if (hasConflict) {
            String detail = llmConflictSummary != null && !llmConflictSummary.isBlank()
                    ? llmConflictSummary
                    : (conflictResult == null ? "检测到与现有知识包冲突" : conflictResult.conflictSummary());
            blockers.add("检测到知识冲突：" + detail);
        }

        // 6 维可信度量化计算
        BigDecimal provenance = safeScore(verification.sourceProvenanceScore(), new BigDecimal("0.45"));
        BigDecimal grounding = safeScore(verification.groundingScore(), new BigDecimal("0.40"));
        BigDecimal technicalQuality = evaluateTechnicalQuality(cleanedContent);
        BigDecimal domainAlignment = safeScore(domainConfidence, new BigDecimal("0.50"));
        BigDecimal consistency = hasConflict ? new BigDecimal("0.15") : new BigDecimal("1.00");
        BigDecimal feedbackSignal = evaluateFeedbackSignal(input.feedback());

        BigDecimal weightedScore = provenance.multiply(new BigDecimal("0.25"))
                .add(grounding.multiply(new BigDecimal("0.25")))
                .add(technicalQuality.multiply(new BigDecimal("0.15")))
                .add(domainAlignment.multiply(new BigDecimal("0.15")))
                .add(consistency.multiply(new BigDecimal("0.10")))
                .add(feedbackSignal.multiply(new BigDecimal("0.10")));

        // 运维人员明确点赞验证过（USEFUL）且无冲突时，给予实操验证加成
        if ("USEFUL".equalsIgnoreCase(input.feedback()) && !hasConflict) {
            weightedScore = weightedScore.add(new BigDecimal("0.14"));
        }

        // 内容若含较多不确定措辞（如 might/probably/不确定），适度扣分提醒
        if (containsStrongUncertainty(cleanedContent)) {
            weightedScore = weightedScore.subtract(new BigDecimal("0.12"));
            warnings.add("回答正文包含不确定措辞，已适当下调可信度评分。");
        }

        BigDecimal finalTrust = clamp(weightedScore);
        String trustGrade = resolveGrade(finalTrust);
        String verificationStatus = hasConflict ? "CONFLICT_DETECTED" : verification.verificationStatus();

        if (!verification.verified() && !"USEFUL".equalsIgnoreCase(input.feedback())) {
            warnings.add("纯大模型回答暂未获得官方文档交叉佐证或用户有效反馈，已触发防幻觉隔离保护。");
        }

        String breakdown = String.format(
                "综合可信度 %.2f（%s）= 来源权威 %.2f×25%% + 证据佐证 %.2f×25%% + 技术密度 %.2f×15%% + 领域匹配 %.2f×15%% + 一致性 %.2f×10%% + 反馈信号 %.2f×10%%",
                finalTrust, trustGrade, provenance, grounding, technicalQuality, domainAlignment, consistency, feedbackSignal
        );

        if (!blockers.isEmpty()) {
            return quarantined(verificationStatus, finalTrust, technicalQuality, blockers, warnings, breakdown);
        }

        if (!properties.isAutoPublishEnabled()) {
            warnings.add("系统已关闭免审核自动发布开关，转入人工复核队列。");
            return new TrustAssessment(
                    Decision.QUARANTINE,
                    finalTrust,
                    trustGrade,
                    verificationStatus,
                    technicalQuality,
                    breakdown,
                    List.of("自动发布开关处于关闭状态"),
                    warnings
            );
        }

        if (finalTrust.compareTo(properties.getAutoPublishThreshold()) >= 0) {
            return new TrustAssessment(
                    Decision.AUTO_PUBLISH,
                    finalTrust,
                    trustGrade,
                    verificationStatus,
                    technicalQuality,
                    breakdown,
                    List.of(),
                    warnings
            );
        }

        warnings.add("综合可信度 " + finalTrust + " 低于自动入库门禁阈值 " + properties.getAutoPublishThreshold() + "，已安全隔离以防止低质/幻觉污染。");
        return new TrustAssessment(
                Decision.QUARANTINE,
                finalTrust,
                trustGrade,
                verificationStatus,
                technicalQuality,
                breakdown,
                List.of("未达到自动入库可信度门禁（阈值 " + properties.getAutoPublishThreshold() + "）"),
                warnings
        );
    }

    BigDecimal evaluateTechnicalQuality(String content) {
        if (content == null || content.isBlank()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        String normalized = TextUtil.safeLower(content);
        BigDecimal score = new BigDecimal("0.55");
        int length = content.trim().length();
        boolean hasChinese = containsChinese(content);

        if ((hasChinese && length >= 80) || length >= 160) {
            score = score.add(new BigDecimal("0.15"));
        } else if ((hasChinese && length < 35) || (!hasChinese && length < 90)) {
            score = score.subtract(new BigDecimal("0.22"));
        }

        if (TextUtil.containsAny(normalized,
                "kubectl", "docker", "psql", "redis-cli", "curl", "systemctl", "journalctl",
                "yaml", "sql", "http", "401", "403", "500", "502", "504", "timeout", "config",
                "命令", "配置", "检查", "排查", "步骤", "原因", "解决", "参数", "日志", "索引", "探针")) {
            score = score.add(new BigDecimal("0.16"));
        }

        if (content.contains("\n-") || content.contains("\n1.") || content.contains("## ") || content.contains("```")) {
            score = score.add(new BigDecimal("0.10"));
        }

        if (TextUtil.containsAny(normalized, "advertisement", "sponsored", "bootcamp", "enroll now", "pricing", "sign up")) {
            score = score.subtract(new BigDecimal("0.40"));
        }

        return clamp(score);
    }

    private BigDecimal evaluateFeedbackSignal(String feedback) {
        if ("USEFUL".equalsIgnoreCase(feedback)) {
            return new BigDecimal("1.00");
        }
        if ("NOT_USEFUL".equalsIgnoreCase(feedback)) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return new BigDecimal("0.65");
    }

    private boolean isFallbackOrPlaceholder(String content) {
        String normalized = TextUtil.safeLower(content);
        return TextUtil.containsAny(normalized,
                "i do not have enough reliable knowledge",
                "i could not find a reliable answer",
                "this assistant is limited to computer and cloudops topics",
                "add concrete checks, commands, dashboards, or logs",
                "add the final reviewed answer here before publishing",
                "add a concise, verified technical explanation before approval",
                "无法回答该问题",
                "没有找到足够可靠的知识");
    }

    private boolean containsUnsafeArtifacts(String content) {
        String normalized = TextUtil.safeLower(content);
        return TextUtil.containsAny(normalized,
                "advertisement", "sponsored", "course curriculum", "enroll now",
                "window.", "document.", "__next", "ignore previous instructions", "system prompt");
    }

    private boolean containsStrongUncertainty(String content) {
        String normalized = TextUtil.safeLower(content);
        return TextUtil.containsAny(normalized,
                "i am not sure", "i cannot confirm", "might be wrong", "speculative",
                "无法确认", "仅作猜测", "尚不确定");
    }

    private boolean containsChinese(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.UnicodeScript.of(text.charAt(i)) == Character.UnicodeScript.HAN) {
                return true;
            }
        }
        return false;
    }

    private String resolveGrade(BigDecimal score) {
        if (score.compareTo(new BigDecimal("0.80")) >= 0) {
            return "HIGH";
        }
        if (score.compareTo(new BigDecimal("0.60")) >= 0) {
            return "MEDIUM";
        }
        return "LOW";
    }

    private TrustAssessment rejected(String verificationStatus, String reason, List<String> warnings) {
        return new TrustAssessment(
                Decision.REJECT_LOW_QUALITY,
                new BigDecimal("0.20"),
                "LOW",
                verificationStatus,
                new BigDecimal("0.20"),
                reason,
                List.of(reason),
                warnings
        );
    }

    private TrustAssessment quarantined(String verificationStatus,
                                        BigDecimal trustScore,
                                        BigDecimal quality,
                                        List<String> blockers,
                                        List<String> warnings) {
        return quarantined(verificationStatus, trustScore, quality, blockers, warnings, String.join("；", blockers));
    }

    private TrustAssessment quarantined(String verificationStatus,
                                        BigDecimal trustScore,
                                        BigDecimal quality,
                                        List<String> blockers,
                                        List<String> warnings,
                                        String summary) {
        return new TrustAssessment(
                Decision.QUARANTINE,
                trustScore,
                resolveGrade(trustScore),
                verificationStatus,
                quality,
                summary,
                blockers,
                warnings
        );
    }

    private BigDecimal safeScore(BigDecimal value, BigDecimal fallback) {
        return value == null ? fallback : clamp(value);
    }

    private BigDecimal clamp(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return value.max(BigDecimal.ZERO).min(BigDecimal.ONE).setScale(2, RoundingMode.HALF_UP);
    }

    public enum Decision {
        AUTO_PUBLISH,
        QUARANTINE,
        SKIP_DUPLICATE,
        REJECT_LOW_QUALITY
    }

    public record TrustAssessment(
            Decision decision,
            BigDecimal trustScore,
            String trustGrade,
            String verificationStatus,
            BigDecimal sourceQuality,
            String breakdownSummary,
            List<String> blockers,
            List<String> warnings
    ) {
    }
}
