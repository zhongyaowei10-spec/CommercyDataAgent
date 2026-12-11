package com.commerce.dataagent.service.health;

import com.commerce.dataagent.domain.dto.DependencyStatus;
import com.commerce.dataagent.integration.vector.MilvusHealthClient;
import com.commerce.dataagent.mapper.DatabaseHealthMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 用本地 HTTP 服务固定探测契约，确保拆分集成层后可用性、失败和中断处理保持一致。
 */
class DependencyHealthServiceTest {
    private final DatabaseHealthMapper database = mock(DatabaseHealthMapper.class);
    private HttpServer server;
    private URI healthUrl;
    private int responseStatus;

    @BeforeEach
    void startHealthEndpoint() throws IOException {
        responseStatus = 200;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/healthz", exchange -> {
            exchange.sendResponseHeaders(responseStatus, -1);
            exchange.close();
        });
        server.start();
        healthUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/healthz");
        when(database.ping()).thenReturn(1);
    }

    @AfterEach
    void stopHealthEndpoint() {
        server.stop(0);
    }

    @Test
    void reportsBothDependenciesUpForSuccessfulProbes() {
        DependencyStatus status = new DependencyHealthService(database, new MilvusHealthClient(healthUrl)).check();

        assertTrue(status.mysqlUp());
        assertTrue(status.milvusUp());
    }

    @Test
    void reportsOnlyMilvusDownForNon200Response() {
        responseStatus = 503;

        DependencyStatus status = new DependencyHealthService(database, new MilvusHealthClient(healthUrl)).check();

        assertTrue(status.mysqlUp());
        assertFalse(status.milvusUp());
    }

    @Test
    void reportsOnlyMySqlDownWhenDatabaseProbeFails() {
        when(database.ping()).thenThrow(new DataAccessResourceFailureException("database unavailable"));

        DependencyStatus status = new DependencyHealthService(database, new MilvusHealthClient(healthUrl)).check();

        assertFalse(status.mysqlUp());
        assertTrue(status.milvusUp());
    }

    @Test
    void reportsMilvusDownWhenConnectionFails() {
        server.stop(0);

        DependencyStatus status = new DependencyHealthService(database, new MilvusHealthClient(healthUrl)).check();

        assertTrue(status.mysqlUp());
        assertFalse(status.milvusUp());
    }

    @Test
    void preservesInterruptFlagWhenProbeIsInterrupted() {
        DependencyHealthService service = new DependencyHealthService(database, new MilvusHealthClient(healthUrl));
        Thread.currentThread().interrupt();
        try {
            assertFalse(service.check().milvusUp());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            // 清理测试线程状态，避免影响同一线程执行的其他测试。
            Thread.interrupted();
        }
    }
}
