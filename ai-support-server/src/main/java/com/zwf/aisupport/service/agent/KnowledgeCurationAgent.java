package com.zwf.aisupport.service.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zwf.aisupport.common.util.KnowledgeCategoryResolver;
import com.zwf.aisupport.common.util.TextUtil;
import com.zwf.aisupport.config.KnowledgeCurationAgentProperties;
import com.zwf.aisupport.entity.KnowledgeArticle;
import com.zwf.aisupport.service.LlmGatewayService;
import com.zwf.aisupport.service.impl.AiQueryUnderstandingService;
import com.zwf.aisupport.service.impl.KnowledgePackReorganizer;
import com.zwf.aisupport.vo.AgentStepTraceVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 自主知识整理 Agent 核心编排引擎（Plan -> Tool-Use Verify -> Trust Gate -> Semantic Refactor -> Critic Self-Repair）。
 * 负责将 AI 大模型回答记录、外部证据与文档洞察，经过多工具核验与独立质检后，免人工审核直接转化为可落库的高可信 Knowledge Pack 更新方案。
 */
@Component
public class KnowledgeCurationAgent {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeCurationAgent.class);
    private static final Pattern VERIFICATION_STATUS_BLOCK = Pattern.compile(
            "(?is)\\n*##\\s*Verification Status\\b.*$"
    );
    private static final Pattern REFERENCES_BLOCK = Pattern.compile(
            "(?is)\\n*##\\s*References\\b.*$"
    );

    private final AiQueryUnderstandingService queryUnderstandingService;
    private final InternalKnowledgeLookupTool internalLookupTool;
    private final ExternalEvidenceVerificationTool externalVerificationTool;
    private final KnowledgeConflictAndDedupTool conflictAndDedupTool;
    private final KnowledgeTrustEvaluator trustEvaluator;
    private final KnowledgeRefactoringCritic refactoringCritic;
    private final KnowledgePackReorganizer knowledgePackReorganizer;
    private final LlmGatewayService llmGatewayService;
    private final KnowledgeCurationAgentProperties properties;
    private final ObjectMapper objectMapper;

    public KnowledgeCurationAgent(AiQueryUnderstandingService queryUnderstandingService,
                                  InternalKnowledgeLookupTool internalLookupTool,
                                  ExternalEvidenceVerificationTool externalVerificationTool,
                                  KnowledgeConflictAndDedupTool conflictAndDedupTool,
                                  KnowledgeTrustEvaluator trustEvaluator,
                                  KnowledgeRefactoringCritic refactoringCritic,
                                  KnowledgePackReorganizer knowledgePackReorganizer,
                                  LlmGatewayService llmGatewayService,
                                  KnowledgeCurationAgentProperties properties,
                                  ObjectMapper objectMapper) {
        this.queryUnderstandingService = queryUnderstandingService;
        this.internalLookupTool = internalLookupTool;
        this.externalVerificationTool = externalVerificationTool;
        this.conflictAndDedupTool = conflictAndDedupTool;
        this.trustEvaluator = trustEvaluator;
        this.refactoringCritic = refactoringCritic;
        this.knowledgePackReorganizer = knowledgePackReorganizer;
        this.llmGatewayService = llmGatewayService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public AgentCurationResult evaluateAndPrepare(KnowledgeCurationInput input, boolean allowLiveWebSearch) {
        List<AgentStepTraceVO> trace = new ArrayList<>();
        int llmCalls = 0;

        // Step 1: 领域范围守卫 + 内容清洗提炼
        LocalDateTime step1Start = LocalDateTime.now();
        String cleanedContent = cleanIncomingAnswer(input.content());
        String scopeProbe = (input.question() == null ? "" : input.question()) + " "
                + (input.title() == null ? "" : input.title()) + " "
                + cleanedContent;
        boolean inScope = queryUnderstandingService.isComputerRelated(scopeProbe);
        String targetDomain = KnowledgeCategoryResolver.infer(input.category(), input.combinedText());
        BigDecimal domainConfidence = resolveDomainConfidence(targetDomain, input.combinedText());
        trace.add(stepTrace(
                "SCOPE_AND_EXTRACTION",
                "scope_and_extraction_guard",
                inScope ? "SUCCEEDED" : "REJECTED",
                inScope
                        ? "归类领域: " + targetDomain + "（置信度 " + domainConfidence + "），已剥离过程标签与参考尾注。"
                        : "内容超出计算机/CloudOps 技术范围，已阻断。",
                step1Start
        ));

        if (!inScope || cleanedContent.isBlank()) {
            KnowledgeTrustEvaluator.TrustAssessment rejected = trustEvaluator.evaluate(
                    input, targetDomain, domainConfidence,
                    new ExternalEvidenceVerificationTool.VerificationResult("OUT_OF_SCOPE", false, false, BigDecimal.ZERO, BigDecimal.ZERO, List.of(), null, "超出范围"),
                    null, cleanedContent, inScope, false, ""
            );
            return buildTerminalResult(input, targetDomain, domainConfidence, null, "Core Concepts",
                    new BigDecimal("0.00"), rejected, cleanedContent, null, List.of(), "", trace, llmCalls, false);
        }

        // Step 2: 工具调用 1 — 检索内部 Knowledge Packs & Chunks 定位最佳目标
        LocalDateTime step2Start = LocalDateTime.now();
        InternalKnowledgeLookupTool.LookupResult lookup = internalLookupTool.lookup(targetDomain, input.combinedText());
        KnowledgeArticle targetArticle = lookup.targetArticle();
        String targetSection = lookup.suggestedSection();
        trace.add(stepTrace(
                "INTERNAL_KNOWLEDGE_LOOKUP",
                InternalKnowledgeLookupTool.TOOL_NAME,
                "SUCCEEDED",
                lookup.hasTarget()
                        ? "定位到同域目标 Knowledge Pack #" + targetArticle.getId() + "《" + targetArticle.getTitle() + "》，建议章节: " + targetSection
                        : "同域（" + targetDomain + "）暂无匹配 Knowledge Pack，计划创建新知识包。",
                step2Start
        ));

        // Step 3: 工具调用 2 — 外部权威证据交叉核验（重点防护 AI_ONLY 幻觉）
        LocalDateTime step3Start = LocalDateTime.now();
        ExternalEvidenceVerificationTool.VerificationResult verification =
                externalVerificationTool.verify(input, allowLiveWebSearch);
        trace.add(stepTrace(
                "EVIDENCE_VERIFICATION",
                ExternalEvidenceVerificationTool.TOOL_NAME,
                verification.verified() ? "SUCCEEDED" : "WARNING",
                verification.summary(),
                step3Start
        ));

        // Step 4: 工具调用 3 — 重复率计算与配置/策略冲突检测
        LocalDateTime step4Start = LocalDateTime.now();
        KnowledgeConflictAndDedupTool.ConflictAndDedupResult conflictResult =
                conflictAndDedupTool.analyze(cleanedContent, targetArticle);
        trace.add(stepTrace(
                "CONFLICT_AND_DEDUP",
                KnowledgeConflictAndDedupTool.TOOL_NAME,
                conflictResult.hasConflict() ? "WARNING" : "SUCCEEDED",
                conflictResult.summary(),
                step4Start
        ));

        // Step 5: 首次多维可信度评估与安全红线判断
        LocalDateTime step5Start = LocalDateTime.now();
        KnowledgeTrustEvaluator.TrustAssessment assessment = trustEvaluator.evaluate(
                input, targetDomain, domainConfidence, verification, conflictResult, cleanedContent, true, false, ""
        );
        trace.add(stepTrace(
                "TRUST_GATE_EVALUATION",
                "knowledge_trust_evaluator",
                assessment.decision() == KnowledgeTrustEvaluator.Decision.AUTO_PUBLISH ? "SUCCEEDED"
                        : (assessment.decision() == KnowledgeTrustEvaluator.Decision.SKIP_DUPLICATE ? "SKIPPED" : "WARNING"),
                assessment.breakdownSummary() + " -> 初步决策: " + assessment.decision().name(),
                step5Start
        ));

        String proposalTitle = buildProposalTitle(targetDomain, input.title(), input.question());
        String proposalSummary = buildDeterministicSummary(targetSection, cleanedContent);

        // 若未达自动发布门禁（跳过重复 / 低质拒收 / 隔离），不浪费 LLM 重构 Token，直接返回审计结果
        if (assessment.decision() != KnowledgeTrustEvaluator.Decision.AUTO_PUBLISH) {
            return buildTerminalResult(
                    input, targetDomain, domainConfidence, targetArticle, targetSection,
                    conflictResult.duplicateRisk(), assessment, proposalSummary, null,
                    verification.verifiedUrls(), conflictResult.conflictSummary(), trace, llmCalls, false
            );
        }

        // Step 6: 语义融合重构 + Step 7: 独立 Critic 质检反思（支持自修复重试 + 确定性双语安全回退）
        String finalArticleContent = null;
        String finalReasoning = assessment.breakdownSummary();
        String finalConflictSummary = conflictResult.conflictSummary();
        boolean usedLlmRefactor = false;
        boolean criticPassed = false;
        String criticFeedback = "";

        if (properties.isLlmEnabled() && llmGatewayService.isConfigured()) {
            int maxAttempts = 1 + properties.getMaxSelfRepairAttempts();
            String repairFeedback = "";
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                LocalDateTime llmStart = LocalDateTime.now();
                llmCalls++;
                Optional<LlmCuratedPayload> llmPayload = invokeLlmRefactor(
                        input, targetDomain, targetSection, targetArticle, cleanedContent, verification, repairFeedback
                );
                if (llmPayload.isEmpty()) {
                    trace.add(stepTrace(
                            "SEMANTIC_REFACTOR_LLM_" + attempt,
                            "llm_semantic_refactor",
                            "FALLBACK",
                            "模型未返回有效 JSON 重构结果，将回退至确定性双语融合器。",
                            llmStart
                    ));
                    break;
                }

                LlmCuratedPayload payload = llmPayload.get();
                if (payload.hasConflict()) {
                    finalConflictSummary = payload.conflictSummary().isBlank()
                            ? "大模型语义比对检测到与现有知识包存在事实冲突。"
                            : payload.conflictSummary();
                    trace.add(stepTrace(
                            "SEMANTIC_REFACTOR_LLM_" + attempt,
                            "llm_semantic_refactor",
                            "WARNING",
                            "模型识别出语义冲突：" + finalConflictSummary,
                            llmStart
                    ));
                    KnowledgeTrustEvaluator.TrustAssessment conflictAssessment = trustEvaluator.evaluate(
                            input, targetDomain, domainConfidence, verification, conflictResult,
                            cleanedContent, true, true, finalConflictSummary
                    );
                    return buildTerminalResult(
                            input, targetDomain, domainConfidence, targetArticle, targetSection,
                            conflictResult.duplicateRisk(), conflictAssessment, proposalSummary, null,
                            verification.verifiedUrls(), finalConflictSummary, trace, llmCalls, false
                    );
                }

                if (!payload.proposalTitle().isBlank()) {
                    proposalTitle = TextUtil.limit(payload.proposalTitle(), 300);
                }
                if (!payload.targetSection().isBlank()) {
                    targetSection = TextUtil.limit(payload.targetSection(), 120);
                }
                if (!payload.proposalSummary().isBlank()) {
                    proposalSummary = payload.proposalSummary();
                }
                if (!payload.reasoning().isBlank()) {
                    finalReasoning = payload.reasoning() + " | " + assessment.breakdownSummary();
                }

                trace.add(stepTrace(
                        "SEMANTIC_REFACTOR_LLM_" + attempt,
                        "llm_semantic_refactor",
                        "SUCCEEDED",
                        "已完成第 " + attempt + " 次章节级语义融合（目标章节: " + targetSection + "）。",
                        llmStart
                ));

                LocalDateTime criticStart = LocalDateTime.now();
                KnowledgeRefactoringCritic.CriticReport report = refactoringCritic.inspect(
                        payload.reorganizedArticle(), targetArticle, targetDomain, verification.verifiedUrls()
                );
                trace.add(stepTrace(
                        "CRITIC_SELF_CHECK_" + attempt,
                        KnowledgeRefactoringCritic.TOOL_NAME,
                        report.passed() ? "SUCCEEDED" : "WARNING",
                        report.passed()
                                ? "自检通过（原知识点保留率 " + report.contentRetentionRatio() + "，无过程噪声与未验证链接）。"
                                : "自检发现问题：" + report.issueSummary(),
                        criticStart
                ));

                if (report.passed()) {
                    finalArticleContent = payload.reorganizedArticle();
                    usedLlmRefactor = true;
                    criticPassed = true;
                    break;
                }
                repairFeedback = report.issueSummary();
                criticFeedback = report.issueSummary();
            }
        }

        // 若 LLM 未启用或未通过自检，采用增强后的确定性双语 KnowledgePackReorganizer 生成并通过 Critic 质检
        if (!criticPassed) {
            LocalDateTime fallbackStart = LocalDateTime.now();
            String deterministicArticle = knowledgePackReorganizer.previewReorganizedContent(
                    targetArticle,
                    proposalTitle,
                    targetDomain,
                    cleanedContent,
                    "Autonomous Agent " + input.sourceType()
            );
            KnowledgeRefactoringCritic.CriticReport deterministicReport = refactoringCritic.inspect(
                    deterministicArticle, targetArticle, targetDomain, verification.verifiedUrls()
            );
            trace.add(stepTrace(
                    "DETERMINISTIC_REFACTOR_AND_CRITIC",
                    KnowledgeRefactoringCritic.TOOL_NAME,
                    deterministicReport.passed() ? "SUCCEEDED" : "FAILED",
                    deterministicReport.passed()
                            ? "采用双语确定性融合器完成安全重构并通过质检（保留率 " + deterministicReport.contentRetentionRatio() + "）。"
                            : "确定性重构亦未通过质检：" + deterministicReport.issueSummary(),
                    fallbackStart
            ));
            if (deterministicReport.passed()) {
                finalArticleContent = deterministicArticle;
                criticPassed = true;
            } else {
                criticFeedback = deterministicReport.issueSummary();
            }
        }

        if (!criticPassed || finalArticleContent == null || finalArticleContent.isBlank()) {
            List<String> warnings = new ArrayList<>(assessment.warnings());
            warnings.add("重构产物未通过独立质检反思：" + criticFeedback);
            KnowledgeTrustEvaluator.TrustAssessment failedSelfCheck = new KnowledgeTrustEvaluator.TrustAssessment(
                    KnowledgeTrustEvaluator.Decision.QUARANTINE,
                    assessment.trustScore(),
                    assessment.trustGrade(),
                    "SELF_CHECK_FAILED",
                    assessment.sourceQuality(),
                    assessment.breakdownSummary() + " | 质检拦截: " + criticFeedback,
                    List.of("自检未通过：" + criticFeedback),
                    warnings
            );
            return buildTerminalResult(
                    input, targetDomain, domainConfidence, targetArticle, targetSection,
                    conflictResult.duplicateRisk(), failedSelfCheck, proposalSummary, null,
                    verification.verifiedUrls(), finalConflictSummary, trace, llmCalls, usedLlmRefactor
            );
        }

        String recommendedAction = targetArticle == null ? "CREATE_PACK" : "UPDATE_SECTION";
        return new AgentCurationResult(
                KnowledgeTrustEvaluator.Decision.AUTO_PUBLISH,
                recommendedAction,
                targetDomain,
                targetArticle,
                targetSection,
                domainConfidence,
                lookup.alignmentConfidence(),
                assessment.sourceQuality(),
                conflictResult.duplicateRisk(),
                assessment.trustScore(),
                assessment.trustGrade(),
                assessment.verificationStatus(),
                proposalTitle,
                proposalSummary,
                finalArticleContent,
                finalReasoning,
                String.join(" ", assessment.warnings()),
                verification.verifiedUrls(),
                finalConflictSummary,
                trace,
                llmCalls,
                usedLlmRefactor
        );
    }

    private Optional<LlmCuratedPayload> invokeLlmRefactor(KnowledgeCurationInput input,
                                                          String targetDomain,
                                                          String targetSection,
                                                          KnowledgeArticle targetArticle,
                                                          String cleanedContent,
                                                          ExternalEvidenceVerificationTool.VerificationResult verification,
                                                          String repairFeedback) {
        String existingArticleContent = targetArticle == null
                ? "NONE (Create a new Knowledge Pack for domain: " + targetDomain + ")"
                : TextUtil.limit(targetArticle.getContent(), 3600);
        String verifiedUrlsText = verification.verifiedUrls().isEmpty()
                ? "NONE"
                : String.join("\n", verification.verifiedUrls());

        String promptInput = """
                Source type: %s
                Source origin: %s
                Target domain: %s
                Suggested target section: %s
                User question: %s
                Verified evidence URLs:
                %s

                Verification excerpt:
                %s

                Existing target Knowledge Pack:
                %s

                New AI answer knowledge to distill and integrate:
                %s

                Repair feedback from previous self-check (empty if first attempt):
                %s
                """.formatted(
                input.sourceType(),
                input.sourceOrigin(),
                targetDomain,
                targetSection,
                input.question() == null ? "-" : input.question(),
                verifiedUrlsText,
                verification.verifiedExcerpt() == null ? "-" : TextUtil.limit(verification.verifiedExcerpt(), 1200),
                existingArticleContent,
                TextUtil.limit(cleanedContent, 2400),
                repairFeedback == null || repairFeedback.isBlank() ? "NONE" : repairFeedback
        );

        return llmGatewayService.curateAndRefactorKnowledge(promptInput)
                .flatMap(this::parseLlmPayload);
    }

    private Optional<LlmCuratedPayload> parseLlmPayload(String rawResponse) {
        if (rawResponse == null || rawResponse.isBlank()) {
            return Optional.empty();
        }
        try {
            String json = stripMarkdownFence(rawResponse.trim());
            int start = json.indexOf('{');
            int end = json.lastIndexOf('}');
            if (start < 0 || end <= start) {
                return Optional.empty();
            }
            JsonNode node = objectMapper.readTree(json.substring(start, end + 1));
            String article = node.path("reorganizedArticle").asText("").trim();
            boolean hasConflict = node.path("hasConflict").asBoolean(false);
            if (!hasConflict && article.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new LlmCuratedPayload(
                    node.path("proposalTitle").asText("").trim(),
                    node.path("targetSection").asText("").trim(),
                    hasConflict,
                    node.path("conflictSummary").asText("").trim(),
                    node.path("reasoning").asText("").trim(),
                    node.path("proposalSummary").asText("").trim(),
                    article
            ));
        } catch (Exception exception) {
            log.warn("Failed to parse Agent LLM curation JSON: {}", exception.getMessage());
            return Optional.empty();
        }
    }

    private String stripMarkdownFence(String text) {
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline > 0) {
                text = text.substring(firstNewline + 1);
            }
            if (text.endsWith("```")) {
                text = text.substring(0, text.length() - 3);
            }
        }
        return text.trim();
    }

    private AgentCurationResult buildTerminalResult(KnowledgeCurationInput input,
                                                    String targetDomain,
                                                    BigDecimal domainConfidence,
                                                    KnowledgeArticle targetArticle,
                                                    String targetSection,
                                                    BigDecimal duplicateRisk,
                                                    KnowledgeTrustEvaluator.TrustAssessment assessment,
                                                    String proposalSummary,
                                                    String finalArticleContent,
                                                    List<String> evidenceUrls,
                                                    String conflictSummary,
                                                    List<AgentStepTraceVO> trace,
                                                    int llmCalls,
                                                    boolean usedLlmRefactor) {
        String action = switch (assessment.decision()) {
            case REJECT_LOW_QUALITY -> "REJECT_LOW_QUALITY";
            case SKIP_DUPLICATE -> "SKIP_DUPLICATE";
            case QUARANTINE -> "General".equalsIgnoreCase(targetDomain)
                    ? "NEEDS_MANUAL_CLASSIFICATION"
                    : (conflictSummary != null && !conflictSummary.isBlank() ? "RESOLVE_CONFLICT" : "NEEDS_VERIFICATION");
            case AUTO_PUBLISH -> targetArticle == null ? "CREATE_PACK" : "UPDATE_SECTION";
        };
        List<String> allWarnings = new ArrayList<>();
        if (assessment.blockers() != null) {
            allWarnings.addAll(assessment.blockers());
        }
        if (assessment.warnings() != null) {
            allWarnings.addAll(assessment.warnings());
        }
        String warningsText = allWarnings.stream().filter(w -> w != null && !w.isBlank()).distinct()
                .reduce((l, r) -> l + " " + r).orElse("");

        return new AgentCurationResult(
                assessment.decision(),
                action,
                targetDomain,
                targetArticle,
                targetSection,
                domainConfidence,
                new BigDecimal(targetArticle == null ? "0.60" : "0.78"),
                assessment.sourceQuality(),
                duplicateRisk,
                assessment.trustScore(),
                assessment.trustGrade(),
                assessment.verificationStatus(),
                buildProposalTitle(targetDomain, input.title(), input.question()),
                proposalSummary,
                finalArticleContent,
                assessment.breakdownSummary(),
                warningsText,
                evidenceUrls == null ? List.of() : evidenceUrls,
                conflictSummary == null ? "" : conflictSummary,
                trace,
                llmCalls,
                usedLlmRefactor
        );
    }

    String cleanIncomingAnswer(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String stripped = VERIFICATION_STATUS_BLOCK.matcher(raw).replaceAll("");
        stripped = REFERENCES_BLOCK.matcher(stripped).replaceAll("");
        return stripped
                .replaceAll("(?im)^\\s*#{1,6}\\s*(Direct Answer|Explanation|Common Causes|Recommended Actions|References|Verification Status)\\s*$", "")
                .replaceAll("(?im)^\\s*(Title|Purpose|Knowledge Candidate|Reviewed Model Answer|Reviewed Web Answer|Original question|Observed answer|Review checklist)\\s*:?.*$", "")
                .replaceAll("(?im)^\\s*-?\\s*https?://\\S+\\s*$", "")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private BigDecimal resolveDomainConfidence(String category, String text) {
        if (category == null || "General".equalsIgnoreCase(category)) {
            return new BigDecimal("0.35");
        }
        String normalized = TextUtil.safeLower(text);
        String primaryKeyword = category.toLowerCase(Locale.ROOT).split("[ /]+")[0];
        return normalized.contains(primaryKeyword)
                ? new BigDecimal("0.90")
                : new BigDecimal("0.78");
    }

    private String buildProposalTitle(String category, String title, String question) {
        String base = (question != null && !question.isBlank()) ? question : title;
        if (base == null || base.isBlank()) {
            base = category + " Knowledge Update";
        }
        String cleaned = base
                .replaceAll("(?i)^(reviewed|external evidence|document insight|model answer)\\s*:?\\s*", "")
                .replaceAll("(?i)\\b(runbooks?|playbooks?|sops?)\\b", "")
                .replaceAll("\\s+", " ")
                .trim();
        return TextUtil.limit(category + ": " + cleaned, 300);
    }

    private String buildDeterministicSummary(String section, String cleanedContent) {
        List<String> points = knowledgePackReorganizer.extractNormalizedKnowledgePoints(cleanedContent);
        if (points.isEmpty()) {
            return "## " + section + "\n\n- " + TextUtil.limit(cleanedContent.replaceAll("\\s+", " ").trim(), 280);
        }
        String bullets = points.stream()
                .limit(6)
                .map(point -> "- " + TextUtil.limit(point, 260))
                .reduce((left, right) -> left + "\n" + right)
                .orElse("");
        return "## " + section + "\n\n" + bullets;
    }

    private AgentStepTraceVO stepTrace(String step, String toolName, String status, String summary, LocalDateTime startedAt) {
        LocalDateTime completedAt = LocalDateTime.now();
        AgentStepTraceVO vo = new AgentStepTraceVO();
        vo.setStep(step);
        vo.setToolName(toolName);
        vo.setStatus(status);
        vo.setSummary(TextUtil.limit(summary, 320));
        vo.setStartedAt(startedAt);
        vo.setCompletedAt(completedAt);
        vo.setDurationMs(Math.max(0L, Duration.between(startedAt, completedAt).toMillis()));
        return vo;
    }

    private record LlmCuratedPayload(
            String proposalTitle,
            String targetSection,
            boolean hasConflict,
            String conflictSummary,
            String reasoning,
            String proposalSummary,
            String reorganizedArticle
    ) {
    }

    public record AgentCurationResult(
            KnowledgeTrustEvaluator.Decision decision,
            String recommendedAction,
            String targetDomain,
            KnowledgeArticle targetArticle,
            String targetSection,
            BigDecimal domainConfidence,
            BigDecimal coverageConfidence,
            BigDecimal sourceQuality,
            BigDecimal duplicateRisk,
            BigDecimal trustScore,
            String trustGrade,
            String verificationStatus,
            String proposalTitle,
            String proposalContent,
            String refactoredArticleContent,
            String reasoning,
            String warnings,
            List<String> evidenceUrls,
            String conflictSummary,
            List<AgentStepTraceVO> traceSteps,
            int llmCallsUsed,
            boolean usedLlmRefactor
    ) {
    }
}
