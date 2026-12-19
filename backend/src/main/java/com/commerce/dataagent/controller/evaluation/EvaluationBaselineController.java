package com.commerce.dataagent.controller.evaluation;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationBaselineActionRequest;
import com.commerce.dataagent.service.evaluation.EvaluationBaselineRegistryService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 隔离集合准备和显式登记，不修改线上生效指针。 */
@RestController
@RequestMapping("/api/admin/evaluation/baselines")
public class EvaluationBaselineController {
    private final EvaluationBaselineRegistryService registry;
    public EvaluationBaselineController(EvaluationBaselineRegistryService registry) { this.registry=registry; }

    @PostMapping("/{id}/prepare-indexes")
    public Map<String,String> prepare(@PathVariable String id,@RequestBody EvaluationBaselineActionRequest request) {
        return invoke(() -> registry.prepareIndexes(id,request.getRuleVersion()));
    }

    @PostMapping("/{id}/register")
    public Map<String,String> register(@PathVariable String id,@RequestBody EvaluationBaselineActionRequest request) {
        return invoke(() -> registry.register(id,request.getExpectedHash()));
    }

    private Map<String,String> invoke(java.util.function.Supplier<Map<String,String>> action) {
        try {
            return action.get();
        } catch (IllegalArgumentException invalid) {
            throw com.commerce.dataagent.exception.EvaluationFailure.invalid(java.util.List.of(
                    new com.commerce.dataagent.domain.vo.evaluation.EvaluationValidationIssue(
                            "baseline","INVALID","基线标识或参数无效，请核对服务端配置。")));
        } catch (IllegalStateException unavailable) {
            throw com.commerce.dataagent.exception.AnalyticsFailure.unavailable(
                    "隔离基线未就绪或指纹已变化，请核对配置和快照。");
        }
    }
}
