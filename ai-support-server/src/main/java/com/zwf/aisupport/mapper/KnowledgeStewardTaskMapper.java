package com.zwf.aisupport.mapper;

import com.zwf.aisupport.entity.KnowledgeStewardTask;
import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface KnowledgeStewardTaskMapper {
    @Insert("""
        insert into knowledge_steward_tasks (
            source_type,
            source_id,
            source_origin,
            source_title,
            source_question,
            source_excerpt,
            recommended_action,
            target_domain,
            target_article_id,
            target_article_title,
            target_section,
            domain_confidence,
            coverage_confidence,
            source_quality,
            duplicate_risk,
            trust_score,
            trust_grade,
            verification_status,
            auto_published,
            agent_trace_json,
            evidence_urls,
            conflict_summary,
            before_title,
            before_content,
            after_content,
            created_new_article,
            proposal_title,
            proposal_content,
            reasoning,
            warnings,
            status,
            created_by,
            reviewed_by,
            converted_article_id,
            reviewed_time
        )
        values (
            #{sourceType},
            #{sourceId},
            #{sourceOrigin},
            #{sourceTitle},
            #{sourceQuestion},
            #{sourceExcerpt},
            #{recommendedAction},
            #{targetDomain},
            #{targetArticleId},
            #{targetArticleTitle},
            #{targetSection},
            #{domainConfidence},
            #{coverageConfidence},
            #{sourceQuality},
            #{duplicateRisk},
            #{trustScore},
            #{trustGrade},
            #{verificationStatus},
            #{autoPublished},
            cast(#{agentTraceJson} as jsonb),
            #{evidenceUrls},
            #{conflictSummary},
            #{beforeTitle},
            #{beforeContent},
            #{afterContent},
            #{createdNewArticle},
            #{proposalTitle},
            #{proposalContent},
            #{reasoning},
            #{warnings},
            #{status},
            #{createdBy},
            #{reviewedBy},
            #{convertedArticleId},
            #{reviewedTime}
        )
        """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insert(KnowledgeStewardTask task);

    @Select("""
        select count(*)
        from knowledge_steward_tasks
        where source_type = #{sourceType}
          and source_id = #{sourceId}
          and status in ('NEEDS_ADMIN_REVIEW', 'APPROVED', 'AUTO_PUBLISHED', 'QUARANTINED')
        """)
    long countActiveBySource(@Param("sourceType") String sourceType,
                             @Param("sourceId") Long sourceId);

    @Select("""
        select * from knowledge_steward_tasks
        where source_type = #{sourceType}
          and source_id = #{sourceId}
          and status <> 'ARCHIVED'
        order by created_time desc
        limit 1
        """)
    KnowledgeStewardTask findLatestBySource(@Param("sourceType") String sourceType,
                                            @Param("sourceId") Long sourceId);

    @Select("""
        select * from knowledge_steward_tasks
        where status <> 'ARCHIVED'
          and (cast(#{status} as varchar) is null or status = #{status})
          and (cast(#{sourceType} as varchar) is null or source_type = #{sourceType})
          and (cast(#{targetDomain} as varchar) is null or lower(target_domain) = lower(cast(#{targetDomain} as varchar)))
          and (
              cast(#{keyword} as varchar) is null
              or lower(coalesce(source_title, '')) like lower(concat('%', cast(#{keyword} as varchar), '%'))
              or lower(coalesce(source_question, '')) like lower(concat('%', cast(#{keyword} as varchar), '%'))
              or lower(proposal_title) like lower(concat('%', cast(#{keyword} as varchar), '%'))
              or lower(proposal_content) like lower(concat('%', cast(#{keyword} as varchar), '%'))
              or lower(coalesce(verification_status, '')) like lower(concat('%', cast(#{keyword} as varchar), '%'))
          )
        order by created_time desc
        limit #{size} offset #{offset}
        """)
    List<KnowledgeStewardTask> findPage(@Param("keyword") String keyword,
                                        @Param("status") String status,
                                        @Param("sourceType") String sourceType,
                                        @Param("targetDomain") String targetDomain,
                                        @Param("offset") int offset,
                                        @Param("size") int size);

    @Select("""
        select count(*)
        from knowledge_steward_tasks
        where status <> 'ARCHIVED'
          and (cast(#{status} as varchar) is null or status = #{status})
          and (cast(#{sourceType} as varchar) is null or source_type = #{sourceType})
          and (cast(#{targetDomain} as varchar) is null or lower(target_domain) = lower(cast(#{targetDomain} as varchar)))
          and (
              cast(#{keyword} as varchar) is null
              or lower(coalesce(source_title, '')) like lower(concat('%', cast(#{keyword} as varchar), '%'))
              or lower(coalesce(source_question, '')) like lower(concat('%', cast(#{keyword} as varchar), '%'))
              or lower(proposal_title) like lower(concat('%', cast(#{keyword} as varchar), '%'))
              or lower(proposal_content) like lower(concat('%', cast(#{keyword} as varchar), '%'))
              or lower(coalesce(verification_status, '')) like lower(concat('%', cast(#{keyword} as varchar), '%'))
          )
        """)
    long countPage(@Param("keyword") String keyword,
                   @Param("status") String status,
                   @Param("sourceType") String sourceType,
                   @Param("targetDomain") String targetDomain);

    @Select("select * from knowledge_steward_tasks where id = #{id}")
    KnowledgeStewardTask findById(Long id);

    @Update("""
        update knowledge_steward_tasks
        set status = 'APPROVED',
            reviewed_by = #{reviewedBy},
            converted_article_id = #{convertedArticleId},
            before_title = #{beforeTitle},
            before_content = #{beforeContent},
            after_content = #{afterContent},
            created_new_article = #{createdNewArticle},
            reviewed_time = CURRENT_TIMESTAMP
        where id = #{id}
        """)
    void markApprovedWithSnapshot(@Param("id") Long id,
                                  @Param("reviewedBy") Long reviewedBy,
                                  @Param("convertedArticleId") Long convertedArticleId,
                                  @Param("beforeTitle") String beforeTitle,
                                  @Param("beforeContent") String beforeContent,
                                  @Param("afterContent") String afterContent,
                                  @Param("createdNewArticle") Boolean createdNewArticle);

    @Update("""
        update knowledge_steward_tasks
        set recommended_action = #{recommendedAction},
            target_domain = #{targetDomain},
            target_article_id = #{targetArticleId},
            target_article_title = #{targetArticleTitle},
            target_section = #{targetSection},
            domain_confidence = #{domainConfidence},
            coverage_confidence = #{coverageConfidence},
            source_quality = #{sourceQuality},
            duplicate_risk = #{duplicateRisk},
            trust_score = #{trustScore},
            trust_grade = #{trustGrade},
            verification_status = #{verificationStatus},
            auto_published = #{autoPublished},
            agent_trace_json = cast(#{agentTraceJson} as jsonb),
            evidence_urls = #{evidenceUrls},
            conflict_summary = #{conflictSummary},
            before_title = #{beforeTitle},
            before_content = #{beforeContent},
            after_content = #{afterContent},
            created_new_article = #{createdNewArticle},
            proposal_title = #{proposalTitle},
            proposal_content = #{proposalContent},
            reasoning = #{reasoning},
            warnings = #{warnings},
            status = #{status},
            reviewed_by = #{reviewedBy},
            converted_article_id = #{convertedArticleId},
            reviewed_time = #{reviewedTime}
        where id = #{id}
        """)
    void updateAgentEvaluation(KnowledgeStewardTask task);

    @Update("""
        update knowledge_steward_tasks
        set status = 'REJECTED',
            reviewed_by = #{reviewedBy},
            reviewed_time = CURRENT_TIMESTAMP
        where id = #{id}
        """)
    void markRejected(@Param("id") Long id,
                      @Param("reviewedBy") Long reviewedBy);

    @Update("""
        update knowledge_steward_tasks
        set status = 'ARCHIVED',
            reviewed_by = #{reviewedBy},
            reviewed_time = CURRENT_TIMESTAMP
        where id = #{id}
        """)
    void markArchived(@Param("id") Long id,
                      @Param("reviewedBy") Long reviewedBy);

    @Update("""
        update knowledge_steward_tasks
        set status = 'ROLLED_BACK',
            rolled_back_by = #{rolledBackBy},
            rolled_back_time = CURRENT_TIMESTAMP
        where id = #{id}
        """)
    void markRolledBack(@Param("id") Long id,
                        @Param("rolledBackBy") Long rolledBackBy);

    @Update("""
        update knowledge_steward_tasks
        set verification_status = 'FLAGGED_BY_FEEDBACK',
            warnings = #{warnings}
        where id = #{id}
        """)
    void flagNegativeFeedback(@Param("id") Long id,
                              @Param("warnings") String warnings);

    @Update("""
        update knowledge_steward_tasks
        set proposal_title = #{proposalTitle},
            proposal_content = #{proposalContent},
            target_domain = #{targetDomain},
            target_article_id = #{targetArticleId},
            target_article_title = #{targetArticleTitle},
            target_section = #{targetSection},
            recommended_action = #{recommendedAction},
            warnings = #{warnings}
        where id = #{id}
        """)
    void updateProposal(KnowledgeStewardTask task);

    @Select("select count(*) from knowledge_steward_tasks where status <> 'ARCHIVED'")
    Long countAllActive();

    @Select("select count(*) from knowledge_steward_tasks where status = #{status}")
    Long countByStatus(@Param("status") String status);

    @Select("select count(*) from knowledge_steward_tasks where auto_published = true and status = 'AUTO_PUBLISHED'")
    Long countAutoPublished();

    @Select("select round(avg(trust_score), 2) from knowledge_steward_tasks where status <> 'ARCHIVED' and trust_score is not null")
    BigDecimal averageTrustScore();
}
