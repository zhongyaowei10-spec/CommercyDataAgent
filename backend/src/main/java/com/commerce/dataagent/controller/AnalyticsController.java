package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.vo.AnalyticsBucketVO;
import com.commerce.dataagent.domain.vo.AnalyticsDashboardVO;
import com.commerce.dataagent.domain.vo.AnalyticsDetailsVO;
import com.commerce.dataagent.domain.vo.AnalyticsFieldVO;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/analytics")
class AnalyticsController {
    private final AnalyticsService analytics;

    AnalyticsController(AnalyticsService analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/dashboard")
    AnalyticsDashboardVO dashboard(@ModelAttribute AnalyticsQuery query) {
        return analytics.query(query);
    }

    @GetMapping("/details")
    AnalyticsDetailsVO details(@ModelAttribute AnalyticsQuery query) {
        return analytics.details(query);
    }

    @GetMapping("/fields")
    List<AnalyticsFieldVO> fields() {
        return analytics.fields();
    }

    @GetMapping("/options")
    Map<String, List<AnalyticsBucketVO>> options() {
        return analytics.options();
    }
}
