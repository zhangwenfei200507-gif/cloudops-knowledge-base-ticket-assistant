package com.zwf.aisupport.service.agent;

import com.zwf.aisupport.common.exception.BusinessException;
import com.zwf.aisupport.entity.KnowledgeArticle;
import com.zwf.aisupport.entity.KnowledgeStewardTask;
import com.zwf.aisupport.mapper.DocumentKnowledgeCandidateMapper;
import com.zwf.aisupport.mapper.KnowledgeArticleMapper;
import com.zwf.aisupport.mapper.KnowledgeStewardTaskMapper;
import com.zwf.aisupport.mapper.WebEvidenceMapper;
import com.zwf.aisupport.service.impl.KnowledgeArticleChunkManager;
import com.zwf.aisupport.service.impl.KnowledgePackReorganizer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 知识库原子发布与回滚执行器。
 * 仅在 Agent 完成耗时的外部检索、可信度评估与大模型重构之后调用，
 * 在领域级分段并发锁与短事务保护下执行文章写入、语义分块重建、源记录状态回写与快照留存，
 * 避免长事务与并发丢失更新。
 */
@Component
public class KnowledgeCurationPublicationService {
    private final ConcurrentHashMap<String, ReentrantLock> domainLocks = new ConcurrentHashMap<>();

    private final KnowledgeArticleMapper knowledgeArticleMapper;
    private final KnowledgeStewardTaskMapper taskMapper;
    private final WebEvidenceMapper webEvidenceMapper;
    private final DocumentKnowledgeCandidateMapper documentCandidateMapper;
    private final KnowledgePackReorganizer knowledgePackReorganizer;
    private final KnowledgeArticleChunkManager articleChunkManager;

    public KnowledgeCurationPublicationService(KnowledgeArticleMapper knowledgeArticleMapper,
                                               KnowledgeStewardTaskMapper taskMapper,
                                               WebEvidenceMapper webEvidenceMapper,
                                               DocumentKnowledgeCandidateMapper documentCandidateMapper,
                                               KnowledgePackReorganizer knowledgePackReorganizer,
                                               KnowledgeArticleChunkManager articleChunkManager) {
        this.knowledgeArticleMapper = knowledgeArticleMapper;
        this.taskMapper = taskMapper;
        this.webEvidenceMapper = webEvidenceMapper;
        this.documentCandidateMapper = documentCandidateMapper;
        this.knowledgePackReorganizer = knowledgePackReorganizer;
        this.articleChunkManager = articleChunkManager;
    }

    /**
     * 免人工审核自动将 Agent 核验通过的知识归纳写入 Knowledge Pack，并记录完整前后快照。
     */
    @Transactional
    public KnowledgeArticle publishAutonomousResult(KnowledgeStewardTask task,
                                                    boolean updateExistingTask,
                                                    KnowledgeCurationInput input,
                                                    KnowledgeCurationAgent.AgentCurationResult result,
                                                    Long actorUserId) {
        ReentrantLock lock = lockForDomain(result.targetDomain());
        lock.lock();
        try {
            Long targetArticleId = result.targetArticle() == null ? null : result.targetArticle().getId();
            KnowledgeArticle latestTarget = targetArticleId == null ? null : knowledgeArticleMapper.findById(targetArticleId);
            boolean updatingExisting = latestTarget != null && "PUBLISHED".equals(latestTarget.getStatus());

            String beforeTitle = updatingExisting ? latestTarget.getTitle() : null;
            String beforeContent = updatingExisting ? latestTarget.getContent() : null;
            String contentToApply = result.refactoredArticleContent();

            // 并发更新防护：若在 Agent 推理期间目标文章被其它并发任务修改，则基于最新内容重新安全合并，防止丢失更新。
            if (updatingExisting
                    && result.targetArticle() != null
                    && !Objects.equals(result.targetArticle().getContent(), latestTarget.getContent())) {
                contentToApply = knowledgePackReorganizer.previewReorganizedContent(
                        latestTarget,
                        result.proposalTitle(),
                        result.targetDomain(),
                        result.proposalContent(),
                        "Autonomous Agent concurrent-safe merge"
                );
            }

            KnowledgeArticle published = knowledgePackReorganizer.applyCuratedKnowledgePack(
                    updatingExisting ? latestTarget.getId() : null,
                    result.proposalTitle(),
                    result.targetDomain(),
                    contentToApply,
                    actorUserId
            );
            articleChunkManager.rebuildArticleChunks(published);

            task.setStatus("AUTO_PUBLISHED");
            task.setAutoPublished(true);
            task.setConvertedArticleId(published.getId());
            task.setTargetArticleId(published.getId());
            task.setTargetArticleTitle(published.getTitle());
            task.setBeforeTitle(beforeTitle);
            task.setBeforeContent(beforeContent);
            task.setAfterContent(published.getContent());
            task.setCreatedNewArticle(!updatingExisting);
            task.setReviewedBy(actorUserId);
            task.setReviewedTime(LocalDateTime.now());

            if (updateExistingTask && task.getId() != null) {
                taskMapper.updateAgentEvaluation(task);
            } else {
                taskMapper.insert(task);
            }

            syncRelatedSourceRecords(input, actorUserId, published.getId());
            return published;
        } finally {
            lock.unlock();
        }
    }

    /**
     * 管理员手动采纳（用于对 QUARANTINED / NEEDS_ADMIN_REVIEW 任务的兜底操作），同样留存完整快照支持回滚。
     */
    @Transactional
    public KnowledgeArticle publishManualApproval(KnowledgeStewardTask task,
                                                  KnowledgeArticle targetArticle,
                                                  Long adminUserId) {
        ReentrantLock lock = lockForDomain(task.getTargetDomain());
        lock.lock();
        try {
            KnowledgeArticle latestTarget = targetArticle == null ? null : knowledgeArticleMapper.findById(targetArticle.getId());
            boolean updatingExisting = latestTarget != null && "PUBLISHED".equals(latestTarget.getStatus());

            String beforeTitle = updatingExisting ? latestTarget.getTitle() : null;
            String beforeContent = updatingExisting ? latestTarget.getContent() : null;

            KnowledgeArticle published = !updatingExisting
                    ? knowledgePackReorganizer.reorganizeOrCreate(
                    task.getProposalTitle(),
                    task.getTargetDomain(),
                    task.getProposalContent(),
                    adminUserId,
                    "Knowledge Steward approved " + task.getSourceType())
                    : knowledgePackReorganizer.reorganizeExistingById(
                    latestTarget.getId(),
                    task.getProposalTitle(),
                    task.getTargetDomain(),
                    task.getProposalContent(),
                    "Knowledge Steward approved " + task.getSourceType());

            articleChunkManager.rebuildArticleChunks(published);
            taskMapper.markApprovedWithSnapshot(
                    task.getId(),
                    adminUserId,
                    published.getId(),
                    beforeTitle,
                    beforeContent,
                    published.getContent(),
                    !updatingExisting
            );
            syncTaskSourceAfterPublish(task, adminUserId, published.getId());
            return published;
        } finally {
            lock.unlock();
        }
    }

    /**
     * 一键回滚已自动归纳或人工采纳的知识库变更。
     */
    @Transactional
    public KnowledgeStewardTask rollbackPublishedTask(KnowledgeStewardTask task, Long adminUserId) {
        ReentrantLock lock = lockForDomain(task.getTargetDomain());
        lock.lock();
        try {
            if (task.getConvertedArticleId() == null) {
                throw new BusinessException("该整理任务未关联已落库的知识文章，无法回滚");
            }
            KnowledgeArticle article = knowledgeArticleMapper.findById(task.getConvertedArticleId());
            if (article == null) {
                throw new BusinessException("目标知识文章不存在，无法回滚");
            }

            if (Boolean.TRUE.equals(task.getCreatedNewArticle()) || task.getBeforeContent() == null || task.getBeforeContent().isBlank()) {
                // 若是本次自动新建的 Knowledge Pack，则归档文章并归档其全部检索 Chunk
                knowledgeArticleMapper.archive(article.getId());
                articleChunkManager.archiveArticleChunks(article.getId());
            } else {
                // 若是更新已有 Knowledge Pack，则精确还原修改前快照并立即重建 Semantic Chunks
                KnowledgeArticle restored = knowledgePackReorganizer.restoreArticleSnapshot(
                        article.getId(),
                        task.getBeforeTitle(),
                        task.getBeforeContent()
                );
                articleChunkManager.rebuildArticleChunks(restored);
            }

            taskMapper.markRolledBack(task.getId(), adminUserId);
            KnowledgeStewardTask updated = taskMapper.findById(task.getId());
            return updated == null ? task : updated;
        } finally {
            lock.unlock();
        }
    }

    private void syncRelatedSourceRecords(KnowledgeCurationInput input, Long actorUserId, Long articleId) {
        if (input == null || articleId == null) {
            return;
        }
        if (input.relatedWebEvidenceId() != null) {
            try {
                webEvidenceMapper.markConverted(input.relatedWebEvidenceId(), actorUserId, articleId);
            } catch (Exception ignored) {
                // 保持幂等：若关联记录已被处理或不存在，不影响主入库事务
            }
        }
        if (input.relatedDocumentCandidateId() != null) {
            try {
                documentCandidateMapper.markConverted(input.relatedDocumentCandidateId(), actorUserId, articleId);
            } catch (Exception ignored) {
            }
        }
    }

    private void syncTaskSourceAfterPublish(KnowledgeStewardTask task, Long actorUserId, Long articleId) {
        if ("WEB_EVIDENCE".equalsIgnoreCase(task.getSourceType()) && task.getSourceId() != null) {
            try {
                webEvidenceMapper.markConverted(task.getSourceId(), actorUserId, articleId);
            } catch (Exception ignored) {
            }
        } else if ("DOCUMENT_CANDIDATE".equalsIgnoreCase(task.getSourceType()) && task.getSourceId() != null) {
            try {
                documentCandidateMapper.markConverted(task.getSourceId(), actorUserId, articleId);
            } catch (Exception ignored) {
            }
        }
    }

    private ReentrantLock lockForDomain(String domain) {
        String key = (domain == null || domain.isBlank() ? "general" : domain.trim().toLowerCase(Locale.ROOT));
        return domainLocks.computeIfAbsent(key, ignored -> new ReentrantLock());
    }
}
