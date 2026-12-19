package com.commerce.dataagent.domain.dto.evaluation;
import java.util.List;
import java.util.ArrayList;
import lombok.Data;

@Data
public class EvaluationRetrievalTrace {
    private String status = "SUCCESS";
    private String errorCode;
    private String domain;
    private String phase;
    private String source;
    private String query;
    private int requestedK;
    private List<EvaluationRetrievedHit> hits = new ArrayList<>();
}
