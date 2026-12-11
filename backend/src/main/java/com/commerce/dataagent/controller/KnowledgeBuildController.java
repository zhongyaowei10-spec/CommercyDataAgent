package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.KnowledgeRevision;
import com.commerce.dataagent.domain.dto.KnowledgeSearchRequest;
import com.commerce.dataagent.domain.vo.KnowledgeBuildVO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.domain.vo.ReleaseActivationVO;
import com.commerce.dataagent.service.knowledge.KnowledgeBuildService;
import com.commerce.dataagent.service.knowledge.ReleaseActivationService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/knowledge")
class KnowledgeBuildController {
    private final KnowledgeBuildService builds;
    private final ReleaseActivationService activations;

    KnowledgeBuildController(KnowledgeBuildService builds, ReleaseActivationService activations) {
        this.builds = builds;
        this.activations = activations;
    }

    @PostMapping("/drafts/{id}/builds")
    @ResponseStatus(HttpStatus.ACCEPTED)
    KnowledgeBuildVO submit(@PathVariable long id, @RequestBody KnowledgeRevision revision) {
        return builds.submit(id, revision.getRevision());
    }

    @GetMapping("/builds")
    List<KnowledgeBuildVO> list() {
        return builds.list();
    }

    @GetMapping("/builds/{version}")
    KnowledgeBuildVO read(@PathVariable String version) {
        return builds.read(version);
    }

    @PostMapping("/builds/{version}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    KnowledgeBuildVO retry(@PathVariable String version) {
        return builds.retry(version);
    }

    @PostMapping("/builds/{version}/activate")
    ReleaseActivationVO activate(@PathVariable String version) {
        return activations.activate(version);
    }

    @PostMapping("/builds/{version}/search")
    List<KnowledgeSearchVO> search(@PathVariable String version, @RequestBody KnowledgeSearchRequest request) {
        return builds.search(version, request);
    }
}
