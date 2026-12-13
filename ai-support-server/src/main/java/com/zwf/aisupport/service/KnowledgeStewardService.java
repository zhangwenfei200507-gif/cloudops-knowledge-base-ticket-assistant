package com.zwf.aisupport.service;

import com.zwf.aisupport.entity.AiQuestionLog;
import com.zwf.aisupport.vo.AiAnswerVO;
import com.zwf.aisupport.vo.KnowledgeArticleVO;
import com.zwf.aisupport.vo.KnowledgeStewardRunVO;
import com.zwf.aisupport.vo.KnowledgeStewardSummaryVO;
import com.zwf.aisupport.vo.KnowledgeStewardTaskVO;
import com.zwf.aisupport.vo.PageVO;

public interface KnowledgeStewardService {
    KnowledgeStewardRunVO run(Integer limit);

    KnowledgeStewardRunVO runAutonomousSweep();

    default void curateAnswerLogAsync(AiQuestionLog questionLog, AiAnswerVO answer, Long userId) {
    }

    default void onQuestionLogFeedback(AiQuestionLog questionLog) {
    }

    KnowledgeStewardTaskVO curateQuestionLog(Long questionLogId);

    KnowledgeStewardTaskVO reverify(Long id);

    KnowledgeStewardTaskVO rollback(Long id);

    KnowledgeStewardSummaryVO getSummary();

    PageVO<KnowledgeStewardTaskVO> listTasks(String keyword,
                                             String status,
                                             String sourceType,
                                             String targetDomain,
                                             Integer page,
                                             Integer size);

    KnowledgeStewardTaskVO updateTask(Long id, KnowledgeStewardTaskVO updateVO);

    KnowledgeArticleVO approve(Long id);

    void reject(Long id);

    void archive(Long id);
}
