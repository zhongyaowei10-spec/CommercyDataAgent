package com.commerce.dataagent.service.sql;
import com.commerce.dataagent.integration.query.ReadOnlyQueryClient;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.security.AnalyticsPermissions;
import java.time.Clock;
import java.util.Map;
import org.springframework.stereotype.Service;
/** 管理目录准备与执行能力开关；不属于生成 Agent。 */
@Service
public class SqlCapabilityService {
    private final SqlCatalogService catalogs;private final SqlIndexService indexes;private final AnalyticsMapper analytics;
    private final SqlCatalogMapper catalogMapper;private final ReadOnlyQueryClient client;private final Clock clock;
    public SqlCapabilityService(SqlCatalogService catalogs,SqlIndexService indexes,AnalyticsMapper analytics,SqlCatalogMapper catalogMapper,ReadOnlyQueryClient client,Clock clock) {
        this.catalogs=catalogs;this.indexes=indexes;this.analytics=analytics;this.catalogMapper=catalogMapper;this.client=client;this.clock=clock;
    }
    /** 模式能力查询：判断独立只读执行器是否启用，不触发索引构建或 SQL 执行。 */
    public boolean enabled() { return client.available(); }
    /** SQL 状态读取：返回启用状态、目录索引就绪情况及业务时刻，供界面决定可用入口。 */
    public Map<String,Object> status() {
        AnalyticsPermissions.requireOperatorOrAdmin();
        try { return Map.of("enabled",enabled(),"ready",indexes.ready(catalogs.snapshot(analytics.activeVersion())),"asOf",clock.instant().toString()); }
        catch (RuntimeException notReady) { return Map.of("enabled",enabled(),"ready",false,"asOf",clock.instant().toString()); }
    }
    /** 索引准备入口：显式准备当前生效规则绑定的 SQL 目录索引，普通提问不隐式构建。 */
    public void prepareActive() { indexes.prepare(analytics.activeVersion()); }
    /** 发布准备：为候选绑定当前兼容目录并准备索引，验证通过前不切换正式生效指针。 */
    public void prepareRelease(String candidate,String current) {
        catalogMapper.bind(candidate,current);indexes.prepare(candidate);
    }
    /** 发布复核仅访问本地目录与向量摘要，可在短事务中执行。 */
    public com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot verifyRelease(String version) {
        com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot snapshot=catalogs.snapshot(version);
        catalogs.verifyPhysical(snapshot); indexes.verifyIntegrity(snapshot); return snapshot;
    }

}
