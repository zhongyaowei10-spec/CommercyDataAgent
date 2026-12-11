package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.vo.agent.*;
import com.commerce.dataagent.service.agent.AgentConversationService;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/agent/conversations")
class AgentConversationController {
    private final AgentConversationService conversations;
    AgentConversationController(AgentConversationService conversations) { this.conversations = conversations; }
    @PostMapping
    AgentConversationVO start(@RequestBody(required=false) AgentStartRequest request) { return conversations.start(request); }
    @GetMapping
    List<AgentConversationVO> list() { return conversations.list(); }
    @GetMapping("/{id}")
    AgentConversationVO detail(@PathVariable long id) { return conversations.detail(id); }
    @PostMapping("/{id}/turns")
    AgentTurnVO ask(@PathVariable long id, @RequestBody AgentTurnRequest request) { return conversations.ask(id, request); }
    @PostMapping("/{id}/turns/{turnId}/retry")
    AgentTurnVO retry(@PathVariable long id, @PathVariable long turnId) { return conversations.retry(id, turnId); }
}
