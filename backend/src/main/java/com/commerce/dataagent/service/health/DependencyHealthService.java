package com.commerce.dataagent.service.health;

import com.commerce.dataagent.domain.dto.DependencyStatus;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.DatabaseHealthMapper;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 仅探测本地 PG 和能力配置，不因可选 Worker 或模型缺失阻止商城使用。 */
@Service
public class DependencyHealthService {
    private final DatabaseHealthMapper database;
    private final AnalyticsMapper analytics;
    private final KnowledgeMapper knowledge;
    private final KnowledgeVectorIndex vectors;
    private final boolean worker;
    public DependencyHealthService(DatabaseHealthMapper database,AnalyticsMapper analytics,KnowledgeMapper knowledge,
            KnowledgeVectorIndex vectors,@Value("${commerce.evaluation.worker.enabled:false}") boolean worker) {
        this.database=database;this.analytics=analytics;this.knowledge=knowledge;this.vectors=vectors;this.worker=worker;
    }
    public DependencyStatus check() {
        String workerState=worker?"CONFIGURED":"DISABLED";
        String embedding=vectors.configured()?"READY":"NOT_CONFIGURED";
        try {
            if(database.ping()!=1) { return new DependencyStatus("DOWN","DOWN","UNAVAILABLE",embedding,workerState); }
            if(!"0.8.7".equals(database.vectorVersion())) { return new DependencyStatus("UP","DOWN","UNAVAILABLE",embedding,workerState); }
            String pgvector=vectors.prepared()?"READY":"NOT_PREPARED";
            String version=analytics.activeVersion();
            String status="NOT_PUBLISHED";
            if(version!=null) {
                KnowledgeBuildPO indexed=knowledge.releaseIndex(version,vectors.modelId(),vectors.dimensions(),vectors.spaceId());
                if(indexed==null || !"INDEXED".equals(indexed.getStatus()) || !vectors.spaceId().equals(indexed.getSpaceId())) {
                    indexed=knowledge.build(version);
                }
                status=indexed!=null && "INDEXED".equals(indexed.getStatus()) && vectors.spaceId().equals(indexed.getSpaceId())?"READY":"NOT_INDEXED";
            }
            return new DependencyStatus("UP",pgvector,status,embedding,workerState);
        } catch(org.springframework.dao.DataAccessException unavailable) {
            return new DependencyStatus("DOWN","DOWN","UNAVAILABLE",embedding,workerState);
        } catch(RuntimeException invalidConfiguration) {
            return new DependencyStatus("UP","NOT_PREPARED","UNAVAILABLE",embedding,workerState);
        }
    }
}
