package com.commerce.dataagent.integration.evaluation;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 仅服务端配置可声明数据源，秘密字段不生成 toString。 */
@Component
@ConfigurationProperties("commerce.evaluation")
@Getter @Setter
public class EvaluationRegistryProperties {
    private Map<String,Baseline> baselines = new LinkedHashMap<>();

    @Getter @Setter
    public static class Baseline {
        private String metadataUrl;
        private String metadataUsername;
        private String metadataPassword;
        private String queryUrl;
        private String queryUsername;
        private String queryPassword;
        private String manifestHash;
        private String schemaVersion;
        private String database;
        private String factsSchema="evaluation_facts";
        private String querySchema="evaluation_query";
        private String seedVersion="golden-pg-v1";
        private String referenceUrl;
        private String referenceUsername="commerce_reference";
        private String referencePassword;
    }
}
