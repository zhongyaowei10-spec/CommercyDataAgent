package com.commerce.dataagent.service.media;

import com.commerce.dataagent.domain.dto.media.MediaSelection;
import com.commerce.dataagent.domain.entity.MediaAsset;
import com.commerce.dataagent.domain.po.ProductMediaItemPO;
import com.commerce.dataagent.domain.rule.media.MediaLimits;
import com.commerce.dataagent.domain.vo.media.MediaItemVO;
import com.commerce.dataagent.domain.vo.media.ProductMediaVO;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.mapper.MediaAssetMapper;
import com.commerce.dataagent.mapper.ProductMediaMapper;
import com.commerce.dataagent.security.AnalyticsPermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 商品图片关联、排序与修订冲突保护；归属与排序直接以 media_assets 为准。 */
@Service
public class ProductMediaService {

    private final MediaAssetMapper assets;
    private final ProductMediaMapper productMedia;
    private final MediaLimits limits;

    ProductMediaService(MediaAssetMapper assets, ProductMediaMapper productMedia, MediaLimits limits) {
        this.assets = assets;
        this.productMedia = productMedia;
        this.limits = limits;
    }

    public ProductMediaVO list(long productId) {
        Integer revision = productMedia.findRevision(productId);
        if (revision == null) {
            throw MediaFailure.missing("商品不存在。");
        }
        return view(productId, revision, productMedia.listItems(productId));
    }

    /** 锁商品后按资产 ID 升序锁定新旧图集并集，整体解绑再重绑以避免位置交换冲突。 */
    @Transactional
    public ProductMediaVO save(long productId, int expectedRevision, List<MediaSelection> selections,
                               String username) {
        Integer currentRevision = productMedia.lockRevision(productId);
        if (currentRevision == null) {
            throw MediaFailure.missing("商品不存在。");
        }
        if (currentRevision != expectedRevision) {
            throw MediaFailure.conflict("商品已变化，请刷新后重试。");
        }
        List<MediaSelection> requested = selections == null ? List.of() : selections;
        if (requested.size() > limits.maxPerProduct()) {
            throw MediaFailure.invalid("每个商品最多关联 10 张图片。");
        }
        boolean admin = AnalyticsPermissions.isAdmin();
        Long ownerId = admin ? null : assets.findAccountId(username);
        if (!admin && ownerId == null) {
            throw MediaFailure.missing("当前运营账号不存在。");
        }

        Set<Long> assetIds = new HashSet<>();
        Set<Integer> positions = new HashSet<>();
        int primaryCount = 0;
        for (MediaSelection selection : requested) {
            if (selection == null || selection.assetId() <= 0 || selection.position() < 0
                    || selection.position() >= limits.maxPerProduct()
                    || !assetIds.add(selection.assetId()) || !positions.add(selection.position())) {
                throw MediaFailure.invalid("图片标识或展示顺序无效。");
            }
            if (selection.primary()) {
                primaryCount++;
            }
        }
        if (!requested.isEmpty() && primaryCount != 1) {
            throw MediaFailure.invalid("请指定且只指定一张主图。");
        }

        List<ProductMediaItemPO> existing = productMedia.listItems(productId);
        TreeSet<Long> lockIds = new TreeSet<>(assetIds);
        for (ProductMediaItemPO item : existing) {
            lockIds.add(item.assetId());
        }
        Map<Long, MediaAsset> locked = new HashMap<>();
        if (!lockIds.isEmpty()) {
            for (MediaAsset asset : assets.lockIds(lockIds)) {
                locked.put(asset.id(), asset);
            }
        }
        for (MediaSelection selection : requested) {
            MediaAsset asset = locked.get(selection.assetId());
            if (asset == null) {
                throw MediaFailure.missing("图片不存在。");
            }
            if (!"READY_UNBOUND".equals(asset.status()) && !"READY_BOUND".equals(asset.status())) {
                throw MediaFailure.conflict("图片不可用于关联，请重新上传。");
            }
            if (asset.productId() != null && asset.productId() != productId) {
                throw MediaFailure.conflict("图片已被其他商品使用。");
            }
            if (!admin && asset.uploadedBy() != ownerId) {
                throw MediaFailure.conflict("只能关联本人上传的图片。");
            }
        }

        Map<Long, Instant> previousBoundAt = new HashMap<>();
        for (MediaAsset asset : locked.values()) {
            if (Long.valueOf(productId).equals(asset.productId()) && asset.boundAt() != null) {
                previousBoundAt.put(asset.id(), asset.boundAt());
            }
        }
        productMedia.clearPrimary(productId);
        assets.detachAll(productId);
        Instant boundNow = Instant.now();
        for (MediaSelection selection : requested) {
            Instant boundAt = previousBoundAt.containsKey(selection.assetId())
                    ? previousBoundAt.get(selection.assetId()) : boundNow;
            if (assets.bind(selection.assetId(), productId, selection.position(), boundAt) != 1) {
                throw MediaFailure.conflict("图片状态已变化，请重试。");
            }
        }
        Long primaryAssetId = null;
        for (MediaSelection selection : requested) {
            if (selection.primary()) {
                primaryAssetId = selection.assetId();
                break;
            }
        }
        if (productMedia.setPrimaryAndBump(productId, primaryAssetId, expectedRevision) != 1) {
            throw MediaFailure.conflict("商品已变化，请刷新后重试。");
        }
        return new ProductMediaVO(productId, expectedRevision + 1, toItems(requested, locked));
    }

    private static ProductMediaVO view(long productId, int revision, List<ProductMediaItemPO> items) {
        List<MediaItemVO> views = new ArrayList<>();
        for (ProductMediaItemPO item : items) {
            views.add(new MediaItemVO(item.assetId(), "/api/media/" + item.assetId(), item.format(),
                    item.width(), item.height(), item.position(), item.primary()));
        }
        return new ProductMediaVO(productId, revision, views);
    }

    private static List<MediaItemVO> toItems(List<MediaSelection> selections, Map<Long, MediaAsset> locked) {
        List<MediaItemVO> items = new ArrayList<>();
        for (MediaSelection selection : selections) {
            MediaAsset asset = locked.get(selection.assetId());
            items.add(new MediaItemVO(asset.id(), "/api/media/" + asset.id(), asset.format(),
                    asset.width(), asset.height(), selection.position(), selection.primary()));
        }
        items.sort((left, right) -> Integer.compare(left.position(), right.position()));
        return items;
    }
}
