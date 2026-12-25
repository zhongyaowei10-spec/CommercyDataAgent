package com.commerce.dataagent.config;

import com.commerce.dataagent.integration.observability.ObservabilityLogEncoder;
import com.commerce.dataagent.integration.observability.StructuredRuntimeLogger;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 本项目运行日志的 14 天年龄与每服务 1GiB 容量清理，以及 24 小时 DEBUG 租约控制。
 *
 * <p>只操作约定目录下的本项目归档文件；拒绝符号链接、非法卷目标与其他项目文件；
 * 清理或磁盘故障时输出受限告警，不抛异常到主业务。
 */
public final class LogRetentionService {

    private static final Pattern ARCHIVE_NAME = Pattern.compile(
            "^commerce-(dataagent|evaluation-worker)(\\.[0-9]{4}-[0-9]{2}-[0-9]{2})?(\\.[0-9]+)?\\.jsonl(\\.gz)?$");
    private static final String ACTIVE_NAME = "commerce-dataagent.jsonl";

    private final ObservabilityProperties.Log config;
    private final Clock clock;
    private final StructuredRuntimeLogger logger;

    public LogRetentionService(ObservabilityProperties.Log config, Clock clock, StructuredRuntimeLogger logger) {
        this.config = config;
        this.clock = clock;
        this.logger = logger;
    }

    public record Result(boolean healthy, long deletedCount, long deletedBytes, long retainedBytes,
            long rejectedForeign) {
    }

    @Scheduled(fixedDelayString = "${commerce.observability.log.cleanup-interval-ms:3600000}")
    public void scheduledCleanup() {
        cleanup();
        applyDebugLease();
    }

    public Result cleanup() {
        Path root;
        try {
            Path requested = Path.of(config.getDirectory());
            if (Files.isSymbolicLink(requested)) {
                return reject("INVALID_LOG_DIRECTORY");
            }
            root = requested.toRealPath();
            if (!Files.isDirectory(root) || Files.isSymbolicLink(root)) {
                return reject("INVALID_LOG_DIRECTORY");
            }
        } catch (IOException | RuntimeException unavailable) {
            return reject("LOG_DIRECTORY_UNAVAILABLE");
        }
        try {
            List<Path> archives = collectArchives(root);
            long retainedBytes = sizeOf(root.resolve(ACTIVE_NAME));
            long deletedCount = 0;
            long deletedBytes = 0;
            long rejectedForeign = 0;
            Instant cutoff = clock.instant().minus(Duration.ofDays(config.getRetentionDays()));

            for (Path archive : archives) {
                long bytes = sizeOf(archive);
                long modified = Files.getLastModifiedTime(archive).toMillis();
                if (modified < cutoff.toEpochMilli()) {
                    if (delete(archive)) {
                        deletedCount++;
                        deletedBytes += bytes;
                    }
                } else {
                    retainedBytes += bytes;
                }
            }

            // 容量上限按 90% 预算触发，为活动文件与单条日志预留空间，先清最旧归档。
            long budget = config.getMaxBytes() * 9 / 10;
            if (retainedBytes > budget) {
                List<Path> remaining = collectArchives(root);
                remaining.sort(Comparator.comparingLong(path -> {
                    try {
                        return Files.getLastModifiedTime(path).toMillis();
                    } catch (IOException unavailable) {
                        return 0L;
                    }
                }));
                for (Path archive : remaining) {
                    if (retainedBytes <= budget) {
                        break;
                    }
                    long bytes = sizeOf(archive);
                    if (delete(archive)) {
                        retainedBytes -= bytes;
                        deletedCount++;
                        deletedBytes += bytes;
                    }
                }
            }
            rejectedForeign = countForeign(root);
            logger.info("log.retention_completed", "SUCCESS", 0,
                    Map.of("deletedCount", deletedCount, "deletedBytes", deletedBytes,
                            "retainedBytes", retainedBytes, "rejectedForeign", rejectedForeign));
            return new Result(true, deletedCount, deletedBytes, retainedBytes, rejectedForeign);
        } catch (IOException | RuntimeException failure) {
            logger.warn("log.retention_failed", "DEGRADED", "LOG_CLEANUP_FAILED", 0,
                    Map.of("stage", "retention"));
            return new Result(false, 0, 0, 0, 0);
        }
    }

    /** DEBUG 租约到期或重启后均不续期；只降低本应用包阈值，不放开第三方输入输出日志。 */
    public boolean debugLeaseActive() {
        String until = config.getDebugLeaseUntil() == null ? "" : config.getDebugLeaseUntil().trim();
        if (until.isEmpty()) {
            return false;
        }
        try {
            return clock.instant().isBefore(Instant.parse(until));
        } catch (DateTimeParseException invalid) {
            return false;
        }
    }

    public void applyDebugLease() {
        boolean active = debugLeaseActive();
        ch.qos.logback.classic.Logger target = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger("com.commerce.dataagent");
        target.setLevel(active ? ch.qos.logback.classic.Level.DEBUG : ch.qos.logback.classic.Level.INFO);
        logger.info(active ? "log.debug_lease_active" : "log.debug_lease_inactive", "INFO", 0,
                Map.of("stage", "debug_lease"));
    }

    private Result reject(String code) {
        logger.warn("log.retention_rejected", "REJECTED", code, 0, Map.of("stage", "retention"));
        return new Result(false, 0, 0, 0, 0);
    }

    private List<Path> collectArchives(Path root) throws IOException {
        List<Path> archives = new ArrayList<>();
        for (Path directory : List.of(root, root.resolve("archive"))) {
            if (!Files.isDirectory(directory) || Files.isSymbolicLink(directory)) {
                continue;
            }
            try (var stream = Files.list(directory)) {
                for (Path path : stream.toList()) {
                    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (name.equals(ACTIVE_NAME) || Files.isSymbolicLink(path) || !Files.isRegularFile(path)) {
                        continue;
                    }
                    if (ARCHIVE_NAME.matcher(name).matches()) {
                        archives.add(path);
                    }
                }
            }
        }
        return archives;
    }

    private long countForeign(Path root) throws IOException {
        long count = 0;
        for (Path directory : List.of(root, root.resolve("archive"))) {
            if (!Files.isDirectory(directory) || Files.isSymbolicLink(directory)) {
                continue;
            }
            try (var stream = Files.list(directory)) {
                for (Path path : stream.toList()) {
                    if (Files.isSymbolicLink(path) || !Files.isRegularFile(path)) {
                        continue;
                    }
                    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (!name.equals(ACTIVE_NAME) && !ARCHIVE_NAME.matcher(name).matches()) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private long sizeOf(Path path) {
        try {
            return Files.isRegularFile(path) && !Files.isSymbolicLink(path) ? Files.size(path) : 0L;
        } catch (IOException unavailable) {
            return 0L;
        }
    }

    private boolean delete(Path path) {
        try {
            return Files.deleteIfExists(path);
        } catch (IOException unavailable) {
            return false;
        }
    }
}
