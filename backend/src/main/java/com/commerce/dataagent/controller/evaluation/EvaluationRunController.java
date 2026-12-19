package com.commerce.dataagent.controller.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunStartRequest;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationRunVO;
import com.commerce.dataagent.service.evaluation.EvaluationRunService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** 管理员评测任务入口；权限和状态校验由服务统一执行。 */
@RestController
@RequestMapping("/api/admin/evaluation/runs")
public class EvaluationRunController {
    private final EvaluationRunService runs;

    public EvaluationRunController(EvaluationRunService runs) {
        this.runs = runs;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public EvaluationRunVO create(@RequestBody EvaluationRunStartRequest request) {
        return runs.create(request);
    }

    @GetMapping
    public List<EvaluationRunVO> list(@RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return runs.list(limit, offset);
    }

    @GetMapping("/{id}")
    public EvaluationRunVO read(@PathVariable long id) {
        return runs.read(id);
    }

    @PostMapping("/{id}/cancel")
    public EvaluationRunVO cancel(@PathVariable long id) {
        return runs.cancel(id);
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public EvaluationRunVO retry(@PathVariable long id) {
        return runs.retry(id);
    }

    @PostMapping("/{id}/rescore")
    public EvaluationRunVO rescore(@PathVariable long id) {
        return runs.rescore(id);
    }
}
