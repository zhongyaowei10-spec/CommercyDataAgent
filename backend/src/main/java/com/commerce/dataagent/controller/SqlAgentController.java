package com.commerce.dataagent.controller;

import com.commerce.dataagent.service.sql.SqlCapabilityService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** SQL模式沿用已有会话入口，仅增加状态与管理员索引准备操作。 */
@RestController
@RequestMapping("/api/admin/agent/sql")
public class SqlAgentController {
    private final SqlCapabilityService service;
    public SqlAgentController(SqlCapabilityService service) { this.service=service; }
    @GetMapping("/status") public Map<String,Object> status() { return service.status(); }
    @PostMapping("/prepare-index") public Map<String,String> prepare() { service.prepareActive();return Map.of("status","INDEXED"); }
}
