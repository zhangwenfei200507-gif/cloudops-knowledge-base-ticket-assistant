package com.zwf.aisupport.service.agent;

import com.zwf.aisupport.common.util.TextUtil;
import com.zwf.aisupport.config.KnowledgeCurationAgentProperties;
import com.zwf.aisupport.entity.WebEvidence;
import com.zwf.aisupport.entity.WebEvidenceSource;
import com.zwf.aisupport.service.impl.WebSearchClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Agent 工具 2：外部权威证据交叉核验工具。
 * 针对缺乏外部出处的纯大模型回答（AI_ONLY），自主触发官方文档/权威技术站点检索，
 * 计算回答要点与外部权威资料的佐证重合度，防止大模型幻觉直接污染知识库。
 */
@Component
public class ExternalEvidenceVerificationTool {
    public static final String TOOL_NAME = "external_evidence_verification";

    private static final Logger log = LoggerFactory.getLogger(ExternalEvidenceVerificationTool.class);

    private final WebSearchClient webSearchClient;
    private final KnowledgeCurationAgentProperties properties;

    public ExternalEvidenceVerificationTool(WebSearchClient webSearchClient,
                                            KnowledgeCurationAgentProperties properties) {
        this.webSearchClient = webSearchClient;
        this.properties = properties;
    }

    public VerificationResult verify(KnowledgeCurationInput input, boolean allowLiveWebSearch) {
        List<String> existingUrls = input.safeEvidenceUrls();
        boolean hasTrustedExistingWeb = !existingUrls.isEmpty()
                && ("WEB_SEARCH".equalsIgnoreCase(input.sourceOrigin())
                || "WEB".equalsIgnoreCase(input.sourceOrigin())
                || "WEB_EVIDENCE".equalsIgnoreCase(input.sourceType())
                || "AI_ASSISTED_WEB".equalsIgnoreCase(input.answerMode())
                || "WEB_SEARCH".equalsIgnoreCase(input.answerMode()));

        // 1. 已有经过 Web 检索沉淀的可信外部来源：直接校验回答与外部证据一致性，无需重复联网。
        if (hasTrustedExistingWeb) {
            BigDecimal grounding = evaluateGroundingAgainstReference(input.content(), input.referenceEvidenceExcerpt(), input.officialSource());
            BigDecimal sourceCredibility = resolveWebCredibility(input.initialCredibilityScore(), input.officialSource(), existingUrls);
            return new VerificationResult(
                    "VERIFIED_WEB",
                    true,
                    input.officialSource() || hasOfficialUrl(existingUrls),
                    sourceCredibility,
                    grounding,
                    existingUrls,
                    input.referenceEvidenceExcerpt(),
                    "已关联可信外部技术来源（" + existingUrls.size() + " 条），接地度 " + grounding
            );
        }

        // 2. 来自内部文档或已有权威文档综合提取的内容
        if ("DOCUMENT_CANDIDATE".equalsIgnoreCase(input.sourceType())
                || "DOCUMENT".equalsIgnoreCase(input.sourceOrigin())
                || "ARTICLE".equalsIgnoreCase(input.sourceOrigin())) {
            BigDecimal grounding = new BigDecimal("0.84");
            return new VerificationResult(
                    "VERIFIED_INTERNAL",
                    true,
                    false,
                    new BigDecimal("0.85"),
                    grounding,
                    existingUrls,
                    input.referenceEvidenceExcerpt(),
                    "来源为平台内部已入库文档或权威知识包，具备内部依据支撑。"
            );
        }

        // 3. 纯大模型回答（AI_ONLY / LLM_GENERATED）：主动调用外部检索工具进行事实交叉核验
        if (allowLiveWebSearch && properties.isExternalVerificationEnabled() && webSearchClient != null) {
            String query = buildVerificationQuery(input);
            if (!query.isBlank()) {
                try {
                    Optional<WebEvidence> found = webSearchClient.search(query, input.triggeredByUserId());
                    if (found.isPresent()) {
                        WebEvidence evidence = found.get();
                        List<String> urls = collectUrls(evidence);
                        boolean official = isOfficialEvidence(evidence, urls);
                        BigDecimal corroboration = evaluateCorroboration(input.content(), evidence.getExtractedContent());
                        if (corroboration.compareTo(new BigDecimal("0.30")) >= 0 && !urls.isEmpty()) {
                            BigDecimal sourceCredibility = resolveWebCredibility(evidence.getCredibilityScore(), official, urls);
                            BigDecimal grounding = corroboration.multiply(new BigDecimal("0.60"))
                                    .add(official ? new BigDecimal("0.35") : new BigDecimal("0.22"))
                                    .min(new BigDecimal("0.96"))
                                    .setScale(2, RoundingMode.HALF_UP);
                            return new VerificationResult(
                                    "CROSS_VERIFIED_LLM",
                                    true,
                                    official,
                                    sourceCredibility,
                                    grounding,
                                    urls,
                                    TextUtil.limit(evidence.getExtractedContent(), 1600),
                                    "Agent 主动联网检索到 " + urls.size() + " 条权威资料并完成交叉佐证（重合度 " + corroboration + "）。"
                            );
                        }
                        return new VerificationResult(
                                "UNVERIFIED_LLM",
                                false,
                                official,
                                new BigDecimal("0.45"),
                                corroboration,
                                urls,
                                TextUtil.limit(evidence.getExtractedContent(), 1200),
                                "检索到外部页面，但与模型回答核心技术要点重合度不足（" + corroboration + "），无法确认事实一致。"
                        );
                    }
                } catch (Exception exception) {
                    log.warn("Agent external verification failed for source {}: {}", input.sourceId(), exception.getMessage());
                }
            }
        }

        // 4. 无法完成外部核验的纯模型回答：保守评分，避免幻觉直接入库
        return new VerificationResult(
                "UNVERIFIED_LLM",
                false,
                false,
                new BigDecimal("0.42"),
                new BigDecimal("0.35"),
                existingUrls,
                null,
                "纯大模型兜底回答且暂无外部权威文档佐证，出于防幻觉策略保持保守可信度。"
        );
    }

    private String buildVerificationQuery(KnowledgeCurationInput input) {
        if (input.question() != null && !input.question().isBlank()) {
            return TextUtil.limit(input.question().trim(), 220);
        }
        if (input.title() != null && !input.title().isBlank()) {
            return TextUtil.limit(input.title().trim(), 220);
        }
        return TextUtil.limit(input.content() == null ? "" : input.content().trim(), 160);
    }

    private List<String> collectUrls(WebEvidence evidence) {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        if (evidence.getSources() != null) {
            for (WebEvidenceSource source : evidence.getSources()) {
                if (source.getUrl() != null && !source.getUrl().isBlank()) {
                    urls.add(source.getUrl().trim());
                }
            }
        }
        if (evidence.getUrl() != null && !evidence.getUrl().isBlank()) {
            urls.add(evidence.getUrl().trim());
        }
        return new ArrayList<>(urls);
    }

    private boolean isOfficialEvidence(WebEvidence evidence, List<String> urls) {
        if (evidence.getSources() != null && evidence.getSources().stream().anyMatch(s -> Boolean.TRUE.equals(s.getOfficialSource()))) {
            return true;
        }
        return hasOfficialUrl(urls);
    }

    private boolean hasOfficialUrl(List<String> urls) {
        return urls.stream()
                .map(TextUtil::safeLower)
                .anyMatch(url -> TextUtil.containsAny(url,
                        "docs.", "/docs/", "kubernetes.io", "docker.com", "postgresql.org",
                        "redis.io", "spring.io", "ietf.org", "rfc-editor.org", "learn.microsoft.com", "sre.google"));
    }

    private BigDecimal resolveWebCredibility(BigDecimal reported, boolean official, List<String> urls) {
        if (reported != null && reported.compareTo(BigDecimal.ZERO) > 0) {
            return reported.min(new BigDecimal("0.98")).max(new BigDecimal("0.55")).setScale(2, RoundingMode.HALF_UP);
        }
        if (official || hasOfficialUrl(urls)) {
            return new BigDecimal("0.94");
        }
        return new BigDecimal("0.80");
    }

    private BigDecimal evaluateGroundingAgainstReference(String answerContent, String referenceExcerpt, boolean official) {
        if (referenceExcerpt == null || referenceExcerpt.isBlank()) {
            return official ? new BigDecimal("0.88") : new BigDecimal("0.78");
        }
        BigDecimal overlap = evaluateCorroboration(answerContent, referenceExcerpt);
        BigDecimal base = official ? new BigDecimal("0.62") : new BigDecimal("0.54");
        return base.add(overlap.multiply(new BigDecimal("0.36")))
                .min(new BigDecimal("0.96"))
                .setScale(2, RoundingMode.HALF_UP);
    }

    BigDecimal evaluateCorroboration(String candidateContent, String externalContent) {
        Set<String> answerTerms = TextUtil.extractBilingualTerms(candidateContent, 40);
        Set<String> evidenceTerms = TextUtil.extractBilingualTerms(externalContent, 120);
        if (answerTerms.isEmpty() || evidenceTerms.isEmpty()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        long matched = answerTerms.stream()
                .filter(term -> evidenceTerms.contains(term) || TextUtil.safeLower(externalContent).contains(term))
                .count();
        double ratio = (double) matched / Math.min(answerTerms.size(), 25);
        return BigDecimal.valueOf(Math.min(1.0, ratio)).setScale(2, RoundingMode.HALF_UP);
    }

    public record VerificationResult(
            String verificationStatus,
            boolean verified,
            boolean officialSource,
            BigDecimal sourceProvenanceScore,
            BigDecimal groundingScore,
            List<String> verifiedUrls,
            String verifiedExcerpt,
            String summary
    ) {
    }
}
