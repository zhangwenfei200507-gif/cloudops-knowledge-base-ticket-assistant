package com.zwf.aisupport.service.agent;

import com.zwf.aisupport.common.util.TextUtil;
import com.zwf.aisupport.config.KnowledgeCurationAgentProperties;
import com.zwf.aisupport.entity.KnowledgeArticle;
import com.zwf.aisupport.service.impl.KnowledgePackReorganizer;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 独立质检反思器（Critic）：在免人工审核自动写入知识库前，对重构后的完整文章执行严格质检。
 * 重点防护：
 * 1. 过程噪声与模板残留（Knowledge Candidate、Original question、Verification Status、广告等）；
 * 2. 未经核验的编造 URL（防止幻觉链接混入官方文档）；
 * 3. 原文章核心知识点保留率校验（防止 LLM 重构时误删已有权威运维排查经验）。
 */
@Component
public class KnowledgeRefactoringCritic {
    public static final String TOOL_NAME = "knowledge_self_check_critic";

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s)\\]>\"']+", Pattern.CASE_INSENSITIVE);
    private static final List<String> FORBIDDEN_ARTIFACTS = List.of(
            "knowledge candidate",
            "reviewed model answer",
            "reviewed web answer",
            "original question",
            "observed answer",
            "review checklist",
            "unverified general-model guidance",
            "verification status",
            "advertisement",
            "sponsored",
            "course curriculum",
            "enroll now",
            "window.",
            "document.",
            "__next"
    );

    private final KnowledgePackReorganizer reorganizer;
    private final KnowledgeCurationAgentProperties properties;

    public KnowledgeRefactoringCritic(KnowledgePackReorganizer reorganizer,
                                      KnowledgeCurationAgentProperties properties) {
        this.reorganizer = reorganizer;
        this.properties = properties;
    }

    public CriticReport inspect(String refactoredArticle,
                                KnowledgeArticle existingArticle,
                                String targetDomain,
                                Collection<String> allowedUrls) {
        List<String> issues = new ArrayList<>();
        if (refactoredArticle == null || refactoredArticle.isBlank()) {
            return new CriticReport(false, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), List.of("重构后的文章内容为空。"));
        }

        String normalized = TextUtil.safeLower(refactoredArticle);
        if (refactoredArticle.trim().length() < 60) {
            issues.add("重构后的文章内容过短，信息密度不足。");
        }
        if (!refactoredArticle.contains("## ")) {
            issues.add("缺少规范的 Markdown 二级章节结构（## Section）。");
        }
        for (String artifact : FORBIDDEN_ARTIFACTS) {
            if (normalized.contains(artifact)) {
                issues.add("包含未清理的过程标签或噪声内容: " + artifact);
            }
        }

        // URL 严格核验：文章内出现的外部链接必须是原有文章已有链接或本次核验通过的权威链接
        Set<String> permittedUrls = collectPermittedUrls(existingArticle, allowedUrls);
        Matcher matcher = URL_PATTERN.matcher(refactoredArticle);
        while (matcher.find()) {
            String foundUrl = normalizeUrl(matcher.group());
            if (!permittedUrls.contains(foundUrl)) {
                issues.add("检测到未在已验证证据中出现的外部链接: " + foundUrl);
                break;
            }
        }

        // 防误删校验：更新已有 Knowledge Pack 时，必须保留原有核心技术词元/知识点比例 >= 阈值
        BigDecimal retentionRatio = BigDecimal.ONE.setScale(2, RoundingMode.HALF_UP);
        if (existingArticle != null && existingArticle.getContent() != null && !existingArticle.getContent().isBlank()) {
            retentionRatio = evaluateContentRetention(existingArticle.getContent(), refactoredArticle);
            if (retentionRatio.compareTo(properties.getMinContentRetentionRatio()) < 0) {
                issues.add("重构后对原 Knowledge Pack 核心知识点的保留率仅 " + retentionRatio
                        + "，低于安全底线 " + properties.getMinContentRetentionRatio() + "，存在误删原有权威内容的风险。");
            }
        }

        if (targetDomain != null && !targetDomain.isBlank() && existingArticle != null
                && existingArticle.getCategory() != null
                && !existingArticle.getCategory().trim().equalsIgnoreCase(targetDomain.trim())) {
            issues.add("目标 Knowledge Pack 领域与待归档知识领域不一致。");
        }

        return new CriticReport(issues.isEmpty(), retentionRatio, issues);
    }

    private BigDecimal evaluateContentRetention(String existingContent, String refactoredContent) {
        List<String> existingPoints = reorganizer.extractNormalizedKnowledgePoints(existingContent);
        if (existingPoints.isEmpty()) {
            return BigDecimal.ONE.setScale(2, RoundingMode.HALF_UP);
        }
        Set<String> refactoredTerms = TextUtil.extractBilingualTerms(refactoredContent, 400);
        String lowerRefactored = TextUtil.safeLower(refactoredContent);

        int retainedPoints = 0;
        for (String point : existingPoints) {
            Set<String> pointTerms = TextUtil.extractBilingualTerms(point, 16);
            if (pointTerms.isEmpty()) {
                retainedPoints++;
                continue;
            }
            long matched = pointTerms.stream()
                    .filter(term -> refactoredTerms.contains(term) || lowerRefactored.contains(term))
                    .count();
            if ((double) matched / pointTerms.size() >= 0.45) {
                retainedPoints++;
            }
        }
        return BigDecimal.valueOf((double) retainedPoints / existingPoints.size())
                .min(BigDecimal.ONE)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private Set<String> collectPermittedUrls(KnowledgeArticle existingArticle, Collection<String> allowedUrls) {
        Set<String> permitted = new java.util.LinkedHashSet<>();
        if (allowedUrls != null) {
            allowedUrls.stream()
                    .filter(url -> url != null && !url.isBlank())
                    .map(this::normalizeUrl)
                    .forEach(permitted::add);
        }
        if (existingArticle != null && existingArticle.getContent() != null) {
            Matcher existingMatcher = URL_PATTERN.matcher(existingArticle.getContent());
            while (existingMatcher.find()) {
                permitted.add(normalizeUrl(existingMatcher.group()));
            }
        }
        return permitted;
    }

    private String normalizeUrl(String raw) {
        String normalized = raw.trim();
        while (!normalized.isEmpty() && ".,;:!?)]}".indexOf(normalized.charAt(normalized.length() - 1)) >= 0) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.toLowerCase(Locale.ROOT);
    }

    public record CriticReport(
            boolean passed,
            BigDecimal contentRetentionRatio,
            List<String> issues
    ) {
        public String issueSummary() {
            return issues == null || issues.isEmpty() ? "" : String.join("；", issues);
        }
    }
}
