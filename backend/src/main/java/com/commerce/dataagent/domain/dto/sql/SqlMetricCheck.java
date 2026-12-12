package com.commerce.dataagent.domain.dto.sql;

import java.time.Instant;
import lombok.Data;

@Data
public class SqlMetricCheck {
    private String column;
    private String metric;
    private Instant start;
    private Instant end;
    private Long skuId;
    private Long categoryId;
    private String groupBy="TOTAL";
}
