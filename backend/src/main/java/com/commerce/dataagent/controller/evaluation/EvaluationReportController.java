package com.commerce.dataagent.controller.evaluation;

import com.commerce.dataagent.domain.vo.evaluation.EvaluationReportComparisonVO;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationReportVO;
import com.commerce.dataagent.service.evaluation.EvaluationReportService;
import org.springframework.web.bind.annotation.*;

/** 管理员逐题报告与批次对比入口；自动差值仅在同口径可比批次返回。 */
@RestController
@RequestMapping("/api/admin/evaluation")
public class EvaluationReportController {
    private final EvaluationReportService reports;

    public EvaluationReportController(EvaluationReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/runs/{id}/report")
    public EvaluationReportVO report(@PathVariable long id) {
        return reports.report(id);
    }

    @GetMapping("/reports/compare")
    public EvaluationReportComparisonVO compare(@RequestParam long base, @RequestParam long target) {
        return reports.compare(base, target);
    }
}
