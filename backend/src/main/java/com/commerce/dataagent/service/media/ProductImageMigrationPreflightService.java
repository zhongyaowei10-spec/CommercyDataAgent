package com.commerce.dataagent.service.media;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 商品图片模型升级前的只读预检：核对旧关联、资产状态、文件与交易基线。
 *
 * <p>只执行 SELECT 和本地文件读取，不写数据库、不删文件、不静默补图；
 * 结构矛盾或已绑定文件缺失必须阻断切换，冗余 image_url 仅报告差异。
 */
@Service
public class ProductImageMigrationPreflightService {

    public static final String PRIMARY_URL_PREFIX = "/api/media/";

    public record Report(boolean ok, List<String> issues, List<String> products,
            List<String> images, List<String> transactions) {
    }

    private record ProductRow(long id, String imageUrl, int revision) {
    }

    private record LinkRow(long productId, long assetId, int position, boolean primary, String createdAt) {
    }

    private record AssetRow(long id, String objectKey, String sha256, String status) {
    }

    public static Report inspect(Connection connection, Path mediaDirectory) throws SQLException {
        List<String> issues = new ArrayList<>();
        List<String> products = new ArrayList<>();
        List<String> images = new ArrayList<>();
        List<String> transactions = new ArrayList<>();

        Map<Long, ProductRow> productRows = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id, image_url, revision FROM commerce.products ORDER BY id");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                long id = rs.getLong(1);
                productRows.put(id, new ProductRow(id, rs.getString(2), rs.getInt(3)));
            }
        }
        List<LinkRow> links = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT product_id, asset_id, position, is_primary, created_at::text "
                        + "FROM commerce.product_media ORDER BY product_id, position, asset_id");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                links.add(new LinkRow(rs.getLong(1), rs.getLong(2), rs.getInt(3),
                        rs.getBoolean(4), rs.getString(5)));
            }
        }
        Map<Long, AssetRow> assetRows = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id, object_key, sha256, status FROM commerce.media_assets ORDER BY id");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                long id = rs.getLong(1);
                assetRows.put(id, new AssetRow(id, rs.getString(2), rs.getString(3), rs.getString(4)));
            }
        }

        Set<String> allowedStatus = Set.of("UPLOADING", "UPLOAD_FAILED", "READY_UNBOUND",
                "READY_BOUND", "DELETING", "DELETED");
        for (AssetRow asset : assetRows.values()) {
            if (!allowedStatus.contains(asset.status())) {
                issues.add("INVALID_ASSET_STATUS:asset=" + asset.id());
            }
            if (mediaDirectory != null && !"DELETED".equals(asset.status())) {
                checkFile(mediaDirectory, asset, issues);
            }
        }

        Map<Long, List<LinkRow>> byProduct = new LinkedHashMap<>();
        Set<Long> linkedAssets = new HashSet<>();
        Set<String> positions = new HashSet<>();
        for (LinkRow link : links) {
            ProductRow product = productRows.get(link.productId());
            AssetRow asset = assetRows.get(link.assetId());
            if (product == null) {
                issues.add("ORPHAN_PRODUCT:product=" + link.productId() + ",asset=" + link.assetId());
            }
            if (asset == null) {
                issues.add("ORPHAN_ASSET:product=" + link.productId() + ",asset=" + link.assetId());
            } else if (!"READY_BOUND".equals(asset.status())) {
                issues.add("LINK_STATUS_MISMATCH:asset=" + link.assetId() + ",status=" + asset.status());
            }
            if (link.position() < 0 || link.position() > 9) {
                issues.add("POSITION_OUT_OF_RANGE:product=" + link.productId() + ",position=" + link.position());
            }
            if (!linkedAssets.add(link.assetId())) {
                issues.add("DUPLICATE_ASSET_LINK:asset=" + link.assetId());
            }
            if (!positions.add(link.productId() + ":" + link.position())) {
                issues.add("DUPLICATE_POSITION:product=" + link.productId() + ",position=" + link.position());
            }
            byProduct.computeIfAbsent(link.productId(), ignored -> new ArrayList<>()).add(link);
        }
        for (AssetRow asset : assetRows.values()) {
            if ("READY_BOUND".equals(asset.status()) && !linkedAssets.contains(asset.id())) {
                issues.add("BOUND_WITHOUT_LINK:asset=" + asset.id());
            }
        }

        for (ProductRow product : productRows.values()) {
            List<LinkRow> productLinks = byProduct.getOrDefault(product.id(), List.of());
            int primaryCount = 0;
            Long primaryAssetId = null;
            for (LinkRow link : productLinks) {
                if (link.primary()) {
                    primaryCount++;
                    primaryAssetId = link.assetId();
                }
            }
            if (productLinks.isEmpty() && primaryCount != 0) {
                issues.add("PRIMARY_WITHOUT_IMAGES:product=" + product.id());
            }
            if (!productLinks.isEmpty() && primaryCount != 1) {
                issues.add("PRIMARY_COUNT_INVALID:product=" + product.id() + ",count=" + primaryCount);
            }
            String expectedUrl = primaryAssetId == null ? null : PRIMARY_URL_PREFIX + primaryAssetId;
            if (!java.util.Objects.equals(expectedUrl, product.imageUrl())) {
                issues.add("URL_DIFFERENCE:product=" + product.id()
                        + ",expected=" + (expectedUrl == null ? "NULL" : expectedUrl));
            }
            products.add("product=" + product.id() + ",revision=" + product.revision()
                    + ",images=" + productLinks.size() + ",primary=" + (primaryAssetId == null ? "NONE" : primaryAssetId));
        }
        for (LinkRow link : links) {
            images.add("product=" + link.productId() + ",asset=" + link.assetId()
                    + ",position=" + link.position() + ",primary=" + link.primary()
                    + ",boundAt=" + link.createdAt());
        }
        collectTransactions(connection, transactions);
        return new Report(blockingIssues(issues).isEmpty(), List.copyOf(issues),
                List.copyOf(products), List.copyOf(images), List.copyOf(transactions));
    }

    private static List<String> blockingIssues(List<String> issues) {
        List<String> blocking = new ArrayList<>();
        for (String issue : issues) {
            if (!issue.startsWith("URL_DIFFERENCE:") && !issue.startsWith("INFO:")) {
                blocking.add(issue);
            }
        }
        return blocking;
    }

    private static void checkFile(Path directory, AssetRow asset, List<String> issues) {
        Path file = directory.resolve(asset.objectKey());
        if (!Files.isRegularFile(file)) {
            issues.add("MISSING_FILE:asset=" + asset.id() + ",key=" + asset.objectKey());
            return;
        }
        try {
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(Files.readAllBytes(file)));
            if (!digest.equalsIgnoreCase(asset.sha256())) {
                issues.add("FILE_DIGEST_MISMATCH:asset=" + asset.id());
            }
        } catch (IOException | NoSuchAlgorithmException unavailable) {
            issues.add("FILE_UNREADABLE:asset=" + asset.id());
        }
    }

    private static void collectTransactions(Connection connection, List<String> transactions) throws SQLException {
        Map<String, String> queries = new LinkedHashMap<>();
        queries.put("orders", "SELECT count(*) || ':' || COALESCE(SUM(total_amount),0)::text FROM commerce.orders");
        queries.put("order_items", "SELECT count(*) || ':' || COALESCE(SUM(quantity),0)::text FROM commerce.order_items");
        queries.put("inventory_movements", "SELECT count(*) FROM commerce.inventory_movements");
        queries.put("payment_attempts", "SELECT count(*) FROM commerce.payment_attempts");
        for (Map.Entry<String, String> entry : queries.entrySet()) {
            try (PreparedStatement statement = connection.prepareStatement(entry.getValue());
                 ResultSet rs = statement.executeQuery()) {
                rs.next();
                transactions.add(entry.getKey() + "=" + rs.getString(1));
            } catch (SQLException unavailable) {
                transactions.add(entry.getKey() + "=UNAVAILABLE");
            }
        }
    }
}
