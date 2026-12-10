package com.commerce.dataagent.service;

import com.commerce.dataagent.domain.dto.DependencyStatus;
import com.commerce.dataagent.mapper.DatabaseHealthMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class DependencyHealthService {

    private final DatabaseHealthMapper database;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final HttpRequest milvusRequest;

    DependencyHealthService(DatabaseHealthMapper database,
                            @Value("${commerce.milvus.health-url:http://localhost:9091/healthz}") URI milvusHealthUrl) {
        this.database = database;
        this.milvusRequest = HttpRequest.newBuilder(milvusHealthUrl)
                .timeout(Duration.ofSeconds(3)).GET().build();
    }

    public DependencyStatus check() {
        return new DependencyStatus(mysqlReachable(), milvusReachable());
    }

    private boolean mysqlReachable() {
        try {
            return database.ping() == 1;
        } catch (DataAccessException ignored) {
            return false;
        }
    }

    private boolean milvusReachable() {
        try {
            return http.send(milvusRequest, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException ignored) {
            return false;
        }
    }
}
