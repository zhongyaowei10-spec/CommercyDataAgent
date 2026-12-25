package com.commerce.dataagent.integration.evaluation;

import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import java.util.function.Supplier;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 评测专用 MyBatis 会话，不替换主应用数据源，也不执行来自网页的连接配置。 */
public final class EvaluationSessionProvider implements AutoCloseable {
    private final HikariDataSource source;
    private final SqlSessionTemplate sessions;
    private final TransactionTemplate transactions;

    public EvaluationSessionProvider(String url, String username, String password, List<Class<?>> mappers, List<org.apache.ibatis.plugin.Interceptor> plugins) {
        if (url == null || !url.startsWith("jdbc:postgresql://") || username == null || password == null) {
            throw new IllegalArgumentException("隔离基线连接未配置。");
        }
        source = new HikariDataSource();
        source.setJdbcUrl(url + (url.contains("?") ? "&" : "?") + "connectTimeout=3&socketTimeout=8&currentSchema=pg_catalog,knowledge,evaluation,evaluation_facts,commerce,evaluation_query");
        source.setUsername(username); source.setPassword(password); source.setMaximumPoolSize(2); source.setMinimumIdle(0); source.setConnectionInitSql("SET TIME ZONE 'UTC'");
        source.setConnectionTimeout(3000); source.setInitializationFailTimeout(-1);
        try {
            SqlSessionFactoryBean bean = new SqlSessionFactoryBean();
            bean.setDataSource(source);
            org.apache.ibatis.session.Configuration config = new org.apache.ibatis.session.Configuration();
            config.setDefaultStatementTimeout(5);
            config.setCallSettersOnNulls(true);config.setReturnInstanceForEmptyRow(true);
            for (org.apache.ibatis.plugin.Interceptor plugin : plugins) { config.addInterceptor(plugin); }
            for (Class<?> mapper : mappers) { config.addMapper(mapper); }
            bean.setConfiguration(config);
            SqlSessionFactory factory = bean.getObject();
            sessions = new SqlSessionTemplate(factory);
            transactions = new TransactionTemplate(new DataSourceTransactionManager(source));
        } catch (Exception invalid) {
            source.close();
            throw new IllegalStateException("隔离基线 MyBatis 初始化失败。");
        }
    }

    public <T> T mapper(Class<T> type) { return sessions.getMapper(type); }

    public <T> T transaction(Supplier<T> action) {
        return transactions.execute(status -> action.get());
    }

    public <T> T readTransaction(Supplier<T> action) {
        TransactionTemplate read = new TransactionTemplate(new DataSourceTransactionManager(source));
        read.setReadOnly(true);
        read.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return read.execute(status -> action.get());
    }

    @Override public void close() { source.close(); }
}
