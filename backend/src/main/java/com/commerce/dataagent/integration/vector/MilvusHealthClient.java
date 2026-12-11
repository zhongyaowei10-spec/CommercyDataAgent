package com.commerce.dataagent.integration.vector;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URI;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Milvus HTTP 健康探测；连接或请求失败时返回不可用，供业务服务汇总状态。 */
@Component
public class MilvusHealthClient {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final HttpRequest request;

    public MilvusHealthClient(
            @Value("${commerce.milvus.health-url:http://localhost:9091/healthz}") URI healthUrl) {
        this.request = HttpRequest.newBuilder(healthUrl).timeout(Duration.ofSeconds(3)).GET().build();
    }

    public boolean isReachable() {
        try {
            return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException ignored) {
            return false;
        }
    }
}
