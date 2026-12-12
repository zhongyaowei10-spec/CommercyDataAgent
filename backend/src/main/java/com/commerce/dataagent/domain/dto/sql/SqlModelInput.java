package com.commerce.dataagent.domain.dto.sql;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record SqlModelInput(String question,Instant asOf,Map<String,Object> context,
        SqlCatalogSnapshot catalog,List<String> knowledge,int timeoutSeconds) { }
