package com.commerce.dataagent.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 构建任务沿用现有调度，不再创建外部向量服务客户端。 */
@Configuration(proxyBeanMethods=false)
@EnableScheduling
class KnowledgeIndexConfiguration { }
