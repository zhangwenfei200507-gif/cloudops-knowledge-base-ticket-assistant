package com.zwf.aisupport.service.agent;

import com.zwf.aisupport.common.util.TextUtil;
import com.zwf.aisupport.entity.KnowledgeArticle;
import com.zwf.aisupport.entity.KnowledgeArticleChunk;
import com.zwf.aisupport.mapper.KnowledgeArticleChunkMapper;
import com.zwf.aisupport.mapper.KnowledgeArticleMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Agent 工具 1：检索内部已发布的 Knowledge Pack 与语义 Chunks，
 * 在严格同域约束下定位最佳融合目标文章与最相关章节。
 */
@Component
public class InternalKnowledgeLookupTool {
    public static final String TOOL_NAME = "internal_knowledge_lookup";

    private final KnowledgeArticleMapper knowledgeArticleMapper;
    private final KnowledgeArticleChunkMapper knowledgeArticleChunkMapper;

    public InternalKnowledgeLookupTool(KnowledgeArticleMapper knowledgeArticleMapper,
                                       KnowledgeArticleChunkMapper knowledgeArticleChunkMapper) {
        this.knowledgeArticleMapper = knowledgeArticleMapper;
        this.knowledgeArticleChunkMapper = knowledgeArticleChunkMapper;
    }

    public LookupResult lookup(String targetDomain, String incomingText) {
        List<KnowledgeArticle> published = knowledgeArticleMapper.findPublishedArticles();
        if (published == null || published.isEmpty() || targetDomain == null || "General".equalsIgnoreCase(targetDomain)) {
            return LookupResult.empty();
        }

        Set<String> queryTerms = TextUtil.extractBilingualTerms(incomingText, 28);
        List<KnowledgeArticle> sameDomainArticles = published.stream()
                .filter(article -> sameDomain(article.getCategory(), targetDomain))
                .toList();
        if (sameDomainArticles.isEmpty()) {
            return LookupResult.empty();
        }

        ArticleCandidate best = sameDomainArticles.stream()
                .map(article -> scoreArticle(article, queryTerms))
                .max(Comparator.comparingDouble(ArticleCandidate::matchScore))
                .orElse(null);

        if (best == null) {
            return LookupResult.empty();
        }

        // 同领域已有唯一官方 Knowledge Pack 时优先复用该 Pack，防止按 rule.md 产生碎片化重复文章。
        if (best.matchScore() < 1.5 && sameDomainArticles.size() > 1) {
            return LookupResult.empty();
        }

        List<KnowledgeArticleChunk> matchedChunks = findRelevantChunks(best.article().getId(), queryTerms);
        String matchedSection = matchedChunks.isEmpty()
                ? suggestSectionByText(incomingText)
                : matchedChunks.get(0).getSectionTitle();

        BigDecimal alignment = BigDecimal.valueOf(Math.min(0.95, 0.55 + Math.min(0.40, best.overlapRatio() * 0.8)))
                .setScale(2, RoundingMode.HALF_UP);

        return new LookupResult(
                best.article(),
                matchedSection,
                matchedChunks,
                alignment,
                sameDomainArticles.size()
        );
    }

    private ArticleCandidate scoreArticle(KnowledgeArticle article, Set<String> queryTerms) {
        String articleText = TextUtil.normalizeSearchText(
                (article.getTitle() == null ? "" : article.getTitle()) + " "
                        + (article.getContent() == null ? "" : article.getContent())
        );
        if (queryTerms.isEmpty()) {
            return new ArticleCandidate(article, 1.0, 0.0);
        }
        int matched = 0;
        double weightedScore = 0.0;
        String titleLower = TextUtil.safeLower(article.getTitle());
        for (String term : queryTerms) {
            if (articleText.contains(term)) {
                matched++;
                weightedScore += titleLower.contains(term) ? 2.0 : 1.0;
            }
        }
        double overlapRatio = (double) matched / queryTerms.size();
        return new ArticleCandidate(article, weightedScore, overlapRatio);
    }

    private List<KnowledgeArticleChunk> findRelevantChunks(Long articleId, Set<String> queryTerms) {
        if (articleId == null) {
            return List.of();
        }
        List<KnowledgeArticleChunk> chunks = knowledgeArticleChunkMapper.findActiveByArticleId(articleId);
        if (chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        return chunks.stream()
                .sorted(Comparator.comparingInt((KnowledgeArticleChunk chunk) -> scoreChunk(chunk, queryTerms)).reversed())
                .limit(3)
                .toList();
    }

    private int scoreChunk(KnowledgeArticleChunk chunk, Set<String> queryTerms) {
        String text = TextUtil.normalizeSearchText(
                (chunk.getSectionTitle() == null ? "" : chunk.getSectionTitle()) + " "
                        + (chunk.getConceptTags() == null ? "" : chunk.getConceptTags()) + " "
                        + (chunk.getContent() == null ? "" : chunk.getContent())
        );
        int score = 0;
        for (String term : queryTerms) {
            if (text.contains(term)) {
                score++;
            }
        }
        return score;
    }

    private String suggestSectionByText(String text) {
        String normalized = TextUtil.safeLower(text);
        if (TextUtil.containsAny(normalized, "error", "failure", "timeout", "diagnose", "troubleshoot", "check", "错误", "报错", "失败", "超时", "排查", "故障")) {
            return "Troubleshooting";
        }
        if (TextUtil.containsAny(normalized, "configure", "setting", "yaml", "property", "environment", "配置", "参数", "环境变量")) {
            return "Configuration";
        }
        if (TextUtil.containsAny(normalized, "workflow", "step", "pipeline", "process", "流程", "步骤")) {
            return "Workflow";
        }
        if (TextUtil.containsAny(normalized, "should", "avoid", "recommend", "best practice", "建议", "避免", "最佳实践")) {
            return "Best Practices";
        }
        return "Core Concepts";
    }

    private boolean sameDomain(String left, String right) {
        return left != null && right != null
                && left.trim().toLowerCase(Locale.ROOT).equals(right.trim().toLowerCase(Locale.ROOT));
    }

    private record ArticleCandidate(KnowledgeArticle article, double matchScore, double overlapRatio) {
    }

    public record LookupResult(
            KnowledgeArticle targetArticle,
            String suggestedSection,
            List<KnowledgeArticleChunk> relevantChunks,
            BigDecimal alignmentConfidence,
            int sameDomainPackCount
    ) {
        public static LookupResult empty() {
            return new LookupResult(null, "Core Concepts", List.of(), new BigDecimal("0.60"), 0);
        }

        public boolean hasTarget() {
            return targetArticle != null;
        }
    }
}
