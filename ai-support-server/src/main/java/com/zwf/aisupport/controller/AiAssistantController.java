package com.zwf.aisupport.controller;

import com.zwf.aisupport.common.result.Result;
import com.zwf.aisupport.dto.AiAskDTO;
import com.zwf.aisupport.dto.AiQuestionLogFeedbackDTO;
import com.zwf.aisupport.dto.KnowledgeArticleCreateDTO;
import com.zwf.aisupport.service.AiAssistantService;
import com.zwf.aisupport.vo.AiAnswerVO;
import com.zwf.aisupport.vo.AiQuestionLogVO;
import com.zwf.aisupport.vo.KnowledgeArticleVO;
import com.zwf.aisupport.vo.KnowledgeGapVO;
import com.zwf.aisupport.vo.PageVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/ai")
public class AiAssistantController {
    private final AiAssistantService aiAssistantService;

    public AiAssistantController(AiAssistantService aiAssistantService) {
        this.aiAssistantService = aiAssistantService;
    }

    @PostMapping("/ask")
    public Result<AiAnswerVO> ask(@Valid @RequestBody AiAskDTO aiAskDTO) {
        return Result.success(aiAssistantService.ask(aiAskDTO));
    }

    @PostMapping("/ask-with-file")
    public Result<AiAnswerVO> askWithFile(@RequestParam("question") String question,
                                          @RequestParam(value = "file", required = false) MultipartFile file) {
        return Result.success(aiAssistantService.askWithFile(question, file));
    }

    @GetMapping("/logs")
    public Result<PageVO<AiQuestionLogVO>> listAllQuestionLogs(@RequestParam(required = false) String keyword,
                                                               @RequestParam(required = false) String sourceType,
                                                               @RequestParam(required = false) String feedback,
                                                               @RequestParam(required = false) Integer page,
                                                               @RequestParam(required = false) Integer size) {
        return Result.success(aiAssistantService.listAllQuestionLogs(keyword, sourceType, feedback, page, size));
    }

    @DeleteMapping("/logs/{id}")
    public Result<Void> deleteQuestionLog(@PathVariable Long id) {
        aiAssistantService.deleteQuestionLog(id);
        return Result.success();
    }

    @PatchMapping("/logs/{id}/feedback")
    public Result<Void> submitQuestionLogFeedback(@PathVariable Long id,
                                                  @Valid @RequestBody AiQuestionLogFeedbackDTO feedbackDTO) {
        aiAssistantService.submitQuestionLogFeedback(id, feedbackDTO);
        return Result.success();
    }

    @GetMapping("/knowledge-gaps")
    public Result<PageVO<KnowledgeGapVO>> listKnowledgeGaps(@RequestParam(required = false) String keyword,
                                                            @RequestParam(required = false) String category,
                                                            @RequestParam(required = false) String status,
                                                            @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size) {
        return Result.success(aiAssistantService.listKnowledgeGaps(keyword, category, status, page, size));
    }

    @PostMapping("/knowledge-gaps/{logId}/article")
    public Result<KnowledgeArticleVO> createArticleFromKnowledgeGap(@PathVariable Long logId,
                                                                    @Valid @RequestBody KnowledgeArticleCreateDTO createDTO) {
        return Result.success(aiAssistantService.createArticleFromKnowledgeGap(logId, createDTO));
    }

    @DeleteMapping("/knowledge-gaps/{logId}")
    public Result<Void> deleteKnowledgeGap(@PathVariable Long logId) {
        aiAssistantService.deleteKnowledgeGap(logId);
        return Result.success();
    }
}
