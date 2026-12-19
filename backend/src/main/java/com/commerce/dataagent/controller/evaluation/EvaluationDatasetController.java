package com.commerce.dataagent.controller.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.service.evaluation.EvaluationDatasetService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** 管理员评测标准入口，权限和业务规则由服务统一执行。 */
@RestController
@RequestMapping("/api/admin/evaluation")
public class EvaluationDatasetController {
    private final EvaluationDatasetService service;

    public EvaluationDatasetController(EvaluationDatasetService service) {
        this.service = service;
    }

    @GetMapping("/datasets")
    public List<EvaluationDatasetVO> list(@RequestParam(defaultValue="20") int limit, @RequestParam(defaultValue="0") int offset) {
        return service.list(limit, offset);
    }

    @PostMapping("/datasets")
    @ResponseStatus(HttpStatus.CREATED)
    public EvaluationVersionVO create(@RequestBody EvaluationDatasetRequest request) {
        return service.create(request);
    }

    @GetMapping("/datasets/{id}/versions")
    public List<EvaluationVersionVO> versions(@PathVariable long id) {
        return service.versions(id);
    }

    @GetMapping("/versions/{id}")
    public EvaluationVersionVO read(@PathVariable long id) {
        return service.read(id);
    }

    @PostMapping("/versions/{id}/validate")
    public EvaluationValidationVO validate(@PathVariable long id) {
        return service.validate(id);
    }

    @PostMapping("/versions/{id}/import-preflight")
    public EvaluationValidationVO preflight(@PathVariable long id, @RequestBody EvaluationImportRequest request) {
        return service.preflight(id, request);
    }

    @PostMapping("/versions/{id}/import")
    public EvaluationVersionVO importCases(@PathVariable long id, @RequestBody EvaluationImportRequest request) {
        return service.importCases(id, request);
    }

    @PutMapping("/versions/{id}/cases/{key}")
    public EvaluationVersionVO save(@PathVariable long id, @PathVariable String key, @RequestBody EvaluationCaseMutationRequest request) {
        return service.saveCase(id, key, request);
    }

    @DeleteMapping("/versions/{id}/cases/{key}")
    public EvaluationVersionVO deleteCase(@PathVariable long id, @PathVariable String key, @RequestHeader("If-Match") String hash) {
        return service.deleteCase(id, key, hash);
    }

    @DeleteMapping("/versions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id, @RequestHeader("If-Match") String hash) {
        service.deleteDraft(id, hash);
    }

    @PostMapping("/versions/{id}/publish")
    public EvaluationVersionVO publish(@PathVariable long id, @RequestBody EvaluationVersionActionRequest request) {
        return service.publish(id, request);
    }

    @PostMapping("/versions/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public EvaluationVersionVO copy(@PathVariable long id, @RequestBody EvaluationVersionActionRequest request) {
        return service.copy(id, request);
    }
}
