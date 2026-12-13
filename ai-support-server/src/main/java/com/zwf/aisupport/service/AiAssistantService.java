package com.zwf.aisupport.service;

import com.zwf.aisupport.dto.AiAskDTO;
import com.zwf.aisupport.dto.AiQuestionLogFeedbackDTO;
import com.zwf.aisupport.dto.KnowledgeArticleCreateDTO;
import com.zwf.aisupport.vo.AiAnswerVO;
import com.zwf.aisupport.vo.AiQuestionLogVO;
import com.zwf.aisupport.vo.KnowledgeArticleVO;
import com.zwf.aisupport.vo.KnowledgeGapVO;
import com.zwf.aisupport.vo.PageVO;
import org.springframework.web.multipart.MultipartFile;

public interface AiAssistantService {
    AiAnswerVO ask(AiAskDTO aiAskDTO);

    AiAnswerVO askWithFile(String question, MultipartFile file);

    PageVO<AiQuestionLogVO> listAllQuestionLogs(String keyword, String sourceType, String feedback, Integer page, Integer size);

    void deleteQuestionLog(Long id);

    void submitQuestionLogFeedback(Long id, AiQuestionLogFeedbackDTO feedbackDTO);

    PageVO<KnowledgeGapVO> listKnowledgeGaps(String keyword, String category, String status, Integer page, Integer size);

    KnowledgeArticleVO createArticleFromKnowledgeGap(Long logId, KnowledgeArticleCreateDTO createDTO);

    void deleteKnowledgeGap(Long logId);
}
