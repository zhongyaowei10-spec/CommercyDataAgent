package com.commerce.dataagent.config;

import com.commerce.dataagent.integration.SqlDeadline;
import java.sql.Connection;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.*;
import org.springframework.stereotype.Component;

/** 只限制问数节点内的 MyBatis 语句，不延长已有的事务超时。 */
@Component
@Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class}))
public class SqlDeadlineInterceptor implements Interceptor {
    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        if (SqlDeadline.active()) {
            int seconds = (int) (SqlDeadline.remaining(45000) / 1000);
            if (seconds < 1) {
                throw new SqlDeadline.Expired();
            }
            Object[] args = invocation.getArgs();
            if (args[1] == null || (Integer) args[1] > seconds) {
                args[1] = seconds;
            }
        }
        return invocation.proceed();
    }
}
