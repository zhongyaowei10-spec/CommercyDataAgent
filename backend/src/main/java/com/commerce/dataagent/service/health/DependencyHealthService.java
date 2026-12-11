package com.commerce.dataagent.service.health;

import com.commerce.dataagent.domain.dto.DependencyStatus;
import com.commerce.dataagent.integration.vector.MilvusHealthClient;
import com.commerce.dataagent.mapper.DatabaseHealthMapper;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/** 汇总数据库与向量服务的可用状态。 */
@Service
public class DependencyHealthService {

    private final DatabaseHealthMapper database;
    private final MilvusHealthClient milvus;

    DependencyHealthService(DatabaseHealthMapper database, MilvusHealthClient milvus) {
        this.database = database;
        this.milvus = milvus;
    }

    public DependencyStatus check() {
        return new DependencyStatus(mysqlReachable(), milvus.isReachable());
    }

    private boolean mysqlReachable() {
        try {
            return database.ping() == 1;
        } catch (DataAccessException ignored) {
            return false;
        }
    }
}
