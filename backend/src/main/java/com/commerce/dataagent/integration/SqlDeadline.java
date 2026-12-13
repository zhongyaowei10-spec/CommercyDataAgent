package com.commerce.dataagent.integration;

import io.milvus.shaded.io.grpc.Context;
import java.util.concurrent.*;

/** 节点单调截止时间。Milvus 的 gRPC 调用继承上限，和只读连接共用取消计时器。 */
public final class SqlDeadline implements AutoCloseable {
    private static final ScheduledThreadPoolExecutor TIMER = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "sql-deadline");
        thread.setDaemon(true);
        return thread;
    });
    static {
        TIMER.setRemoveOnCancelPolicy(true);
        TIMER.setKeepAliveTime(30, TimeUnit.SECONDS);
        TIMER.allowCoreThreadTimeOut(true);
    }

    private static final Context.Key<Boolean> SQL = Context.key("commerce-sql-budget");
    private final Context.CancellableContext scope;
    private final Context previous;

    private SqlDeadline(long millis) {
        scope = Context.current().withValue(SQL, true).withDeadlineAfter(millis, TimeUnit.MILLISECONDS, TIMER);
        previous = scope.attach();
    }

    public static SqlDeadline open(long millis) {
        return new SqlDeadline(remaining(millis));
    }

    public static boolean active() {
        return Boolean.TRUE.equals(SQL.get());
    }

    public static long remaining(long limit) {
        long millis = limit;
        if (active()) {
            millis = Math.min(limit, Context.current().getDeadline().timeRemaining(TimeUnit.MILLISECONDS));
        }
        if (millis <= 0 || (active() && Context.current().isCancelled())) {
            throw new Expired();
        }
        return millis;
    }

    public static ScheduledFuture<?> cancelAfter(long millis, Runnable cancel) {
        return TIMER.schedule(cancel, remaining(millis), TimeUnit.MILLISECONDS);
    }

    public static final class Expired extends IllegalStateException {
        public Expired() {
            super("本轮 SQL 预算已耗尽。");
        }
    }

    @Override
    public void close() {
        scope.detach(previous);
        scope.close();
    }
}
