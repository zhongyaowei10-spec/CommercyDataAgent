package com.commerce.dataagent.config;

import io.milvus.client.MilvusServiceClient;
import io.milvus.param.ConnectParam;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class KnowledgeIndexConfiguration {
    @Bean(destroyMethod = "close")
    MilvusServiceClient knowledgeMilvusClient(@Value("${commerce.milvus.host:127.0.0.1}") String host,
                                             @Value("${commerce.milvus.port:19530}") int port) {
        ConnectParam connection = ConnectParam.newBuilder().withHost(host).withPort(port)
                .withConnectTimeout(3, TimeUnit.SECONDS).withRpcDeadline(10, TimeUnit.SECONDS).build();
        return new MilvusServiceClient(connection);
    }
}
