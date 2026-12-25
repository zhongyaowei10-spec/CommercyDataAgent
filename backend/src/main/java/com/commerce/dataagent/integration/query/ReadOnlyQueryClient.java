package com.commerce.dataagent.integration.query;

import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.exception.SqlQueryFailure;
import com.commerce.dataagent.integration.SqlDeadline;
import com.commerce.dataagent.mapper.query.ReadOnlyQueryMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.executor.resultset.ResultSetHandler;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.session.*;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 独立受限 MyBatis 会话，每次请求关闭物理连接，绝不借用应用写连接。 */
@Component
public class ReadOnlyQueryClient {
    private final boolean enabled;
    private final String url;
    private final String username;
    private final String password;
    private final Semaphore permits=new Semaphore(4);
    public ReadOnlyQueryClient(@Value("${commerce.sql.enabled:false}") boolean enabled,
            @Value("${commerce.sql.url:}") String url,@Value("${commerce.sql.username:}") String username,
            @Value("${commerce.sql.password:}") String password,@Value("${spring.datasource.username:}") String writer) {
        this.enabled=enabled; this.url=url; this.username=username; this.password=password;
        if (enabled && (!url.startsWith("jdbc:postgresql://") || username.isBlank() || password.isBlank()
                || username.equalsIgnoreCase(writer) || username.equalsIgnoreCase("postgres"))) {
            throw new IllegalStateException("SQL通道必须配置独立只读PostgreSQL凭据。");
        }
    }
    public boolean available() { return enabled; }
    public SqlResult execute(ValidatedSql query) { return execute(query,9000); }
    public SqlResult execute(ValidatedSql query,long budgetMillis) {
        if (!enabled) { throw new IllegalStateException("SQL问数尚未启用。"); }
        if (budgetMillis<=0 || budgetMillis>45000) { throw new IllegalStateException("查询预算无效。"); }
        if (query.database()==null || query.database().isBlank() || !"POSTGRESQL".equals(query.dialect())
                || !"PG-SQL-1".equals(query.queryContractVersion()) || !query.schema().matches("[a-z_][a-z0-9_]{0,62}")) {
            throw new SqlQueryFailure("QUERY_CATALOG_MISMATCH");
        }
        checkParameters(query.parameters());
        long timeout=SqlDeadline.remaining(Math.min(5000,budgetMillis));
        if (!permits.tryAcquire()) { throw new IllegalStateException("SQL查询繁忙。"); }
        long started=System.nanoTime(); Instant executed=Instant.now();
        AtomicReference<Connection> active=new AtomicReference<>(); AtomicBoolean expired=new AtomicBoolean();
        ScheduledFuture<?> deadline=null;
        try {
            deadline=SqlDeadline.cancelAfter(timeout,()->{
                expired.set(true);
                Connection connection=active.get();
                if (connection!=null) {
                    try { connection.abort(Runnable::run); } catch (SQLException ignored) { /* 会话随后关闭。 */ }
                }
            });
            ResultCollector collector=new ResultCollector();
            // PG 驱动连接超时以秒为单位。请求级会话避免并发修改共享 DataSource 属性。
            long connectSeconds=Math.max(1,Math.min(3,(timeout+999)/1000));
            String boundedUrl=url+(url.contains("?")?"&":"?")+"connectTimeout="+connectSeconds+"&socketTimeout=6&ApplicationName=commerce-agent-query";
            UnpooledDataSource source=new UnpooledDataSource("org.postgresql.Driver",boundedUrl,username,password);
            Configuration configuration=new Configuration(new Environment("agent-readonly",new JdbcTransactionFactory(),source));
            configuration.setCallSettersOnNulls(true);
            configuration.setReturnInstanceForEmptyRow(true);
            configuration.setDefaultStatementTimeout(Math.max(1,(int)((timeout+999)/1000)));
            configuration.addMapper(ReadOnlyQueryMapper.class);
            configuration.addInterceptor(collector);
            try (SqlSession session=new SqlSessionFactoryBuilder().build(configuration).openSession()) {
                Connection connection=session.getConnection(); active.set(connection);
                if (expired.get()) { throw new SqlQueryFailure("QUERY_TIMEOUT"); }
                connection.setReadOnly(true);
                connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                ReadOnlyQueryMapper mapper=session.getMapper(ReadOnlyQueryMapper.class);
                Map<String,Object> identity=mapper.identity();
                if (!query.database().equals(identity.get("database"))) { throw new SqlQueryFailure("QUERY_CATALOG_MISMATCH"); }
                if (!username.equals(identity.get("username")) || !Boolean.FALSE.equals(identity.get("privileged"))
                        || mapper.unsafePrivileges(query.schema())) { throw new SqlQueryFailure("QUERY_PERMISSION_DENIED"); }
                long remaining=timeout-(System.nanoTime()-started)/1_000_000;
                if (remaining<=0 || expired.get()) { throw new SqlQueryFailure("QUERY_TIMEOUT"); }
                mapper.settings("pg_catalog,"+query.schema(),Long.toString(remaining));
                collector.capture=true;
                mapper.query(query,context->collector.row(context));
                if (expired.get()) { throw new SqlQueryFailure("QUERY_TIMEOUT"); }
                return new SqlResult(List.copyOf(collector.columns),List.copyOf(collector.rows),collector.truncated,
                        executed,(System.nanoTime()-started)/1_000_000);
            }
        } catch (SqlQueryFailure known) { throw known; }
        catch (SqlDeadline.Expired known) { throw known; }
        catch (RuntimeException | SQLException failure) {
            if (expired.get()) { throw new SqlQueryFailure("QUERY_TIMEOUT"); }
            throw SqlQueryFailure.classify(failure);
        } finally {
            if (deadline!=null) { deadline.cancel(false); }
            active.set(null); permits.release();
        }
    }
    private void checkParameters(List<Object> values) {
        if (values.size()>200) { throw new IllegalArgumentException("参数数量超限。"); }
        for (Object value:values) {
            if (value==null || value instanceof Boolean || value instanceof Integer || value instanceof Long
                    || value instanceof BigDecimal || value instanceof Instant) { continue; }
            if (value instanceof Double number && Double.isFinite(number)) { continue; }
            if (value instanceof String text && text.length()<=1000) { continue; }
            throw new IllegalArgumentException("SQL参数类型或长度无效。");
        }
    }
    /** JDBC 只读取结果元数据，业务 SQL 的执行、参数和逐行映射均由 MyBatis 完成。 */
    @Intercepts(@Signature(type=ResultSetHandler.class,method="handleResultSets",args=Statement.class))
    private static final class ResultCollector implements Interceptor {
        private final List<SqlColumn> columns=new ArrayList<>();
        private final List<List<Object>> rows=new ArrayList<>();
        private final JsonMapper json=JsonMapper.builder().build();
        private boolean capture;
        private boolean truncated;
        private int bytes;
        @Override public Object intercept(Invocation invocation) throws Throwable {
            if (capture) {
                ResultSetMetaData metadata=((Statement)invocation.getArgs()[0]).getResultSet().getMetaData();
                if (metadata.getColumnCount()>150) { throw new IllegalStateException("结果列超限。"); }
                for (int i=1;i<=metadata.getColumnCount();i++) { columns.add(new SqlColumn(metadata.getColumnLabel(i),metadata.getColumnTypeName(i),null)); }
                bytes=json.writeValueAsString(columns).getBytes(StandardCharsets.UTF_8).length;
            }
            return invocation.proceed();
        }
        void row(ResultContext<? extends Map<String,Object>> context) {
            if (rows.size()>=1000) { truncated=true; context.stop(); return; }
            List<Object> row=new ArrayList<>();
            for (SqlColumn column:columns) {
                Object value=context.getResultObject().get(column.name());
                if (value instanceof Timestamp time) { value=time.toInstant().toString(); }
                else if (value instanceof OffsetDateTime time) { value=time.toInstant().toString(); }
                else if (value instanceof java.sql.Date || value instanceof java.sql.Time || value instanceof LocalDate || value instanceof LocalTime) { value=value.toString(); }
                else if (value!=null && !(value instanceof Number) && !(value instanceof String) && !(value instanceof Boolean)) { throw new IllegalStateException("不支持的结果类型。"); }
                if (value instanceof Double number && !Double.isFinite(number)) { throw new IllegalStateException("结果不是有限数值。"); }
                row.add(value);
            }
            bytes+=json.writeValueAsString(row).getBytes(StandardCharsets.UTF_8).length+1;
            if (bytes>1024*1024) { truncated=true; context.stop(); return; }
            rows.add(Collections.unmodifiableList(row));
        }
    }
}
