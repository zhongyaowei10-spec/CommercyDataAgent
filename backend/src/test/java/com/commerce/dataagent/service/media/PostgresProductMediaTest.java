package com.commerce.dataagent.service.media;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.dto.media.MediaSelection;
import com.commerce.dataagent.domain.entity.MediaAsset;
import com.commerce.dataagent.domain.vo.media.MediaAssetVO;
import com.commerce.dataagent.domain.vo.media.MediaItemVO;
import com.commerce.dataagent.domain.vo.media.ProductMediaVO;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.integration.storage.ImageStorage;
import com.commerce.dataagent.mapper.MediaAssetMapper;
import com.commerce.dataagent.mapper.ProductMediaMapper;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实 PostgreSQL 与真实文件目录验证图片上传、关联、并发、清理与可见性。 */
@SpringBootTest(classes = CommerceApplication.class, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_storefront_test",
        "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
        "commerce.orders.expiry-enabled=false", "commerce.knowledge.poll-delay=600000"})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_MEDIA_IT", matches = "true")
class PostgresProductMediaTest {

    private static final Path MEDIA_ROOT = Path.of(System.getProperty("java.io.tmpdir"),
            "commerce-media-it-" + UUID.randomUUID().toString().substring(0, 8));
    private static final long PRODUCT_ID = 1L;

    @DynamicPropertySource
    static void mediaDirectory(DynamicPropertyRegistry registry) {
        registry.add("commerce.media.directory", MEDIA_ROOT::toString);
    }

    @Autowired ImageUploadService uploads;
    @Autowired ProductMediaService productMedia;
    @Autowired MediaCleanupService cleanup;
    @Autowired MediaReadService media;
    @Autowired MediaAssetMapper assets;
    @Autowired ProductMediaMapper productMediaMapper;
    @Autowired ImageStorage storage;
    @Autowired JdbcTemplate jdbc;

    private final List<Long> createdAssets = new ArrayList<>();
    private final List<Long> initialAssetIds = new ArrayList<>();
    private int initialRevision;
    private Long initialPrimaryAssetId;

    @BeforeAll
    static void prepareDirectory() throws Exception {
        java.nio.file.Files.createDirectories(MEDIA_ROOT);
    }

    @BeforeEach
    void snapshotProduct() {
        initialRevision = productMediaMapper.findRevision(PRODUCT_ID);
        initialPrimaryAssetId = jdbc.queryForObject("SELECT primary_asset_id FROM commerce.products WHERE id = ?",
                Long.class, PRODUCT_ID);
        initialAssetIds.addAll(jdbc.queryForList(
                "SELECT id FROM media_assets WHERE product_id = ? ORDER BY position, id",
                Long.class, PRODUCT_ID));
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void cleanupRowsAndFiles() {
        SecurityContextHolder.clearContext();
        jdbc.update("UPDATE products SET primary_asset_id = NULL WHERE id = ?", PRODUCT_ID);
        jdbc.update("UPDATE media_assets SET product_id = NULL, position = NULL, bound_at = NULL, "
                + "status = 'READY_UNBOUND' WHERE product_id = ?", PRODUCT_ID);
        for (Long assetId : initialAssetIds) {
            jdbc.update("UPDATE media_assets SET product_id = ?, position = 0, bound_at = CURRENT_TIMESTAMP(6), "
                    + "status = 'READY_BOUND' WHERE id = ? AND status IN ('READY_UNBOUND', 'READY_BOUND')",
                    PRODUCT_ID, assetId);
            if (initialPrimaryAssetId != null && initialPrimaryAssetId.equals(assetId)) {
                jdbc.update("UPDATE products SET primary_asset_id = ? WHERE id = ?", assetId, PRODUCT_ID);
            }
        }
        initialAssetIds.clear();
        jdbc.update("UPDATE products SET revision = ? WHERE id = ?", initialRevision, PRODUCT_ID);
        for (Long assetId : createdAssets) {
            Optional<MediaAsset> asset = assets.find(assetId);
            if (asset.isPresent()) {
                try {
                    storage.delete(asset.get().objectKey());
                } catch (Exception ignored) {
                    // 清理失败不阻断测试结束，后续用例使用新的随机键。
                }
            }
            jdbc.update("UPDATE media_assets SET product_id = NULL, position = NULL, bound_at = NULL, "
                    + "status = 'READY_UNBOUND' WHERE id = ?", assetId);
            jdbc.update("DELETE FROM media_assets WHERE id = ?", assetId);
        }
        createdAssets.clear();
    }

    @Test
    void uploadedAssetIsUnboundAndInvisibleToGuests() throws Exception {
        MediaAssetVO uploaded = upload("operator-a");

        assertTrue(storage.exists(assets.find(uploaded.id()).orElseThrow().objectKey()));
        assertEquals("READY_UNBOUND", assets.find(uploaded.id()).orElseThrow().status());
        MediaFailure denied = assertThrows(MediaFailure.class, () -> media.read(uploaded.id()));
        assertEquals(404, denied.getStatusCode().value());
        authenticate("ROLE_OPERATOR");
        assertNotNull(media.read(uploaded.id()).data());
    }

    @Test
    void replacementKeepsOldFileAndUpdatesOrder() throws Exception {
        MediaAssetVO first = upload("operator-a");
        MediaAssetVO second = upload("operator-a");

        ProductMediaVO saved = productMedia.save(PRODUCT_ID, initialRevision, List.of(
                new MediaSelection(first.id(), 0, true), new MediaSelection(second.id(), 1, false)), "operator-a");
        assertEquals(initialRevision + 1, saved.revision());
        assertEquals(List.of(0, 1), saved.items().stream().map(MediaItemVO::position).toList());

        ProductMediaVO replaced = productMedia.save(PRODUCT_ID, saved.revision(), List.of(
                new MediaSelection(second.id(), 0, true)), "operator-a");
        assertEquals(1, replaced.items().size());
        assertEquals(second.id(), replaced.items().get(0).assetId());
        assertEquals("READY_UNBOUND", assets.find(first.id()).orElseThrow().status());
        assertEquals("READY_BOUND", assets.find(second.id()).orElseThrow().status());
        assertNull(assets.find(first.id()).orElseThrow().boundAt());
        assertNotNull(assets.find(second.id()).orElseThrow().boundAt());
        assertEquals(second.id(), jdbc.queryForObject(
                "SELECT primary_asset_id FROM products WHERE id = ?", Long.class, PRODUCT_ID));
        assertTrue(storage.exists(assets.find(first.id()).orElseThrow().objectKey()));
    }

    @Test
    void staleRevisionSaveRejectsAndKeepsExistingLinks() throws Exception {
        MediaAssetVO uploaded = upload("operator-a");
        ProductMediaVO saved = productMedia.save(PRODUCT_ID, initialRevision,
                List.of(new MediaSelection(uploaded.id(), 0, true)), "operator-a");

        MediaFailure failure = assertThrows(MediaFailure.class,
                () -> productMedia.save(PRODUCT_ID, initialRevision, List.of(), "operator-a"));

        assertEquals(409, failure.getStatusCode().value());
        assertEquals(1, productMedia.list(PRODUCT_ID).items().size());
        assertEquals(saved.revision(), productMedia.list(PRODUCT_ID).revision());
    }

    @Test
    void concurrentSavesLeaveExactlyOneWinner() throws Exception {
        MediaAssetVO first = upload("operator-a");
        MediaAssetVO second = upload("operator-a");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<Object> left = pool.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                return saveOutcome(first.id());
            });
            Future<Object> right = pool.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                return saveOutcome(second.id());
            });
            start.countDown();
            Object leftResult = left.get(30, TimeUnit.SECONDS);
            Object rightResult = right.get(30, TimeUnit.SECONDS);
            long wins = List.of(leftResult, rightResult).stream().filter("SAVED"::equals).count();
            long conflicts = List.of(leftResult, rightResult).stream().filter("CONFLICT"::equals).count();
            assertEquals(1, wins, "并发保存只能有一次成功：" + leftResult + "/" + rightResult);
            assertEquals(1, conflicts);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, productMedia.list(PRODUCT_ID).items().size());
        assertEquals(initialRevision + 1, productMedia.list(PRODUCT_ID).revision());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE product_id = ?",
                Integer.class, PRODUCT_ID));
    }

    @Test
    void referencedImageCannotBeCleanedUntilUnbound() throws Exception {
        MediaAssetVO uploaded = upload("operator-a");
        ProductMediaVO saved = productMedia.save(PRODUCT_ID, initialRevision,
                List.of(new MediaSelection(uploaded.id(), 0, true)), "operator-a");
        authenticate("ROLE_ADMIN");

        MediaFailure failure = assertThrows(MediaFailure.class, () -> cleanup.cleanup(uploaded.id()));

        assertEquals(409, failure.getStatusCode().value());
        assertTrue(storage.exists(assets.find(uploaded.id()).orElseThrow().objectKey()));

        productMedia.save(PRODUCT_ID, saved.revision(), List.of(), "operator-a");
        cleanup.cleanup(uploaded.id());

        assertEquals("DELETED", assets.find(uploaded.id()).orElseThrow().status());
        assertFalse(storage.exists(assets.find(uploaded.id()).orElseThrow().objectKey()));
    }

    @Test
    void cleanupRacingWithAssociationNeverLeavesAReferenceToDeletedFile() throws Exception {
        MediaAssetVO uploaded = upload("operator-a");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<Object> save = pool.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                return saveOutcome(uploaded.id());
            });
            Future<Object> clean = pool.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                authenticate("ROLE_ADMIN");
                try {
                    cleanup.cleanup(uploaded.id());
                    return "CLEANED";
                } catch (MediaFailure conflict) {
                    return "CONFLICT";
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            start.countDown();
            Object saveResult = save.get(30, TimeUnit.SECONDS);
            Object cleanResult = clean.get(30, TimeUnit.SECONDS);
            String status = assets.find(uploaded.id()).orElseThrow().status();
            int references = assets.referenceCount(uploaded.id());
            if ("DELETED".equals(status)) {
                assertEquals("CONFLICT", saveResult);
                assertEquals(0, references);
                assertFalse(storage.exists(assets.find(uploaded.id()).orElseThrow().objectKey()));
            } else {
                assertEquals("READY_BOUND", status);
                assertEquals("CONFLICT", cleanResult);
                assertEquals(1, references);
                assertTrue(storage.exists(assets.find(uploaded.id()).orElseThrow().objectKey()));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private Object saveOutcome(long assetId) {
        try {
            productMedia.save(PRODUCT_ID, initialRevision,
                    List.of(new MediaSelection(assetId, 0, true)), "operator-a");
            return "SAVED";
        } catch (MediaFailure failure) {
            return "CONFLICT";
        } catch (RuntimeException failure) {
            return failure.getClass().getSimpleName();
        }
    }

    private MediaAssetVO upload(String username) throws Exception {
        BufferedImage image = new BufferedImage(12, 10, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 12; x++) {
            for (int y = 0; y < 10; y++) {
                image.setRGB(x, y, new Color(20, 140, 90).getRGB());
            }
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        MediaAssetVO uploaded = uploads.upload(username, output.toByteArray(), "image/png");
        createdAssets.add(uploaded.id());
        return uploaded;
    }

    private static void authenticate(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", null, List.of(new SimpleGrantedAuthority(role))));
    }
}
