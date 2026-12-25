package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.DependencyStatus;
import com.commerce.dataagent.domain.vo.DependencyHealthVO;
import com.commerce.dataagent.service.health.DependencyHealthService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class DependencyHealthController {

    private final DependencyHealthService dependencies;

    DependencyHealthController(DependencyHealthService dependencies) {
        this.dependencies = dependencies;
    }

    @GetMapping("/api/health")
    ResponseEntity<DependencyHealthVO> health() {
        DependencyStatus status = dependencies.check();
        return ResponseEntity.status(status.healthy() ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .body(new DependencyHealthVO(status.postgresql(),status.pgvector(),status.knowledge(),status.embedding(),status.worker()));
    }
}
