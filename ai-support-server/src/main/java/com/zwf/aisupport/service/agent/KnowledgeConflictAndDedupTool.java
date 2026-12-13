package com.zwf.aisupport.service.agent;

import com.zwf.aisupport.common.util.TextUtil;
import com.zwf.aisupport.entity.KnowledgeArticle;
import com.zwf.aisupport.service.impl.KnowledgePackReorganizer;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Agent 工具 3：重复度评估与事实/配置冲突检测工具。
 * 1. 基于双语知识点签名与词元集合相似度计算重复率，避免知识库无限膨胀。
 * 2. 提取配置项数值（如 timeout、port、ttl、max_connections）与强制性策略表述，检测与现有权威 Knowledge Pack 是否矛盾。
 */
@Component
public class KnowledgeConflictAndDedupTool {
    public static final String TOOL_NAME = "conflict_and_dedup_check";

    private static final Pattern NUMERIC_CONFIG_PATTERN = Pattern.compile(
            "(?i)\\b(port|timeout|ttl|max_connections|maxmemory|pool[_\\s-]?size|retry|retries|interval|replicas|expire|expiration)\\s*(?:=|is|:|to|of|为|是)?\\s*(\\d+(?:\\s*(?:ms|s|sec|seconds|m|min|minutes|h|hours|d|days|mb|gb|kb|%))?)\\b"
    );

    private static final List<String> TRACKED_SUBJECTS = List.of(
            "localhost", "jwt", "token", "redis", "postgresql", "postgres", "docker", "kubernetes",
            "crashloopbackoff", "buildkit", "wal", "keyspace", "ssl", "tls", "root", "privilege",
            "password", "secret", "healthcheck", "liveness", "readiness", "cache", "replication"
    );

    private final KnowledgePackReorganizer reorganizer;

    public KnowledgeConflictAndDedupTool(KnowledgePackReorganizer reorganizer) {
        this.reorganizer = reorganizer;
    }

    public ConflictAndDedupResult analyze(String incomingContent, KnowledgeArticle targetArticle) {
        if (targetArticle == null || targetArticle.getContent() == null || targetArticle.getContent().isBlank()) {
            return new ConflictAndDedupResult(
                    new BigDecimal("0.15"),
                    false,
                    "",
                    "未匹配到已有目标知识包，判定为全新主题知识。"
            );
        }

        List<String> incomingPoints = reorganizer.extractNormalizedKnowledgePoints(incomingContent);
        List<String> existingPoints = reorganizer.extractNormalizedKnowledgePoints(targetArticle.getContent());

        BigDecimal duplicateRisk = calculateDuplicateRisk(incomingPoints, existingPoints, incomingContent, targetArticle.getContent());
        List<String> conflicts = detectConflicts(incomingPoints, existingPoints);

        boolean hasConflict = !conflicts.isEmpty();
        String conflictSummary = String.join("；", conflicts);
        String summary = hasConflict
                ? "检测到与现有知识包存在潜在冲突：" + conflictSummary
                : "重复风险 " + duplicateRisk + "，未发现配置或策略冲突。";

        return new ConflictAndDedupResult(duplicateRisk, hasConflict, conflictSummary, summary);
    }

    private BigDecimal calculateDuplicateRisk(List<String> incomingPoints,
                                              List<String> existingPoints,
                                              String rawIncoming,
                                              String rawExisting) {
        if (incomingPoints.isEmpty()) {
            Set<String> inTerms = TextUtil.extractBilingualTerms(rawIncoming, 40);
            Set<String> exTerms = TextUtil.extractBilingualTerms(rawExisting, 120);
            return BigDecimal.valueOf(overlapRatio(inTerms, exTerms)).setScale(2, RoundingMode.HALF_UP);
        }

        Set<String> existingSignatures = existingPoints.stream()
                .map(point -> TextUtil.unicodeSignature(point, 120))
                .filter(sig -> !sig.isBlank())
                .collect(java.util.stream.Collectors.toSet());

        List<Set<String>> existingTermSets = existingPoints.stream()
                .map(point -> TextUtil.extractBilingualTerms(point, 24))
                .filter(set -> !set.isEmpty())
                .toList();

        int duplicateCount = 0;
        double cumulativeMaxSimilarity = 0.0;

        for (String incomingPoint : incomingPoints) {
            String sig = TextUtil.unicodeSignature(incomingPoint, 120);
            if (!sig.isBlank() && existingSignatures.contains(sig)) {
                duplicateCount++;
                cumulativeMaxSimilarity += 1.0;
                continue;
            }
            Set<String> incomingTerms = TextUtil.extractBilingualTerms(incomingPoint, 24);
            double bestSim = 0.0;
            for (Set<String> existingTerms : existingTermSets) {
                bestSim = Math.max(bestSim, jaccard(incomingTerms, existingTerms));
            }
            cumulativeMaxSimilarity += bestSim;
            if (bestSim >= 0.72) {
                duplicateCount++;
            }
        }

        double pointRatio = (double) duplicateCount / incomingPoints.size();
        double avgSimilarity = cumulativeMaxSimilarity / incomingPoints.size();
        double blended = Math.min(1.0, Math.max(pointRatio, avgSimilarity * 0.95));
        return BigDecimal.valueOf(blended).setScale(2, RoundingMode.HALF_UP);
    }

    private List<String> detectConflicts(List<String> incomingPoints, List<String> existingPoints) {
        List<String> conflicts = new ArrayList<>();

        Map<String, String> existingNumericConfigs = extractNumericConfigs(existingPoints);
        Map<String, String> incomingNumericConfigs = extractNumericConfigs(incomingPoints);
        for (Map.Entry<String, String> entry : incomingNumericConfigs.entrySet()) {
            String existingValue = existingNumericConfigs.get(entry.getKey());
            if (existingValue != null && !normalizeMetricValue(existingValue).equals(normalizeMetricValue(entry.getValue()))) {
                conflicts.add("参数 " + entry.getKey() + " 数值冲突（现有: " + existingValue + "，新回答: " + entry.getValue() + "）");
            }
        }

        for (String incoming : incomingPoints) {
            String inLower = TextUtil.safeLower(incoming);
            int inPolarity = directivePolarity(inLower);
            if (inPolarity == 0) {
                continue;
            }
            Set<String> inTerms = TextUtil.extractBilingualTerms(incoming, 20);
            for (String existing : existingPoints) {
                String exLower = TextUtil.safeLower(existing);
                int exPolarity = directivePolarity(exLower);
                if (exPolarity == 0 || inPolarity == exPolarity) {
                    continue;
                }
                if (sharesTrackedSubject(inLower, exLower)
                        && jaccard(inTerms, TextUtil.extractBilingualTerms(existing, 20)) >= 0.35) {
                    conflicts.add("策略表述存在对立（现有知识建议与新回答相反，请核对约束条件）");
                    break;
                }
            }
            if (conflicts.size() >= 3) {
                break;
            }
        }
        return conflicts.stream().distinct().toList();
    }

    private Map<String, String> extractNumericConfigs(List<String> points) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String point : points) {
            Matcher matcher = NUMERIC_CONFIG_PATTERN.matcher(point);
            while (matcher.find()) {
                String key = matcher.group(1).toLowerCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
                String val = matcher.group(2).trim().toLowerCase(Locale.ROOT);
                values.putIfAbsent(key, val);
            }
        }
        return values;
    }

    private String normalizeMetricValue(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    private int directivePolarity(String lowerText) {
        boolean negative = TextUtil.containsAny(lowerText,
                "never ", "do not ", "don't ", "avoid ", "disable ", "forbid", "must not ", "should not ",
                "禁止", "不要", "切勿", "避免", "严禁", "禁用", "不应");
        boolean positive = TextUtil.containsAny(lowerText,
                "always ", "must use", "should use", "enable ", "require ", "recommended to use",
                "必须", "始终", "启用", "应当使用", "强烈建议");
        if (negative && !positive) {
            return -1;
        }
        if (positive && !negative) {
            return 1;
        }
        return 0;
    }

    private boolean sharesTrackedSubject(String left, String right) {
        for (String subject : TRACKED_SUBJECTS) {
            if (left.contains(subject) && right.contains(subject)) {
                return true;
            }
        }
        return false;
    }

    private double jaccard(Set<String> left, Set<String> right) {
        if (left.isEmpty() || right.isEmpty()) {
            return 0.0;
        }
        long intersection = left.stream().filter(right::contains).count();
        long union = left.size() + right.size() - intersection;
        return union == 0 ? 0.0 : (double) intersection / union;
    }

    private double overlapRatio(Set<String> incoming, Set<String> existing) {
        if (incoming.isEmpty() || existing.isEmpty()) {
            return 0.0;
        }
        long matched = incoming.stream().filter(existing::contains).count();
        return (double) matched / incoming.size();
    }

    public record ConflictAndDedupResult(
            BigDecimal duplicateRisk,
            boolean hasConflict,
            String conflictSummary,
            String summary
    ) {
    }
}
