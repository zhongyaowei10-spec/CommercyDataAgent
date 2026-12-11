package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.KnowledgeEntryRequest;
import com.commerce.dataagent.domain.dto.KnowledgeRuleRequest;
import com.commerce.dataagent.domain.vo.KnowledgeDraftVO;
import com.commerce.dataagent.domain.vo.KnowledgePreviewVO;
import com.commerce.dataagent.service.knowledge.KnowledgeDraftService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/knowledge/drafts")
class KnowledgeController {
    private final KnowledgeDraftService drafts;

    KnowledgeController(KnowledgeDraftService drafts) {
        this.drafts = drafts;
    }

    @GetMapping
    List<KnowledgeDraftVO> list() {
        return drafts.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    KnowledgeDraftVO create() {
        return drafts.create();
    }

    @GetMapping("/{id}")
    KnowledgeDraftVO read(@PathVariable long id) {
        return drafts.read(id);
    }

    @PostMapping("/{id}/entries")
    KnowledgeDraftVO entry(@PathVariable long id, @RequestBody KnowledgeEntryRequest request) {
        return drafts.saveEntry(id, request);
    }

    @PostMapping("/{id}/rules")
    KnowledgeDraftVO rule(@PathVariable long id, @RequestBody KnowledgeRuleRequest request) {
        return drafts.saveRule(id, request);
    }

    @PostMapping("/{id}/validate")
    Map<String, String> validate(@PathVariable long id) {
        drafts.validate(id);
        return Map.of("status", "VALID");
    }

    @PostMapping("/{id}/preview")
    KnowledgePreviewVO preview(@PathVariable long id, @RequestBody AnalyticsQuery query) {
        return drafts.preview(id, query);
    }
}
