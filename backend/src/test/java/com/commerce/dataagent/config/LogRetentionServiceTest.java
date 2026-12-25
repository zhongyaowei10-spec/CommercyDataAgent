package com.commerce.dataagent.config;

import com.commerce.dataagent.integration.observability.ObservabilityLogEncoder;
import com.commerce.dataagent.integration.observability.StructuredRuntimeLogger;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;

/** 14 天/1GiB 日志清理、DEBUG 租约与错误目标拒绝。 */
class LogRetentionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");

    @TempDir
    Path root;

    @Test
    void deletesExpiredArchivesButKeepsRecentAndForeignFiles() throws IOException {
        Path archive = Files.createDirectories(root.resolve("archive"));
        Path active = write(root.resolve("commerce-dataagent.jsonl"), 40, NOW);
        Path recent = write(archive.resolve("commerce-dataagent.2026-12-20.0.jsonl.gz"), 50, NOW.minus(Duration.ofDays(4)));
        Path expired = write(archive.resolve("commerce-dataagent.2026-12-01.0.jsonl.gz"), 60, NOW.minus(Duration.ofDays(23)));
        Path unrotatedStale = write(archive.resolve("commerce-evaluation-worker.2026-12-24.0.jsonl.gz"), 70,
                NOW.minus(Duration.ofDays(20)));
        Path foreign = write(archive.resolve("other-project.log"), 80, NOW.minus(Duration.ofDays(30)));

        LogRetentionService service = service(1073741824L, "");
        LogRetentionService.Result result = service.cleanup();

        assertThat(result.healthy()).isTrue();
        assertThat(result.deletedCount()).isEqualTo(2);
        assertThat(Files.exists(active)).isTrue();
        assertThat(Files.exists(recent)).isTrue();
        assertThat(Files.exists(expired)).isFalse();
        assertThat(Files.exists(unrotatedStale)).isFalse();
        assertThat(Files.exists(foreign)).isTrue();
        assertThat(result.rejectedForeign()).isEqualTo(1);
    }

    @Test
    void capacityOverflowDeletesOldestArchivesFirstWithBudgetMargin() throws IOException {
        Path archive = Files.createDirectories(root.resolve("archive"));
        write(root.resolve("commerce-dataagent.jsonl"), 20, NOW);
        Path oldest = write(archive.resolve("commerce-dataagent.2026-12-21.0.jsonl.gz"), 90, NOW.minus(Duration.ofDays(3)));
        Path middle = write(archive.resolve("commerce-dataagent.2026-12-22.0.jsonl.gz"), 90, NOW.minus(Duration.ofDays(2)));
        Path newest = write(archive.resolve("commerce-dataagent.2026-12-23.0.jsonl.gz"), 90, NOW.minus(Duration.ofDays(1)));

        LogRetentionService.Result result = service(200L, "").cleanup();

        assertThat(result.healthy()).isTrue();
        assertThat(Files.exists(oldest)).isFalse();
        assertThat(Files.exists(middle)).isFalse();
        assertThat(Files.exists(newest)).isTrue();
        assertThat(result.retainedBytes()).isLessThanOrEqualTo(180L);
    }

    @Test
    void debugLeaseExpiresAndDoesNotRenewOnRestart() {
        LogRetentionService active = service(1073741824L, "2026-12-24T12:00:00Z");
        assertThat(active.debugLeaseActive()).isTrue();

        // 同一配置重启后仍然按到期时间裁决，不续期。
        LogRetentionService restarted = service(1073741824L, "2026-12-24T12:00:00Z");
        assertThat(restarted.debugLeaseActive()).isTrue();

        LogRetentionService expired = new LogRetentionService(config(1073741824L, "2026-12-24T12:00:00Z"),
                Clock.fixed(NOW.plus(Duration.ofHours(3)), ZoneOffset.UTC), runtimeLogger());
        assertThat(expired.debugLeaseActive()).isFalse();
        assertThat(service(1073741824L, "").debugLeaseActive()).isFalse();
    }

    @Test
    void unavailableDirectoryAndSymbolicLinkAreRejectedWithoutThrowing() throws IOException {
        ObservabilityProperties.Log bad = config(1073741824L, "");
        bad.setDirectory(root.resolve("missing").toString());
        assertThat(new LogRetentionService(bad, Clock.fixed(NOW, ZoneOffset.UTC), runtimeLogger()).cleanup().healthy())
                .isFalse();

        try {
            Path link = Files.createSymbolicLink(root.resolve("link-dir"), root);
            bad.setDirectory(link.toString());
            assertThat(new LogRetentionService(bad, Clock.fixed(NOW, ZoneOffset.UTC), runtimeLogger()).cleanup().healthy())
                    .isFalse();
        } catch (java.nio.file.FileSystemException noPrivilege) {
            // Windows 非管理员会话无法创建符号链接；符号链接拒绝在具备特权的环境验证。
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "symbolic link creation requires privilege");
        }
    }

    private LogRetentionService service(long maxBytes, String debugLeaseUntil) {
        return new LogRetentionService(config(maxBytes, debugLeaseUntil),
                Clock.fixed(NOW, ZoneOffset.UTC), runtimeLogger());
    }

    private ObservabilityProperties.Log config(long maxBytes, String debugLeaseUntil) {
        ObservabilityProperties.Log config = new ObservabilityProperties.Log();
        config.setDirectory(root.toString());
        config.setRetentionDays(14);
        config.setMaxBytes(maxBytes);
        config.setDebugLeaseUntil(debugLeaseUntil);
        return config;
    }

    private StructuredRuntimeLogger runtimeLogger() {
        return new StructuredRuntimeLogger(LoggerFactory.getLogger("com.commerce.dataagent.observability"),
                new ObservabilityLogEncoder());
    }

    private Path write(Path path, int bytes, Instant modified) throws IOException {
        Files.write(path, new byte[bytes]);
        Files.setLastModifiedTime(path, FileTime.fromMillis(modified.toEpochMilli()));
        return path;
    }
}
