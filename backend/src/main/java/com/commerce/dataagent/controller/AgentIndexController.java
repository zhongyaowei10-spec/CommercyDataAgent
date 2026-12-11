package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.agent.AgentTurnRequest;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.service.agent.AgentIndexService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/knowledge")
class AgentIndexController {
    private final AgentIndexService index;
    AgentIndexController(AgentIndexService index) { this.index = index; }
    @PostMapping("/active-index")
    Map<String, Object> prepareActive() { return index.prepareActive(); }
    @PostMapping("/builds/{version}/trial")
    AgentTurnVO trial(@PathVariable String version, @RequestBody AgentTurnRequest request) { return index.trial(version, request); }
}
