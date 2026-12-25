package com.commerce.dataagent.integration;

import java.util.concurrent.*;

/** 节点单调截止时间；顺序调用继承线程内预算，和只读连接共用取消计时器。 */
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

    private static final ThreadLocal<Long> DEADLINE = new ThreadLocal<>();
    private final Long previous;
    private SqlDeadline(long millis) {
        previous=DEADLINE.get();
        DEADLINE.set(System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(millis));
    }

    public static SqlDeadline open(long millis) {
        return new SqlDeadline(remaining(millis));
    }

    public static boolean active() {
        return DEADLINE.get()!=null;
    }

    public static long remaining(long limit) {
        long millis = limit;
        if (active()) {
            millis = Math.min(limit, TimeUnit.NANOSECONDS.toMillis(DEADLINE.get()-System.nanoTime()));
        }
        if (millis <= 0) {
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
        if(previous==null) { DEADLINE.remove(); } else { DEADLINE.set(previous); }
    }
}
