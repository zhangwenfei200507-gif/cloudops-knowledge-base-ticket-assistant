package com.zwf.aisupport.controller;

import com.zwf.aisupport.common.result.Result;
import com.zwf.aisupport.dto.KnowledgeArticleCreateDTO;
import com.zwf.aisupport.dto.KnowledgeArticleUpdateDTO;
import com.zwf.aisupport.service.KnowledgeArticleService;
import com.zwf.aisupport.vo.KnowledgeArticleVO;
import com.zwf.aisupport.vo.PageVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/knowledge/articles")
public class KnowledgeArticleController {
    private final KnowledgeArticleService knowledgeArticleService;

    public KnowledgeArticleController(KnowledgeArticleService knowledgeArticleService) {
        this.knowledgeArticleService = knowledgeArticleService;
    }

    @PostMapping
    public Result<Void> create(@Valid @RequestBody KnowledgeArticleCreateDTO knowledgeArticleCreateDTO) {
        knowledgeArticleService.create(knowledgeArticleCreateDTO);
        return Result.success();
    }

    @PostMapping("/upload")
    public Result<KnowledgeArticleVO> upload(@RequestParam("file") MultipartFile file,
                                             @RequestParam(value = "category", required = false) String category,
                                             @RequestParam(value = "title", required = false) String title) {
        KnowledgeArticleVO article = knowledgeArticleService.upload(file, category, title);
        return Result.success(article);
    }

    @GetMapping
    public Result<PageVO<KnowledgeArticleVO>> listPublishedArticles(@RequestParam(required = false) String keyword,
                                                                    @RequestParam(required = false) String category,
                                                                    @RequestParam(required = false) String status,
                                                                    @RequestParam(required = false) Integer page,
                                                                    @RequestParam(required = false) Integer size) {
        return Result.success(knowledgeArticleService.listPublishedArticles(keyword, category, status, page, size));
    }
    @GetMapping("/search")
    public Result<List<KnowledgeArticleVO>> searchPublishedArticles(@RequestParam String keyword) {
        List<KnowledgeArticleVO> articles = knowledgeArticleService.searchPublishedArticles(keyword);
        return Result.success(articles);
    }
    @GetMapping("/{id}")
    public Result<KnowledgeArticleVO> getDetail(@PathVariable Long id) {
        KnowledgeArticleVO article = knowledgeArticleService.getDetail(id);
        return Result.success(article);
    }
    @PutMapping("/{id}")
    public Result<KnowledgeArticleVO> update(@PathVariable Long id,
                                             @Valid @RequestBody KnowledgeArticleUpdateDTO updateDTO) {
        KnowledgeArticleVO article = knowledgeArticleService.update(id, updateDTO);
        return Result.success(article);
    }

    @PatchMapping("/{id}/archive")
    public Result<Void> archive(@PathVariable Long id) {
        knowledgeArticleService.archive(id);
        return Result.success();
    }
}
