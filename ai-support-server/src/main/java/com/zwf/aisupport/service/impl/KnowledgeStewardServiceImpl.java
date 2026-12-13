package com.zwf.aisupport.service.impl;

import com.zwf.aisupport.common.exception.BusinessException;
import com.zwf.aisupport.common.util.CurrentUserUtil;
import com.zwf.aisupport.common.util.KnowledgeArticleVoMapper;
import com.zwf.aisupport.common.util.KnowledgeCategoryResolver;
import com.zwf.aisupport.common.util.PageRequestUtil;
import com.zwf.aisupport.common.util.TextUtil;
import com.zwf.aisupport.config.KnowledgeCurationAgentProperties;
import com.zwf.aisupport.entity.AiQuestionLog;
import com.zwf.aisupport.entity.DocumentKnowledgeCandidate;
import com.zwf.aisupport.entity.KnowledgeArticle;
import com.zwf.aisupport.entity.KnowledgeStewardTask;
import com.zwf.aisupport.entity.WebEvidence;
import com.zwf.aisupport.entity.WebEvidenceSource;
import com.zwf.aisupport.mapper.AiQuestionLogMapper;
import com.zwf.aisupport.mapper.DocumentKnowledgeCandidateMapper;
import com.zwf.aisupport.mapper.KnowledgeArticleMapper;
import com.zwf.aisupport.mapper.KnowledgeStewardTaskMapper;
import com.zwf.aisupport.mapper.WebEvidenceMapper;
import com.zwf.aisupport.mapper.WebEvidenceSourceMapper;
import com.zwf.aisupport.service.KnowledgeStewardService;
import com.zwf.aisupport.service.agent.AgentTraceCodec;
import com.zwf.aisupport.service.agent.KnowledgeCurationAgent;
import com.zwf.aisupport.service.agent.KnowledgeCurationInput;
import com.zwf.aisupport.service.agent.KnowledgeCurationPublicationService;
import com.zwf.aisupport.service.agent.KnowledgeTrustEvaluator;
import com.zwf.aisupport.vo.AiAnswerSourceVO;
import com.zwf.aisupport.vo.AiAnswerVO;
import com.zwf.aisupport.vo.KnowledgeArticleVO;
import com.zwf.aisupport.vo.KnowledgeStewardRunVO;
import com.zwf.aisupport.vo.KnowledgeStewardSummaryVO;
import com.zwf.aisupport.vo.KnowledgeStewardTaskVO;
import com.zwf.aisupport.vo.PageVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * 重构后的自主知识库整理服务。
 * 由 KnowledgeCurationAgent 驱动多步骤工具核验、可信度门禁、冲突/去重检查与语义重构，
 * 高可信 AI 回答记录免人工审核直接归纳进知识库并重建语义 Chunk，同时提供完整审计轨迹、反馈联动与一键回滚。
 */
@Service
public class KnowledgeStewardServiceImpl implements KnowledgeStewardService {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeStewardServiceImpl.class);

    public static final String STATUS_AUTO_PUBLISHED = "AUTO_PUBLISHED";
    public static final String STATUS_QUARANTINED = "QUARANTINED";
    public static final String STATUS_NEEDS_ADMIN_REVIEW = "NEEDS_ADMIN_REVIEW";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_SKIPPED_DUPLICATE = "SKIPPED_DUPLICATE";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_ROLLED_BACK = "ROLLED_BACK";

    private static final String SOURCE_AI_ANSWER_LOG = "AI_ANSWER_LOG";
    private static final String SOURCE_WEB_EVIDENCE = "WEB_EVIDENCE";
    private static final String SOURCE_DOCUMENT_CANDIDATE = "DOCUMENT_CANDIDATE";

    private final WebEvidenceMapper webEvidenceMapper;
    private final WebEvidenceSourceMapper webEvidenceSourceMapper;
    private final DocumentKnowledgeCandidateMapper documentCandidateMapper;
    private final AiQuestionLogMapper aiQuestionLogMapper;
    private final KnowledgeArticleMapper knowledgeArticleMapper;
    private final KnowledgeStewardTaskMapper taskMapper;
    private final KnowledgeCurationAgent curationAgent;
    private final KnowledgeCurationPublicationService publicationService;
    private final AgentTraceCodec agentTraceCodec;
    private final KnowledgeCurationAgentProperties properties;
    private final Executor curationExecutor;

    public KnowledgeStewardServiceImpl(WebEvidenceMapper webEvidenceMapper,
                                       WebEvidenceSourceMapper webEvidenceSourceMapper,
                                       DocumentKnowledgeCandidateMapper documentCandidateMapper,
                                       AiQuestionLogMapper aiQuestionLogMapper,
                                       KnowledgeArticleMapper knowledgeArticleMapper,
                                       KnowledgeStewardTaskMapper taskMapper,
                                       KnowledgeCurationAgent curationAgent,
                                       KnowledgeCurationPublicationService publicationService,
                                       AgentTraceCodec agentTraceCodec,
                                       KnowledgeCurationAgentProperties properties,
                                       @Qualifier("knowledgeCurationExecutor") Executor curationExecutor) {
        this.webEvidenceMapper = webEvidenceMapper;
        this.webEvidenceSourceMapper = webEvidenceSourceMapper;
        this.documentCandidateMapper = documentCandidateMapper;
        this.aiQuestionLogMapper = aiQuestionLogMapper;
        this.knowledgeArticleMapper = knowledgeArticleMapper;
        this.taskMapper = taskMapper;
        this.curationAgent = curationAgent;
        this.publicationService = publicationService;
        this.agentTraceCodec = agentTraceCodec;
        this.properties = properties;
        this.curationExecutor = curationExecutor;
    }

    @Override
    public KnowledgeStewardRunVO run(Integer limit) {
        CurrentUserUtil.requireAdmin("Only administrators can run the Knowledge Steward");
        Long currentUserId = CurrentUserUtil.requireCurrentUserId();
        return executeBatchSweep(limit, currentUserId);
    }

    @Override
    public KnowledgeStewardRunVO runAutonomousSweep() {
        return executeBatchSweep(properties.getScheduledBatchLimit(), null);
    }

    private KnowledgeStewardRunVO executeBatchSweep(Integer limit, Long actorUserId) {
        int safeLimit = Math.max(1, Math.min(limit == null ? 20 : limit, 50));
        KnowledgeStewardRunVO run = new KnowledgeStewardRunVO();

        // 优先整理 AI 大模型回答记录（直接归纳回答中的高可信运维知识）
        for (AiQuestionLog questionLog : aiQuestionLogMapper.findStewardCandidates(safeLimit)) {
            run.setScannedQuestionLogs(run.getScannedQuestionLogs() + 1);
            processInput(buildInputFromQuestionLog(questionLog, null, actorUserId), actorUserId, run, true, null);
        }
        // 整理尚未被回答记录归并的外部证据
        for (WebEvidence evidence : webEvidenceMapper.findPendingReviewLimited(safeLimit)) {
            run.setScannedWebEvidence(run.getScannedWebEvidence() + 1);
            processInput(buildInputFromWebEvidence(evidence, actorUserId), actorUserId, run, true, null);
        }
        // 整理上传文档提取出的高价值知识候选
        for (DocumentKnowledgeCandidate candidate : documentCandidateMapper.findPendingReviewLimited(safeLimit)) {
            run.setScannedDocumentCandidates(run.getScannedDocumentCandidates() + 1);
            processInput(buildInputFromDocumentCandidate(candidate, actorUserId), actorUserId, run, false, null);
        }
        return run;
    }

    @Override
    public void curateAnswerLogAsync(AiQuestionLog questionLog, AiAnswerVO answer, Long userId) {
        if (!isEligibleForAutonomousCuration(questionLog, answer)) {
            return;
        }

        KnowledgeCurationInput input = buildRealtimeAnswerInput(questionLog, answer, userId);
        if (input == null || input.sourceId() == null) {
            return;
        }

        Runnable task = () -> {
            try {
                KnowledgeStewardRunVO run = new KnowledgeStewardRunVO();
                processInput(input, userId, run, true, null);
                log.info("Autonomous knowledge curation finished: sourceType={}, sourceId={}, autoPublished={}, quarantined={}, duplicateSkipped={}",
                        input.sourceType(), input.sourceId(),
                        run.getAutoPublishedCount(), run.getQuarantinedCount(), run.getSkippedDuplicateCount());
            } catch (Exception exception) {
                log.warn("Autonomous knowledge curation failed for source {}#{}: {}",
                        input.sourceType(), input.sourceId(), exception.getMessage());
            }
        };

        if (properties.isAsyncEnabled() && curationExecutor != null) {
            curationExecutor.execute(task);
        } else {
            task.run();
        }
    }

    @Override
    public void onQuestionLogFeedback(AiQuestionLog questionLog) {
        if (questionLog == null || questionLog.getId() == null || questionLog.getFeedback() == null) {
            return;
        }
        Runnable feedbackTask = () -> {
            try {
                KnowledgeStewardTask existing = taskMapper.findLatestBySource(SOURCE_AI_ANSWER_LOG, questionLog.getId());
                if ("NOT_USEFUL".equalsIgnoreCase(questionLog.getFeedback())) {
                    if (existing != null && (STATUS_AUTO_PUBLISHED.equals(existing.getStatus()) || STATUS_APPROVED.equals(existing.getStatus()))) {
                        String note = appendWarning(existing.getWarnings(),
                                "用户反馈该回答无帮助或可能存在偏差（" + safeText(questionLog.getFeedbackComment(), "未填写原因") + "），建议核查并按需一键回滚。");
                        taskMapper.flagNegativeFeedback(existing.getId(), note);
                    }
                    return;
                }

                if ("USEFUL".equalsIgnoreCase(questionLog.getFeedback())) {
                    if (existing != null && (STATUS_AUTO_PUBLISHED.equals(existing.getStatus()) || STATUS_APPROVED.equals(existing.getStatus()))) {
                        return;
                    }
                    KnowledgeCurationInput input = buildInputFromQuestionLog(questionLog, null, questionLog.getUserId());
                    KnowledgeStewardRunVO run = new KnowledgeStewardRunVO();
                    processInput(input, questionLog.getUserId(), run, true, existing);
                }
            } catch (Exception exception) {
                log.warn("Feedback-triggered knowledge curation failed for logId={}: {}",
                        questionLog.getId(), exception.getMessage());
            }
        };

        if (properties.isAsyncEnabled() && curationExecutor != null) {
            curationExecutor.execute(feedbackTask);
        } else {
            feedbackTask.run();
        }
    }

    @Override
    public KnowledgeStewardTaskVO curateQuestionLog(Long questionLogId) {
        CurrentUserUtil.requireAdmin("Only administrators can trigger Agent curation on question logs");
        Long currentUserId = CurrentUserUtil.requireCurrentUserId();
        AiQuestionLog questionLog = aiQuestionLogMapper.findById(questionLogId);
        if (questionLog == null) {
            throw new BusinessException("AI question log not found");
        }
        KnowledgeStewardTask existing = taskMapper.findLatestBySource(SOURCE_AI_ANSWER_LOG, questionLogId);
        if (existing != null && (STATUS_AUTO_PUBLISHED.equals(existing.getStatus()) || STATUS_APPROVED.equals(existing.getStatus()))) {
            return toVO(existing);
        }

        KnowledgeCurationInput input = buildInputFromQuestionLog(questionLog, null, currentUserId);
        KnowledgeStewardRunVO run = new KnowledgeStewardRunVO();
        KnowledgeStewardTask processed = processInput(input, currentUserId, run, true, existing);
        if (processed == null) {
            throw new BusinessException("该回答记录未通过基础质量或技术领域校验，无法整理归档");
        }
        return toVO(processed.getId() != null ? nonNullTask(taskMapper.findById(processed.getId()), processed) : processed);
    }

    @Override
    public KnowledgeStewardTaskVO reverify(Long id) {
        CurrentUserUtil.requireAdmin("Only administrators can re-verify Knowledge Steward tasks");
        Long currentUserId = CurrentUserUtil.requireCurrentUserId();
        KnowledgeStewardTask task = requireTask(id);
        if (!STATUS_QUARANTINED.equals(task.getStatus()) && !STATUS_NEEDS_ADMIN_REVIEW.equals(task.getStatus())) {
            throw new BusinessException("仅已隔离或待复核状态的任务可以重新触发 Agent 核验");
        }

        KnowledgeCurationInput input = rebuildInputForExistingTask(task, currentUserId);
        KnowledgeStewardRunVO run = new KnowledgeStewardRunVO();
        KnowledgeStewardTask updated = processInput(input, currentUserId, run, true, task);
        return toVO(updated == null ? requireTask(id) : nonNullTask(taskMapper.findById(id), updated));
    }

    @Override
    public KnowledgeStewardTaskVO rollback(Long id) {
        CurrentUserUtil.requireAdmin("Only administrators can rollback Knowledge Steward tasks");
        Long currentUserId = CurrentUserUtil.requireCurrentUserId();
        KnowledgeStewardTask task = requireTask(id);
        if (!STATUS_AUTO_PUBLISHED.equals(task.getStatus()) && !STATUS_APPROVED.equals(task.getStatus())) {
            throw new BusinessException("仅已自动归纳或已采纳发布的知识整理任务支持回滚");
        }
        KnowledgeStewardTask rolledBack = publicationService.rollbackPublishedTask(task, currentUserId);
        return toVO(rolledBack);
    }

    @Override
    public KnowledgeStewardSummaryVO getSummary() {
        CurrentUserUtil.requireAdmin("Only administrators can view Knowledge Steward summary");
        KnowledgeStewardSummaryVO summary = new KnowledgeStewardSummaryVO();
        summary.setTotalTasks(nullToZero(taskMapper.countAllActive()));
        summary.setAutoPublishedCount(nullToZero(taskMapper.countAutoPublished()));
        summary.setApprovedCount(nullToZero(taskMapper.countByStatus(STATUS_APPROVED)));
        summary.setQuarantinedCount(nullToZero(taskMapper.countByStatus(STATUS_QUARANTINED)));
        summary.setPendingReviewCount(nullToZero(taskMapper.countByStatus(STATUS_NEEDS_ADMIN_REVIEW)));
        summary.setSkippedDuplicateCount(nullToZero(taskMapper.countByStatus(STATUS_SKIPPED_DUPLICATE)));
        summary.setRejectedCount(nullToZero(taskMapper.countByStatus(STATUS_REJECTED)));
        summary.setRolledBackCount(nullToZero(taskMapper.countByStatus(STATUS_ROLLED_BACK)));
        BigDecimal avgTrust = taskMapper.averageTrustScore();
        summary.setAvgTrustScore(avgTrust == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : avgTrust);
        summary.setAutoPublishEnabled(properties.isAutoPublishEnabled());
        summary.setExternalVerificationEnabled(properties.isExternalVerificationEnabled());
        summary.setScheduledEnabled(properties.isScheduledEnabled());
        summary.setAutoPublishThreshold(properties.getAutoPublishThreshold());
        return summary;
    }

    @Override
    public PageVO<KnowledgeStewardTaskVO> listTasks(String keyword,
                                                    String status,
                                                    String sourceType,
                                                    String targetDomain,
                                                    Integer page,
                                                    Integer size) {
        CurrentUserUtil.requireAdmin("Only administrators can access Knowledge Steward tasks");
        int safePage = PageRequestUtil.page(page);
        int safeSize = PageRequestUtil.size(size);
        List<KnowledgeStewardTaskVO> items = taskMapper.findPage(
                        PageRequestUtil.optionalText(keyword),
                        PageRequestUtil.optionalText(status),
                        PageRequestUtil.optionalText(sourceType),
                        PageRequestUtil.optionalText(targetDomain),
                        PageRequestUtil.offset(safePage, safeSize),
                        safeSize
                )
                .stream()
                .map(this::toVO)
                .toList();
        long total = taskMapper.countPage(
                PageRequestUtil.optionalText(keyword),
                PageRequestUtil.optionalText(status),
                PageRequestUtil.optionalText(sourceType),
                PageRequestUtil.optionalText(targetDomain)
        );
        return PageVO.of(items, safePage, safeSize, total);
    }

    @Override
    public KnowledgeStewardTaskVO updateTask(Long id, KnowledgeStewardTaskVO updateVO) {
        CurrentUserUtil.requireAdmin("Only administrators can edit Knowledge Steward tasks");
        KnowledgeStewardTask task = requireTask(id);
        if (!STATUS_NEEDS_ADMIN_REVIEW.equals(task.getStatus()) && !STATUS_QUARANTINED.equals(task.getStatus())) {
            throw new BusinessException("Only pending or quarantined steward tasks can be edited");
        }
        task.setProposalTitle(nonBlank(updateVO.getProposalTitle(), task.getProposalTitle()));
        task.setProposalContent(nonBlank(updateVO.getProposalContent(), task.getProposalContent()));
        task.setTargetDomain(nonBlank(updateVO.getTargetDomain(), task.getTargetDomain()));
        task.setTargetArticleId(updateVO.getTargetArticleId());
        task.setTargetArticleTitle(updateVO.getTargetArticleTitle());
        task.setTargetSection(nonBlank(updateVO.getTargetSection(), task.getTargetSection()));
        task.setRecommendedAction(nonBlank(updateVO.getRecommendedAction(), task.getRecommendedAction()));
        task.setWarnings(updateVO.getWarnings());
        taskMapper.updateProposal(task);
        return toVO(taskMapper.findById(id));
    }

    @Override
    public KnowledgeArticleVO approve(Long id) {
        CurrentUserUtil.requireAdmin("Only administrators can approve Knowledge Steward tasks");
        Long currentUserId = CurrentUserUtil.requireCurrentUserId();
        KnowledgeStewardTask task = requireTask(id);
        if (!STATUS_NEEDS_ADMIN_REVIEW.equals(task.getStatus()) && !STATUS_QUARANTINED.equals(task.getStatus())) {
            throw new BusinessException("Only pending or quarantined steward tasks can be approved");
        }
        if ("REJECT_LOW_QUALITY".equals(task.getRecommendedAction())
                || "NEEDS_MANUAL_CLASSIFICATION".equals(task.getRecommendedAction())) {
            throw new BusinessException("This task must be edited or rejected before approval");
        }
        if (isUnsafeProposal(task.getProposalContent())) {
            throw new BusinessException("The proposal still contains raw evidence or review artifacts");
        }

        KnowledgeArticle targetArticle = task.getTargetArticleId() == null
                ? null
                : requireMatchingTargetArticle(task);
        KnowledgeArticle published = publicationService.publishManualApproval(task, targetArticle, currentUserId);
        return KnowledgeArticleVoMapper.toVO(published);
    }

    @Override
    public void reject(Long id) {
        CurrentUserUtil.requireAdmin("Only administrators can reject Knowledge Steward tasks");
        KnowledgeStewardTask task = requireTask(id);
        if (!STATUS_NEEDS_ADMIN_REVIEW.equals(task.getStatus()) && !STATUS_QUARANTINED.equals(task.getStatus())) {
            throw new BusinessException("Only pending or quarantined steward tasks can be rejected");
        }
        taskMapper.markRejected(task.getId(), CurrentUserUtil.requireCurrentUserId());
    }

    @Override
    public void archive(Long id) {
        CurrentUserUtil.requireAdmin("Only administrators can archive Knowledge Steward tasks");
        KnowledgeStewardTask task = requireTask(id);
        if (STATUS_APPROVED.equals(task.getStatus()) || STATUS_AUTO_PUBLISHED.equals(task.getStatus())) {
            throw new BusinessException("Published tasks are part of the knowledge audit trail; rollback before archiving if needed");
        }
        taskMapper.markArchived(task.getId(), CurrentUserUtil.requireCurrentUserId());
    }

    private KnowledgeStewardTask processInput(KnowledgeCurationInput input,
                                              Long actorUserId,
                                              KnowledgeStewardRunVO run,
                                              boolean allowLiveWebSearch,
                                              KnowledgeStewardTask existingTaskToUpdate) {
        if (input == null || input.sourceId() == null || input.content() == null || input.content().isBlank()) {
            run.setSkippedLowQuality(run.getSkippedLowQuality() + 1);
            return null;
        }
        boolean updatingExistingTask = existingTaskToUpdate != null && existingTaskToUpdate.getId() != null;
        if (!updatingExistingTask && taskMapper.countActiveBySource(input.sourceType(), input.sourceId()) > 0) {
            run.setSkippedExistingTasks(run.getSkippedExistingTasks() + 1);
            return null;
        }

        KnowledgeCurationAgent.AgentCurationResult result = curationAgent.evaluateAndPrepare(input, allowLiveWebSearch);
        run.setLlmCallsAllowed(run.getLlmCallsAllowed() + result.llmCallsUsed());

        if (result.decision() == KnowledgeTrustEvaluator.Decision.REJECT_LOW_QUALITY) {
            run.setSkippedLowQuality(run.getSkippedLowQuality() + 1);
            return null;
        }

        KnowledgeStewardTask task = updatingExistingTask ? existingTaskToUpdate : new KnowledgeStewardTask();
        populateTaskFields(task, input, result, actorUserId);

        if (result.decision() == KnowledgeTrustEvaluator.Decision.SKIP_DUPLICATE) {
            task.setStatus(STATUS_SKIPPED_DUPLICATE);
            task.setAutoPublished(false);
            persistTask(task, updatingExistingTask);
            run.setSkippedDuplicateCount(run.getSkippedDuplicateCount() + 1);
            return task;
        }

        if (result.decision() == KnowledgeTrustEvaluator.Decision.AUTO_PUBLISH) {
            publicationService.publishAutonomousResult(task, updatingExistingTask, input, result, actorUserId);
            run.setCreatedTasks(run.getCreatedTasks() + 1);
            run.setAutoPublishedCount(run.getAutoPublishedCount() + 1);
            return task;
        }

        // 未通过可信度门禁或检测到冲突：安全隔离，绝不污染知识库
        task.setStatus(STATUS_QUARANTINED);
        task.setAutoPublished(false);
        persistTask(task, updatingExistingTask);
        run.setCreatedTasks(run.getCreatedTasks() + 1);
        run.setQuarantinedCount(run.getQuarantinedCount() + 1);
        return task;
    }

    private void persistTask(KnowledgeStewardTask task, boolean updatingExistingTask) {
        if (updatingExistingTask && task.getId() != null) {
            taskMapper.updateAgentEvaluation(task);
        } else {
            taskMapper.insert(task);
        }
    }

    private void populateTaskFields(KnowledgeStewardTask task,
                                    KnowledgeCurationInput input,
                                    KnowledgeCurationAgent.AgentCurationResult result,
                                    Long actorUserId) {
        task.setSourceType(input.sourceType());
        task.setSourceId(input.sourceId());
        task.setSourceOrigin(input.sourceOrigin());
        task.setSourceTitle(TextUtil.limit(input.title(), 300));
        task.setSourceQuestion(input.question());
        task.setSourceExcerpt(TextUtil.limit(input.content(), 1200));
        task.setRecommendedAction(result.recommendedAction());
        task.setTargetDomain(result.targetDomain());
        task.setTargetArticleId(result.targetArticle() == null ? null : result.targetArticle().getId());
        task.setTargetArticleTitle(result.targetArticle() == null ? null : result.targetArticle().getTitle());
        task.setTargetSection(result.targetSection());
        task.setDomainConfidence(result.domainConfidence());
        task.setCoverageConfidence(result.coverageConfidence());
        task.setSourceQuality(result.sourceQuality());
        task.setDuplicateRisk(result.duplicateRisk());
        task.setTrustScore(result.trustScore());
        task.setTrustGrade(result.trustGrade());
        task.setVerificationStatus(result.verificationStatus());
        task.setAgentTraceJson(agentTraceCodec.encode(result.traceSteps()));
        task.setEvidenceUrls(result.evidenceUrls() == null || result.evidenceUrls().isEmpty()
                ? null
                : String.join("\n", result.evidenceUrls()));
        task.setConflictSummary(result.conflictSummary());
        task.setProposalTitle(TextUtil.limit(result.proposalTitle(), 300));
        task.setProposalContent(result.proposalContent());
        task.setReasoning(result.reasoning());
        task.setWarnings(result.warnings());
        if (task.getCreatedBy() == null) {
            task.setCreatedBy(actorUserId);
        }
        if (task.getCreatedNewArticle() == null) {
            task.setCreatedNewArticle(false);
        }
    }

    private boolean isEligibleForAutonomousCuration(AiQuestionLog questionLog, AiAnswerVO answer) {
        String sourceType = answer != null && answer.getSourceType() != null
                ? answer.getSourceType()
                : (questionLog == null ? null : questionLog.getSourceType());
        String answerEngine = answer != null && answer.getAnswerEngine() != null
                ? answer.getAnswerEngine()
                : (questionLog == null ? null : questionLog.getAnswerEngine());
        String content = answer != null && answer.getAnswer() != null
                ? answer.getAnswer()
                : (questionLog == null ? null : questionLog.getAnswer());

        if (sourceType == null || "NONE".equalsIgnoreCase(sourceType) || content == null || content.isBlank()) {
            return false;
        }
        if ("WEB".equalsIgnoreCase(sourceType) || "LLM".equalsIgnoreCase(sourceType)) {
            return true;
        }
        // 对于上传文档经 LLM 综合生成的新运维结论，同样允许进入 Agent 整理评估（纯内部已有文章复述跳过，避免自循环）
        return "DOCUMENT".equalsIgnoreCase(sourceType) && "LLM".equalsIgnoreCase(answerEngine);
    }

    private KnowledgeCurationInput buildRealtimeAnswerInput(AiQuestionLog questionLog, AiAnswerVO answer, Long userId) {
        if (questionLog != null && questionLog.getId() != null) {
            return buildInputFromQuestionLog(questionLog, answer, userId);
        }
        // 兼容未持久化 QuestionLog 主键（例如部分旧单元测试或直接调用 queueAnswerCandidate）的场景
        if (answer != null && answer.getSourceWebEvidenceId() != null) {
            WebEvidence evidence = webEvidenceMapper.findById(answer.getSourceWebEvidenceId());
            if (evidence != null) {
                return buildInputFromWebEvidenceWithAnswer(evidence, answer, userId);
            }
        }
        return null;
    }

    private KnowledgeCurationInput buildInputFromQuestionLog(AiQuestionLog questionLog, AiAnswerVO answer, Long actorUserId) {
        WebEvidence linkedEvidence = null;
        Long webEvidenceId = answer == null ? null : answer.getSourceWebEvidenceId();
        if (webEvidenceId != null) {
            linkedEvidence = webEvidenceMapper.findById(webEvidenceId);
        }
        List<String> urls = new ArrayList<>();
        boolean officialSource = false;
        BigDecimal credibility = null;
        String referenceExcerpt = null;

        if (answer != null && answer.getSources() != null) {
            for (AiAnswerSourceVO src : answer.getSources()) {
                if (src.getSourceUrl() != null && !src.getSourceUrl().isBlank()) {
                    urls.add(src.getSourceUrl().trim());
                }
                if (src.getSourceScore() != null && credibility == null) {
                    credibility = BigDecimal.valueOf(src.getSourceScore()).setScale(2, RoundingMode.HALF_UP);
                }
                if (referenceExcerpt == null && src.getPreviewContent() != null && !src.getPreviewContent().isBlank()) {
                    referenceExcerpt = TextUtil.limit(src.getPreviewContent(), 1600);
                }
            }
        }
        if (answer != null && answer.getSourceUrl() != null && !answer.getSourceUrl().isBlank()) {
            urls.add(answer.getSourceUrl().trim());
        }

        if (linkedEvidence != null) {
            List<WebEvidenceSource> evidenceSources = safeLoadEvidenceSources(linkedEvidence.getId());
            for (WebEvidenceSource src : evidenceSources) {
                if (src.getUrl() != null && !src.getUrl().isBlank()) {
                    urls.add(src.getUrl().trim());
                }
                if (Boolean.TRUE.equals(src.getOfficialSource())) {
                    officialSource = true;
                }
            }
            if (linkedEvidence.getUrl() != null && !linkedEvidence.getUrl().isBlank()) {
                urls.add(linkedEvidence.getUrl().trim());
            }
            if (linkedEvidence.getCredibilityScore() != null) {
                credibility = linkedEvidence.getCredibilityScore();
            }
            if (referenceExcerpt == null) {
                referenceExcerpt = linkedEvidence.getExtractedContent();
            }
        }

        String sourceOrigin = resolveOriginFromLog(questionLog, linkedEvidence);
        String content = (answer != null && answer.getAnswer() != null && !answer.getAnswer().isBlank())
                ? answer.getAnswer()
                : questionLog.getAnswer();
        String category = KnowledgeCategoryResolver.infer(
                linkedEvidence == null ? null : linkedEvidence.getCategory(),
                safeText(questionLog.getQuestion(), "") + " " + safeText(content, "")
        );

        return new KnowledgeCurationInput(
                SOURCE_AI_ANSWER_LOG,
                questionLog.getId(),
                sourceOrigin,
                questionLog.getSourceTitle(),
                questionLog.getQuestion(),
                content,
                category,
                answer == null ? (linkedEvidence == null ? null : linkedEvidence.getDomain()) : answer.getSourceDomain(),
                questionLog.getAnswerMode(),
                questionLog.getAnswerEngine(),
                questionLog.getFeedback(),
                credibility,
                officialSource,
                new ArrayList<>(new LinkedHashSet<>(urls)),
                referenceExcerpt,
                linkedEvidence == null ? null : linkedEvidence.getId(),
                null,
                questionLog.getId(),
                actorUserId == null ? questionLog.getUserId() : actorUserId
        );
    }

    private KnowledgeCurationInput buildInputFromWebEvidence(WebEvidence evidence, Long actorUserId) {
        return buildInputFromWebEvidenceWithAnswer(evidence, null, actorUserId);
    }

    private KnowledgeCurationInput buildInputFromWebEvidenceWithAnswer(WebEvidence evidence, AiAnswerVO answer, Long actorUserId) {
        List<WebEvidenceSource> sources = safeLoadEvidenceSources(evidence.getId());
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        boolean official = false;
        for (WebEvidenceSource src : sources) {
            if (src.getUrl() != null && !src.getUrl().isBlank()) {
                urls.add(src.getUrl().trim());
            }
            if (Boolean.TRUE.equals(src.getOfficialSource())) {
                official = true;
            }
        }
        if (evidence.getUrl() != null && !evidence.getUrl().isBlank()) {
            urls.add(evidence.getUrl().trim());
        }
        String content = (answer != null && answer.getAnswer() != null && !answer.getAnswer().isBlank())
                ? answer.getAnswer()
                : (evidence.getSuggestedArticleContent() == null || evidence.getSuggestedArticleContent().isBlank()
                ? evidence.getExtractedContent()
                : evidence.getSuggestedArticleContent());

        return new KnowledgeCurationInput(
                SOURCE_WEB_EVIDENCE,
                evidence.getId(),
                evidence.getEvidenceOrigin(),
                evidence.getSuggestedArticleTitle() == null ? evidence.getTitle() : evidence.getSuggestedArticleTitle(),
                evidence.getQuestion(),
                content,
                evidence.getCategory(),
                evidence.getDomain(),
                answer == null ? ("LLM_GENERATED".equalsIgnoreCase(evidence.getEvidenceOrigin()) ? "AI_ONLY" : "WEB_SEARCH") : answer.getAnswerMode(),
                answer == null ? ("LLM_GENERATED".equalsIgnoreCase(evidence.getEvidenceOrigin()) ? "LLM" : "DETERMINISTIC") : answer.getAnswerEngine(),
                null,
                evidence.getCredibilityScore(),
                official,
                new ArrayList<>(urls),
                evidence.getExtractedContent(),
                evidence.getId(),
                null,
                null,
                actorUserId == null ? evidence.getCreatedBy() : actorUserId
        );
    }

    private KnowledgeCurationInput buildInputFromDocumentCandidate(DocumentKnowledgeCandidate candidate, Long actorUserId) {
        return new KnowledgeCurationInput(
                SOURCE_DOCUMENT_CANDIDATE,
                candidate.getId(),
                "DOCUMENT",
                candidate.getTitle(),
                null,
                candidate.getContent(),
                candidate.getCategory(),
                null,
                "INTERNAL_RAG",
                "DOCUMENT",
                null,
                candidate.getImportanceScore(),
                false,
                List.of(),
                candidate.getContent(),
                null,
                candidate.getId(),
                null,
                actorUserId == null ? candidate.getCreatedBy() : actorUserId
        );
    }

    private KnowledgeCurationInput rebuildInputForExistingTask(KnowledgeStewardTask task, Long actorUserId) {
        if (SOURCE_AI_ANSWER_LOG.equalsIgnoreCase(task.getSourceType()) && task.getSourceId() != null) {
            AiQuestionLog logRecord = aiQuestionLogMapper.findById(task.getSourceId());
            if (logRecord != null) {
                return buildInputFromQuestionLog(logRecord, null, actorUserId);
            }
        }
        if (SOURCE_WEB_EVIDENCE.equalsIgnoreCase(task.getSourceType()) && task.getSourceId() != null) {
            WebEvidence evidence = webEvidenceMapper.findById(task.getSourceId());
            if (evidence != null) {
                return buildInputFromWebEvidence(evidence, actorUserId);
            }
        }
        if (SOURCE_DOCUMENT_CANDIDATE.equalsIgnoreCase(task.getSourceType()) && task.getSourceId() != null) {
            DocumentKnowledgeCandidate candidate = documentCandidateMapper.findById(task.getSourceId());
            if (candidate != null) {
                return buildInputFromDocumentCandidate(candidate, actorUserId);
            }
        }
        return new KnowledgeCurationInput(
                task.getSourceType(),
                task.getSourceId(),
                task.getSourceOrigin(),
                task.getSourceTitle(),
                task.getSourceQuestion(),
                nonBlank(task.getSourceExcerpt(), task.getProposalContent()),
                task.getTargetDomain(),
                null,
                "AI_ONLY",
                "LLM",
                null,
                task.getSourceQuality(),
                false,
                parseUrlList(task.getEvidenceUrls()),
                task.getSourceExcerpt(),
                SOURCE_WEB_EVIDENCE.equalsIgnoreCase(task.getSourceType()) ? task.getSourceId() : null,
                SOURCE_DOCUMENT_CANDIDATE.equalsIgnoreCase(task.getSourceType()) ? task.getSourceId() : null,
                SOURCE_AI_ANSWER_LOG.equalsIgnoreCase(task.getSourceType()) ? task.getSourceId() : null,
                actorUserId
        );
    }

    private List<WebEvidenceSource> safeLoadEvidenceSources(Long evidenceId) {
        if (evidenceId == null || webEvidenceSourceMapper == null) {
            return List.of();
        }
        try {
            List<WebEvidenceSource> list = webEvidenceSourceMapper.findByEvidenceId(evidenceId);
            return list == null ? List.of() : list;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private String resolveOriginFromLog(AiQuestionLog questionLog, WebEvidence linkedEvidence) {
        if (linkedEvidence != null && linkedEvidence.getEvidenceOrigin() != null) {
            return linkedEvidence.getEvidenceOrigin();
        }
        if ("WEB".equalsIgnoreCase(questionLog.getSourceType())) {
            return "WEB_SEARCH";
        }
        if ("LLM".equalsIgnoreCase(questionLog.getSourceType())) {
            return "LLM_GENERATED";
        }
        return questionLog.getSourceType();
    }

    private boolean isUnsafeProposal(String content) {
        String normalized = TextUtil.safeLower(content);
        return TextUtil.containsAny(normalized,
                "knowledge candidate", "reviewed model answer", "reviewed web answer",
                "original question", "observed answer", "review checklist",
                "advertisement", "sponsored", "course curriculum", "javascript", "window.", "document.");
    }

    private KnowledgeStewardTask requireTask(Long id) {
        KnowledgeStewardTask task = taskMapper.findById(id);
        if (task == null) {
            throw new BusinessException("Knowledge Steward task not found");
        }
        return task;
    }

    private KnowledgeArticle requireMatchingTargetArticle(KnowledgeStewardTask task) {
        KnowledgeArticle article = knowledgeArticleMapper.findById(task.getTargetArticleId());
        if (article == null || !"PUBLISHED".equals(article.getStatus())) {
            throw new BusinessException("The selected Knowledge Pack is no longer available");
        }
        if (!sameDomain(article.getCategory(), task.getTargetDomain())) {
            throw new BusinessException("The target Knowledge Pack domain must match the proposal domain");
        }
        return article;
    }

    private boolean sameDomain(String left, String right) {
        return left != null && right != null
                && left.trim().equalsIgnoreCase(right.trim());
    }

    private String nonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String safeText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private long nullToZero(Long value) {
        return value == null ? 0L : value;
    }

    private String appendWarning(String existing, String addition) {
        if (existing == null || existing.isBlank()) {
            return addition;
        }
        return existing.trim() + " " + addition;
    }

    private KnowledgeStewardTask nonNullTask(KnowledgeStewardTask preferred, KnowledgeStewardTask fallback) {
        return preferred == null ? fallback : preferred;
    }

    private List<String> parseUrlList(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split("\\R+"))
                .map(String::trim)
                .filter(url -> !url.isBlank())
                .distinct()
                .toList();
    }

    private KnowledgeStewardTaskVO toVO(KnowledgeStewardTask task) {
        KnowledgeStewardTaskVO vo = new KnowledgeStewardTaskVO();
        vo.setId(task.getId());
        vo.setSourceType(task.getSourceType());
        vo.setSourceId(task.getSourceId());
        vo.setSourceOrigin(task.getSourceOrigin());
        vo.setSourceTitle(task.getSourceTitle());
        vo.setSourceQuestion(task.getSourceQuestion());
        vo.setSourceExcerpt(task.getSourceExcerpt());
        vo.setRecommendedAction(task.getRecommendedAction());
        vo.setTargetDomain(task.getTargetDomain());
        vo.setTargetArticleId(task.getTargetArticleId());
        vo.setTargetArticleTitle(task.getTargetArticleTitle());
        vo.setTargetSection(task.getTargetSection());
        vo.setDomainConfidence(task.getDomainConfidence());
        vo.setCoverageConfidence(task.getCoverageConfidence());
        vo.setSourceQuality(task.getSourceQuality());
        vo.setDuplicateRisk(task.getDuplicateRisk());
        vo.setTrustScore(task.getTrustScore());
        vo.setTrustGrade(task.getTrustGrade());
        vo.setVerificationStatus(task.getVerificationStatus());
        vo.setAutoPublished(Boolean.TRUE.equals(task.getAutoPublished()));
        vo.setProposalTitle(task.getProposalTitle());
        vo.setProposalContent(task.getProposalContent());
        vo.setReasoning(task.getReasoning());
        vo.setWarnings(task.getWarnings());
        vo.setConflictSummary(task.getConflictSummary());
        vo.setEvidenceUrls(parseUrlList(task.getEvidenceUrls()));
        vo.setAgentTrace(agentTraceCodec.decode(task.getAgentTraceJson()));
        vo.setBeforeTitle(task.getBeforeTitle());
        vo.setBeforeContent(task.getBeforeContent());
        vo.setAfterContent(task.getAfterContent());
        vo.setCreatedNewArticle(Boolean.TRUE.equals(task.getCreatedNewArticle()));
        vo.setStatus(task.getStatus());
        vo.setCreatedBy(task.getCreatedBy());
        vo.setReviewedBy(task.getReviewedBy());
        vo.setConvertedArticleId(task.getConvertedArticleId());
        vo.setRolledBackBy(task.getRolledBackBy());
        vo.setRolledBackTime(task.getRolledBackTime());
        vo.setCreatedTime(task.getCreatedTime());
        vo.setReviewedTime(task.getReviewedTime());
        return vo;
    }
}
