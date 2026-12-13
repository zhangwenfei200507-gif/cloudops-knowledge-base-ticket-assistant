package com.zwf.aisupport.service.impl;

import com.zwf.aisupport.common.exception.BusinessException;
import com.zwf.aisupport.common.util.TextUtil;
import com.zwf.aisupport.entity.KnowledgeArticle;
import com.zwf.aisupport.mapper.KnowledgeArticleMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
public class KnowledgePackReorganizer {
    private static final int TARGET_SCORE_THRESHOLD = 7;

    private final KnowledgeArticleMapper knowledgeArticleMapper;

    public KnowledgePackReorganizer(KnowledgeArticleMapper knowledgeArticleMapper) {
        this.knowledgeArticleMapper = knowledgeArticleMapper;
    }

    public KnowledgeArticle reorganizeOrCreate(String title,
                                               String category,
                                               String content,
                                               Long currentUserId,
                                               String sourceLabel) {
        validateKnowledge(content);
        Optional<KnowledgeArticle> target = findBestTarget(title, category, content);
        if (target.isPresent()) {
            return reorganizeExisting(target.get(), title, category, content, sourceLabel);
        }

        KnowledgeArticle article = new KnowledgeArticle();
        article.setTitle(cleanTitle(title, category));
        article.setCategory(safeCategory(category));
        article.setContent(buildKnowledgePackContent(null, title, category, content, sourceLabel));
        article.setCreatedBy(currentUserId);
        article.setStatus("PUBLISHED");
        knowledgeArticleMapper.insert(article);
        return article;
    }

    public KnowledgeArticle reorganizeExistingById(Long articleId,
                                                   String title,
                                                   String category,
                                                   String content,
                                                   String sourceLabel) {
        KnowledgeArticle article = knowledgeArticleMapper.findById(articleId);
        if (article == null || !"PUBLISHED".equals(article.getStatus())) {
            throw new BusinessException("Knowledge Pack is no longer available");
        }
        ensureSameDomain(article, category);
        return reorganizeExisting(article, title, category, content, sourceLabel);
    }

    public KnowledgeArticle rewriteSingleArticle(Long articleId,
                                                 String title,
                                                 String category,
                                                 String content,
                                                 String sourceLabel) {
        KnowledgeArticle article = knowledgeArticleMapper.findById(articleId);
        if (article == null || !"PUBLISHED".equals(article.getStatus())) {
            throw new BusinessException("Knowledge article not found");
        }
        ensureSameDomain(article, category);
        article.setTitle(cleanTitle(title, safeCategory(category)));
        article.setCategory(safeCategory(category));
        article.setContent(buildKnowledgePackContent(null, title, category, content, sourceLabel));
        knowledgeArticleMapper.update(article);
        return reload(article);
    }

    /**
     * 写入已通过自主整理 Agent 语义融合与自检反思的高可信 Knowledge Pack 内容，
     * 保留完整章节结构与代码块，同时强制校验同域约束与过程产物清洗。
     */
    public KnowledgeArticle applyCuratedKnowledgePack(Long targetArticleId,
                                                      String title,
                                                      String category,
                                                      String curatedContent,
                                                      Long currentUserId) {
        validateKnowledge(curatedContent);
        String resolvedCategory = safeCategory(category);
        String sanitized = normalizeCuratedMarkdown(title, resolvedCategory, curatedContent);
        if (targetArticleId != null) {
            KnowledgeArticle existing = knowledgeArticleMapper.findById(targetArticleId);
            if (existing == null || !"PUBLISHED".equals(existing.getStatus())) {
                throw new BusinessException("Knowledge Pack is no longer available");
            }
            ensureSameDomain(existing, resolvedCategory);
            existing.setTitle(cleanTitle(existing.getTitle(), resolvedCategory));
            existing.setCategory(existing.getCategory() == null || existing.getCategory().isBlank()
                    ? resolvedCategory
                    : existing.getCategory());
            existing.setContent(sanitized);
            knowledgeArticleMapper.update(existing);
            return reload(existing);
        }

        KnowledgeArticle created = new KnowledgeArticle();
        created.setTitle(cleanTitle(title, resolvedCategory));
        created.setCategory(resolvedCategory);
        created.setContent(sanitized);
        created.setCreatedBy(currentUserId);
        created.setStatus("PUBLISHED");
        knowledgeArticleMapper.insert(created);
        return created;
    }

    /**
     * 从审计快照恢复文章原始内容，用于自主入库异常时的一键安全回滚。
     */
    public KnowledgeArticle restoreArticleSnapshot(Long articleId, String previousTitle, String previousContent) {
        KnowledgeArticle existing = knowledgeArticleMapper.findById(articleId);
        if (existing == null) {
            throw new BusinessException("Knowledge article not found");
        }
        validateKnowledge(previousContent);
        if (previousTitle != null && !previousTitle.isBlank()) {
            existing.setTitle(previousTitle.trim());
        }
        existing.setContent(previousContent);
        knowledgeArticleMapper.update(existing);
        return reload(existing);
    }

    /**
     * 预生成确定性双语知识包合并结果，便于 Agent 在真正落库前执行 Critic 质检与快照对比。
     */
    public String previewReorganizedContent(KnowledgeArticle existingArticle,
                                            String incomingTitle,
                                            String category,
                                            String incomingContent,
                                            String sourceLabel) {
        validateKnowledge(incomingContent);
        if (existingArticle != null) {
            ensureSameDomain(existingArticle, category);
        }
        return buildKnowledgePackContent(existingArticle, incomingTitle, category, incomingContent, sourceLabel);
    }

    /**
     * 提取用于重复度、冲突与内容保留率校验的标准化知识点列表（中英文兼容）。
     */
    public List<String> extractNormalizedKnowledgePoints(String content) {
        return collectKnowledgePoints(content);
    }

    private String normalizeCuratedMarkdown(String title, String category, String curatedContent) {
        String cleaned = removeProcessArtifacts(curatedContent == null ? "" : curatedContent).trim();
        String expectedTitle = cleanTitle(title, category);
        if (!cleaned.startsWith("# ")) {
            cleaned = "# " + expectedTitle + "\n\nCategory: " + category + "\n\n" + cleaned;
        } else if (!cleaned.toLowerCase(Locale.ROOT).contains("\ncategory:")) {
            int firstNewline = cleaned.indexOf('\n');
            if (firstNewline > 0) {
                cleaned = cleaned.substring(0, firstNewline) + "\n\nCategory: " + category + cleaned.substring(firstNewline);
            }
        }
        return cleaned.replaceAll("\\n{3,}", "\n\n").trim();
    }

    private KnowledgeArticle reorganizeExisting(KnowledgeArticle article,
                                                String title,
                                                String category,
                                                String content,
                                                String sourceLabel) {
        article.setTitle(cleanTitle(article.getTitle(), category));
        article.setCategory(article.getCategory() == null || article.getCategory().isBlank()
                ? safeCategory(category)
                : article.getCategory());
        article.setContent(buildKnowledgePackContent(article, title, category, content, sourceLabel));
        knowledgeArticleMapper.update(article);
        return reload(article);
    }

    private Optional<KnowledgeArticle> findBestTarget(String title, String category, String content) {
        String incomingDomain = normalizeDomain(category);
        List<String> terms = extractTerms(title + " " + safeCategory(category) + " " + content);
        return knowledgeArticleMapper.findPublishedArticles().stream()
                .filter(article -> sameDomain(article.getCategory(), incomingDomain))
                .map(article -> new ArticleScore(article, scoreTarget(article, category, terms)))
                .filter(score -> score.score() >= TARGET_SCORE_THRESHOLD)
                .max(Comparator.comparingInt(ArticleScore::score))
                .map(ArticleScore::article);
    }

    private int scoreTarget(KnowledgeArticle article, String category, List<String> terms) {
        String articleText = TextUtil.normalizeSearchText(article.getTitle() + " " + article.getCategory() + " " + article.getContent());
        int score = 0;
        if (category != null && article.getCategory() != null && category.equalsIgnoreCase(article.getCategory())) {
            score += 6;
        }
        for (String term : terms) {
            if (articleText.contains(term)) {
                score += term.length() >= 8 ? 2 : 1;
            }
        }
        return score;
    }

    private String buildKnowledgePackContent(KnowledgeArticle existingArticle,
                                             String incomingTitle,
                                             String category,
                                             String incomingContent,
                                             String sourceLabel) {
        String title = existingArticle == null
                ? cleanTitle(incomingTitle, category)
                : cleanTitle(existingArticle.getTitle(), category);
        String resolvedCategory = existingArticle != null && existingArticle.getCategory() != null && !existingArticle.getCategory().isBlank()
                ? existingArticle.getCategory()
                : safeCategory(category);

        List<String> knowledgePoints = existingArticle == null
                ? collectKnowledgePoints(incomingContent)
                : collectKnowledgePoints(existingArticle.getContent(), incomingContent);
        SectionBuckets buckets = organizeKnowledgePoints(knowledgePoints);

        StringBuilder builder = new StringBuilder();
        builder.append("# ").append(title).append("\n\n")
                .append("Category: ").append(resolvedCategory).append("\n\n")
                .append("## Overview\n")
                .append(buildOverview(knowledgePoints)).append("\n\n");

        appendOptionalSection(builder, "Core Concepts", buckets.coreConcepts());
        appendOptionalSection(builder, "Configuration", buckets.configuration());
        appendOptionalSection(builder, "Workflow", buckets.workflow());
        appendOptionalSection(builder, "Troubleshooting", buckets.troubleshooting());
        appendOptionalSection(builder, "Best Practices", buckets.bestPractices());

        return removeProcessArtifacts(builder.toString()).trim();
    }

    /**
     * Build the overview from verified knowledge points instead of adding a
     * generic description that may claim coverage the pack does not have.
     */
    private String buildOverview(List<String> knowledgePoints) {
        if (knowledgePoints == null || knowledgePoints.isEmpty()) {
            return "No verified overview is available yet.";
        }
        return knowledgePoints.stream()
                .filter(point -> point != null && !point.isBlank())
                .limit(2)
                .reduce((left, right) -> left + " " + right)
                .orElse("No verified overview is available yet.");
    }

    private void appendOptionalSection(StringBuilder builder, String heading, List<String> points) {
        if (points == null || points.isEmpty()) {
            return;
        }
        String formatted = formatSection(points);
        if (formatted.isBlank()) {
            return;
        }
        builder.append("## ").append(heading).append("\n")
                .append(formatted).append("\n\n");
    }

    private SectionBuckets organizeKnowledgePoints(List<String> points) {
        LinkedHashSet<String> core = new LinkedHashSet<>();
        LinkedHashSet<String> configuration = new LinkedHashSet<>();
        LinkedHashSet<String> workflow = new LinkedHashSet<>();
        LinkedHashSet<String> troubleshooting = new LinkedHashSet<>();
        LinkedHashSet<String> bestPractices = new LinkedHashSet<>();

        for (String point : points) {
            String normalized = point.toLowerCase(Locale.ROOT);
            if (TextUtil.containsAny(normalized, "configure", "configuration", "setting", "property", "environment", "yaml", "port", "timeout", "token", "secret", "配置", "参数", "环境变量", "超时", "端口", "密钥")) {
                configuration.add(point);
            } else if (TextUtil.containsAny(normalized, "workflow", "step", "process", "pipeline", "flow", "before", "after", "流程", "步骤", "流水线", "顺序")) {
                workflow.add(point);
            } else if (TextUtil.containsAny(normalized, "error", "fail", "failure", "down", "timeout", "check", "verify", "diagnose", "log", "metric", "alert", "issue", "错误", "报错", "失败", "故障", "排查", "检查", "日志", "告警", "超时", "异常", "死锁")) {
                troubleshooting.add(point);
            } else if (TextUtil.containsAny(normalized, "should", "must", "avoid", "recommend", "best practice", "prevent", "keep", "ensure", "建议", "避免", "最佳实践", "应当", "确保", "防止")) {
                bestPractices.add(point);
            } else {
                core.add(point);
            }
        }

        moveOverflow(core, troubleshooting, 10);
        return new SectionBuckets(
                new ArrayList<>(core),
                new ArrayList<>(configuration),
                new ArrayList<>(workflow),
                new ArrayList<>(troubleshooting),
                new ArrayList<>(bestPractices)
        );
    }

    private List<String> collectKnowledgePoints(String... contents) {
        Map<String, String> points = new LinkedHashMap<>();
        for (String content : contents) {
            if (content == null || content.isBlank()) {
                continue;
            }
            String normalized = removeArticleMetadata(content);
            for (String raw : normalized.split("\\R+|(?<=[.!?。！？])\\s*")) {
                String point = normalizePoint(raw);
                String pointSignature = signature(point);
                if (!pointSignature.isBlank() && isDurableKnowledgePoint(point)) {
                    points.putIfAbsent(pointSignature, point);
                }
            }
        }
        return new ArrayList<>(points.values());
    }

    private String removeArticleMetadata(String content) {
        return content
                .replaceAll("(?im)^#+\\s*", "")
                .replaceAll("(?im)^Title\\s*:\\s*.*$", "")
                .replaceAll("(?im)^Purpose\\s*:?\\s*.*$", "")
                .replaceAll("(?im)^Category\\s*:\\s*.*$", "")
                .replaceAll("(?im)^Type\\s*:\\s*.*$", "")
                .replaceAll("(?im)^Knowledge Candidate\\s*:?\\s*.*$", "")
                .replaceAll("(?im)^Source references\\s*:\\s*.*$", "")
                .replaceAll("(?im)^\\s*-?\\s*https?://\\S+\\s*$", "")
                .replaceAll("(?im)^Source document\\s*:\\s*.*$", "")
                .replaceAll("(?im)^Source chunk\\s*:\\s*.*$", "")
                .replaceAll("(?im)^Knowledge to reorganize\\s*:?\\s*$", "")
                .replaceAll("(?im)^Key operational knowledge\\s*:?\\s*$", "")
                .replaceAll("(?im)^Review checklist\\s*:?\\s*$", "")
                .replaceAll("(?im)^Knowledge architecture checklist\\s*:?\\s*$", "")
                .replaceAll("(?im)^References\\s*$", "")
                .replaceAll("(?im)^Maintenance rule\\s*:\\s*.*$", "")
                .replaceAll("(?im)^Chunk rule\\s*:\\s*.*$", "")
                .replaceAll("(?im)^.*verified operational concept behind the user's question.*$", "")
                .replaceAll("(?im)^.*should be integrated into the closest existing Knowledge Pack.*$", "")
                .replaceAll("(?im)^.*if the evidence is only partially related.*$", "")
                .replaceAll("(?im)^.*remove assumptions.*$", "")
                .replaceAll("(?im)^.*keep one concept per section.*$", "")
                .replaceAll("(?im)^.*keep the final article readable as one official document.*$", "")
                .replaceAll("(?im)^Recommended response for users\\s*$", "")
                .replaceAll("(?im)^.*regardless of what schema is used.*$", "")
                .replaceAll("(?im)^Source type\\s*:\\s*.*$", "")
                .replaceAll("(?im)^Source domain\\s*:\\s*.*$", "")
                .replaceAll("(?im)^Source URL\\s*:\\s*.*$", "")
                .replaceAll("(?im)^Original question\\s*:\\s*.*$", "")
                .replaceAll("(?im)^.*(course|bootcamp|training|certification|enroll|signup|sign up|pricing|advertisement|sponsored).*$", "");
    }

    private String normalizePoint(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("^\\s*[-*]\\s*", "")
                .replaceAll("^\\s*\\d+[.)]\\s*", "")
                .replaceAll("(?i)\\b(runbooks?|playbooks?|sops?)\\b", "")
                .replaceAll("\\s+", " ")
                .replaceAll("\\s+([,.;:])", "$1")
                .trim();
    }

    private boolean isDurableKnowledgePoint(String point) {
        String normalized = point.toLowerCase(Locale.ROOT);
        int minLength = containsChinese(point) ? 10 : 24;
        return point.length() >= minLength
                && !looksLikePackTitleOrTemplate(point)
                && !normalized.startsWith("overview")
                && !normalized.startsWith("core concepts")
                && !normalized.startsWith("configuration")
                && !normalized.startsWith("workflow")
                && !normalized.startsWith("troubleshooting")
                && !normalized.startsWith("best practices")
                && !normalized.startsWith("references")
                && !normalized.startsWith("source:")
                && !normalized.startsWith("http://")
                && !normalized.startsWith("https://")
                && !normalized.startsWith("title:")
                && !normalized.startsWith("purpose:")
                && !normalized.startsWith("primary keywords:")
                && !normalized.startsWith("type:")
                && !normalized.contains("durable answer source")
                && !normalized.contains("uploaded document chunks remain retrieval evidence")
                && !normalized.contains("knowledge candidate")
                && !normalized.contains("knowledge architecture checklist")
                && !normalized.contains("review checklist")
                && !normalized.contains("advertisement")
                && !normalized.contains("sponsored")
                && !normalized.contains("course")
                && !normalized.contains("bootcamp")
                && !normalized.contains("certification")
                && !normalized.contains("enroll now")
                && !normalized.contains("sign up")
                && !normalized.contains("pricing")
                && !normalized.contains("reviewed by administrator")
                && !normalized.contains("administrator review")
                && !normalized.contains("approval")
                && !normalized.contains("source references")
                && !normalized.contains("retrieval chunk")
                && !normalized.contains("source chunk")
                && !normalized.contains("source document")
                && !normalized.contains("chunk rule:")
                && !normalized.contains("maintenance rule:")
                && !normalized.contains("create a new pack only")
                && !normalized.contains("place this knowledge in the closest existing knowledge pack")
                && !normalized.contains("should be integrated into the closest existing knowledge pack")
                && !normalized.contains("verified operational concept behind the user's question")
                && !normalized.contains("if the evidence is only partially related")
                && !normalized.contains("remove assumptions")
                && !normalized.contains("keep one concept per section")
                && !normalized.contains("keep the final article readable as one official document")
                && !normalized.contains("recommended response for users")
                && !normalized.contains("regardless of what schema is used")
                && !normalized.contains("rewrite the affected section")
                && !normalized.contains("remove duplicate or low-density wording")
                && !normalized.contains("reorganize retrieval chunks")
                && !normalized.contains("this draft captures");
    }

    private boolean looksLikePackTitleOrTemplate(String point) {
        String normalized = point.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9 /-]+", "")
                .replaceAll("\\s+", " ")
                .trim();
        return normalized.endsWith(" knowledge pack")
                || normalized.endsWith(" pack")
                || normalized.matches("cloudops .+ knowledge pack")
                || normalized.matches("[a-z0-9 /-]+ knowledge pack")
                || normalized.contains("this knowledge pack covers")
                || normalized.contains("explains the durable concepts")
                || normalized.contains("configuration points workflows and operational checks")
                || normalized.contains("add verified official documentation")
                || normalized.contains("add reviewed knowledge")
                || normalized.contains("add concise durable concepts")
                || normalized.contains("add concrete checks")
                || normalized.contains("keep this knowledge pack focused");
    }

    private String formatSection(List<String> points) {
        if (points == null || points.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        points.stream()
                .limit(14)
                .forEach(point -> builder.append("- ").append(TextUtil.limit(point, 280)).append("\n"));
        return builder.toString().trim();
    }

    private List<String> extractTerms(String text) {
        return new ArrayList<>(TextUtil.extractBilingualTerms(text, 18));
    }

    private String signature(String point) {
        return TextUtil.unicodeSignature(point, 120);
    }

    private boolean containsChinese(String value) {
        if (value == null) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (Character.UnicodeScript.of(value.charAt(i)) == Character.UnicodeScript.HAN) {
                return true;
            }
        }
        return false;
    }

    private String cleanTitle(String title, String category) {
        String cleaned = title == null || title.isBlank() ? safeCategory(category) + " Knowledge Pack" : title.trim();
        cleaned = cleaned
                .replaceFirst("^Document Insight:\\s*", "")
                .replaceFirst("^Knowledge Candidate:\\s*", "")
                .replaceFirst("^Reviewed Model Answer:\\s*", "")
                .replaceFirst("^Reviewed Web Answer:\\s*", "")
                .replaceFirst("^External Evidence:\\s*", "")
                .replaceAll("(?i)\\b(runbooks?|playbooks?|sops?)\\b", "")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.isBlank()) {
            cleaned = safeCategory(category);
        }
        if (!cleaned.toLowerCase(Locale.ROOT).contains("knowledge pack")) {
            if (cleaned.toLowerCase(Locale.ROOT).endsWith(" pack")) {
                return TextUtil.limit(cleaned, 180);
            }
            cleaned = cleaned + " Knowledge Pack";
        }
        cleaned = cleaned.replaceAll("(?i)\\s+Pack\\s+Knowledge Pack$", " Pack");
        cleaned = cleaned.replaceAll("(?i)(\\s+Knowledge Pack){2,}$", " Knowledge Pack");
        return TextUtil.limit(cleaned, 180);
    }

    private String safeCategory(String category) {
        return category == null || category.isBlank() ? "General" : category.trim();
    }

    private void ensureSameDomain(KnowledgeArticle article, String incomingCategory) {
        if (!sameDomain(article.getCategory(), normalizeDomain(incomingCategory))) {
            throw new BusinessException("Knowledge domain does not match the target Knowledge Pack");
        }
    }

    private boolean sameDomain(String articleCategory, String incomingDomain) {
        return normalizeDomain(articleCategory).equals(incomingDomain);
    }

    private String normalizeDomain(String category) {
        return safeCategory(category).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private String removeProcessArtifacts(String content) {
        return content
                .replaceAll("(?im)^.*Knowledge Candidate.*$", "")
                .replaceAll("(?im)^.*Title\\s*:.*$", "")
                .replaceAll("(?im)^.*Purpose\\s*:.*$", "")
                .replaceAll("(?im)^.*Type\\s*:.*$", "")
                .replaceAll("(?im)^.*Source chunk.*$", "")
                .replaceAll("(?im)^.*Source document.*$", "")
                .replaceAll("(?im)^.*review checklist.*$", "")
                .replaceAll("(?im)^.*approval.*$", "")
                .replaceAll("(?im)^.*retrieval metadata.*$", "")
                .replaceAll("(?im)^.*(course|bootcamp|training|certification|enroll|signup|sign up|pricing|advertisement|sponsored).*$", "")
                .replaceAll("\\n{3,}", "\n\n");
    }

    private void validateKnowledge(String content) {
        if (content == null || content.isBlank()) {
            throw new BusinessException("Knowledge content cannot be blank");
        }
    }

    private void moveOverflow(Set<String> source, Set<String> target, int maxSize) {
        if (source.size() <= maxSize) {
            return;
        }
        List<String> ordered = new ArrayList<>(source);
        source.clear();
        for (int i = 0; i < ordered.size(); i++) {
            if (i < maxSize) {
                source.add(ordered.get(i));
            } else {
                target.add(ordered.get(i));
            }
        }
    }

    private KnowledgeArticle reload(KnowledgeArticle article) {
        KnowledgeArticle reloaded = knowledgeArticleMapper.findById(article.getId());
        return reloaded == null ? article : reloaded;
    }

    private record ArticleScore(KnowledgeArticle article, int score) {
    }

    private record SectionBuckets(List<String> coreConcepts,
                                  List<String> configuration,
                                  List<String> workflow,
                                  List<String> troubleshooting,
                                  List<String> bestPractices) {
    }
}
