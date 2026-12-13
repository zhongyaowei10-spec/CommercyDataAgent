package com.commerce.dataagent.integration.query;

import com.commerce.dataagent.domain.dto.sql.*;
import java.math.BigDecimal;
import com.commerce.dataagent.integration.SqlDeadline;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 独立只读凭据执行有界查询，绝不复用应用写连接。 */
@Component
public class ReadOnlyQueryClient {
    private final boolean enabled;
    private final String url;
    private final String username;
    private final String password;
    private final Semaphore permits=new Semaphore(4);
    private final JsonMapper json=JsonMapper.builder().build();

    public ReadOnlyQueryClient(@Value("${commerce.sql.enabled:false}") boolean enabled,
            @Value("${commerce.sql.url:}") String url,@Value("${commerce.sql.username:}") String username,
            @Value("${commerce.sql.password:}") String password,@Value("${spring.datasource.username:}") String writer) {
        this.enabled=enabled; this.url=url; this.username=username; this.password=password;
        if (enabled && (url.isBlank() || !url.startsWith("jdbc:mysql://") || username.isBlank() || password.isBlank()
                || username.equalsIgnoreCase(writer) || username.equalsIgnoreCase("root"))) { throw new IllegalStateException("SQL通道必须配置独立只读MySQL凭据。"); }
    }
    public boolean available() { return enabled; }

    public SqlResult execute(ValidatedSql query) { return execute(query,9000); }

    public SqlResult execute(ValidatedSql query,long budgetMillis) {
        if (budgetMillis<=0 || budgetMillis>45000) { throw new IllegalStateException("查询总预算无效或已耗尽。"); }
        if (!enabled) { throw new IllegalStateException("SQL问数尚未启用。"); }
        String database=url.split("\\?",2)[0]; database=database.substring(database.lastIndexOf('/')+1);
        if (!database.equals(query.schema())) { throw new IllegalStateException("查询连接与授权目录不一致。"); }
        long timeout = SqlDeadline.remaining(Math.min(5000, budgetMillis));
        if (!permits.tryAcquire()) { throw new IllegalStateException("SQL查询繁忙，请稍后重试。"); }
        long started=System.nanoTime(); Instant executed=Instant.now();
        AtomicReference<Connection> active=new AtomicReference<>();AtomicBoolean expired=new AtomicBoolean();
        ScheduledFuture<?> deadline;
        try {
            deadline = SqlDeadline.cancelAfter(timeout, () -> {
                expired.set(true);
                Connection connection = active.get();
                if (connection != null) {
                    try {
                        connection.abort(Runnable::run);
                    } catch (SQLException ignored) {
                        // 调用线程仍会关闭该专用连接。
                    }
                }
            });
        } catch (RuntimeException failure) {
            permits.release();
            throw failure;
        }
        String boundedUrl=url+(url.contains("?") ? "&" : "?")+"connectTimeout=" + Math.min(3000L, timeout)
                + "&socketTimeout=" + timeout + "&queryTimeoutKillsConnection=true&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
        try (Connection connection=DriverManager.getConnection(boundedUrl,username,password)) {
            active.set(connection);
            if (expired.get()) { throw new SQLTimeoutException("总预算已耗尽。"); }
            verifyReadOnlyAccount(connection,query.schema());
            connection.setReadOnly(true); connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ); connection.setAutoCommit(false);
            long serverBudget = timeout - (System.nanoTime() - started) / 1_000_000L;
            if (serverBudget <= 0 || expired.get()) {
                throw new SQLTimeoutException("建立连接期间预算已耗尽。");
            }
            try (Statement settings = connection.createStatement()) {
                settings.execute("SET SESSION MAX_EXECUTION_TIME=" + serverBudget);
            }
            try (PreparedStatement statement=connection.prepareStatement("SELECT * FROM ("+query.sql()+") AS bounded_query LIMIT 1001")) {
                statement.setQueryTimeout((int) ((serverBudget + 999) / 1000));
                statement.setMaxRows(1001);
                for (int i=0;i<query.parameters().size();i++) { bind(statement,i+1,query.parameters().get(i)); }
                try (ResultSet result=statement.executeQuery()) {
                    ResultSetMetaData metadata=result.getMetaData(); int count=metadata.getColumnCount();
                    if (count>150) { throw new IllegalStateException("结果列超过150列。"); }
                    List<SqlColumn> columns=new ArrayList<>();
                    for (int i=1;i<=count;i++) { columns.add(new SqlColumn(metadata.getColumnLabel(i),metadata.getColumnTypeName(i),null)); }
                    List<List<Object>> rows=new ArrayList<>(); int bytes=json.writeValueAsString(columns).getBytes(StandardCharsets.UTF_8).length; boolean truncated=false;
                    while (result.next()) {
                        if (rows.size()>=1000) { truncated=true; break; }
                        List<Object> row=new ArrayList<>();
                        for (int i=1;i<=count;i++) {
                            Object cell=result.getObject(i);
                            if (cell instanceof Timestamp t) { cell=t.toInstant().toString(); }
                            else if (cell instanceof java.sql.Date || cell instanceof java.sql.Time) { cell=cell.toString(); }
                            else if (cell!=null && !(cell instanceof Number) && !(cell instanceof String) && !(cell instanceof Boolean)) { throw new IllegalStateException("不支持的结果数据类型。"); }
                            row.add(cell);
                        }
                        bytes+=json.writeValueAsString(row).getBytes(StandardCharsets.UTF_8).length+1;
                        if (bytes>1024*1024) { truncated=true; break; }
                        rows.add(Collections.unmodifiableList(row));
                    }
                    if (expired.get()) { throw new SQLTimeoutException("总预算已耗尽。"); }
                    return new SqlResult(List.copyOf(columns),List.copyOf(rows),truncated,executed,(System.nanoTime()-started)/1_000_000);
                }
            }
        } catch (SQLException failure) { throw new IllegalStateException("SQL查询失败或超时。",failure); }
        finally { deadline.cancel(false);active.set(null);permits.release(); }
    }


    private void verifyReadOnlyAccount(Connection connection,String schema) throws SQLException {
        try (Statement statement=connection.createStatement()) {
            statement.setQueryTimeout(2);
            try (ResultSet roles=statement.executeQuery("SELECT CURRENT_ROLE()")) {
                if (!roles.next() || !"NONE".equalsIgnoreCase(roles.getString(1))) { throw new IllegalStateException("查询账号不得继承未核验角色。"); }
            }
            try (ResultSet grants=statement.executeQuery("SHOW GRANTS FOR CURRENT_USER")) {
                while (grants.next()) {
                    String grant=grants.getString(1).replace("`","").toUpperCase(Locale.ROOT);
                    if (grant.contains("WITH GRANT OPTION")) { throw new IllegalStateException("查询账号不能转授权。"); }
                    if (grant.startsWith("GRANT USAGE ON *.* TO ")) { continue; }
                    if (!grant.startsWith("GRANT SELECT ON ") || !grant.contains(" TO ")) { throw new IllegalStateException("查询账号含非只读权限。"); }
                    String target=grant.substring("GRANT SELECT ON ".length(),grant.indexOf(" TO "));
                    String[] parts=target.split("\\.");
                    if (parts.length!=2 || !(parts[0].equalsIgnoreCase(schema) || parts[0].endsWith("_QUERY"))
                            || !(parts[1].equals("*") || parts[1].startsWith("Q_"))) { throw new IllegalStateException("查询账号开放了业务视图之外的对象。"); }
                }
            }
        }
    }

    private void bind(PreparedStatement statement,int index,Object value) throws SQLException {
        if (value==null || value instanceof Boolean || value instanceof Integer || value instanceof Long || value instanceof BigDecimal) { statement.setObject(index,value); return; }
        if (value instanceof Double d && Double.isFinite(d)) { statement.setDouble(index,d); return; }
        if (value instanceof String text && text.length()<=1000) { statement.setString(index,text); return; }
        if (value instanceof Instant time) { statement.setTimestamp(index,Timestamp.from(time)); return; }
        throw new IllegalArgumentException("SQL参数类型或长度无效。");
    }
}
