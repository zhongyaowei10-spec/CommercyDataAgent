package com.commerce.dataagent.domain.dto.sql;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 模型只返回候选SQL和明确的计算条件，不能决定授权。 */
@Data
public class SqlCandidate {
    private String route;
    private String sql;
    private List<Object> parameters=new ArrayList<>();
    private String calculation;
    private String message;
    private String context;
    private List<SqlMetricCheck> metricChecks=new ArrayList<>();
    private List<SqlColumn> columns=new ArrayList<>();
}
