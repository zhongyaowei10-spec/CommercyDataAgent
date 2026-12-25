package com.commerce.dataagent.service.media;

import com.commerce.dataagent.domain.entity.MediaAsset;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.mapper.MediaAssetMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 清理的短事务步骤；文件删除在事务外由编排服务调用。 */
@Service
public class MediaCleanupTransactionService {

    private final MediaAssetMapper assets;

    MediaCleanupTransactionService(MediaAssetMapper assets) {
        this.assets = assets;
    }

    @Transactional
    public MediaAsset begin(long assetId) {
        MediaAsset asset = assets.lock(assetId)
                .orElseThrow(() -> MediaFailure.missing("图片不存在。"));
        if ("DELETING".equals(asset.status()) || "DELETED".equals(asset.status())) {
            throw MediaFailure.conflict("图片正在清理或已删除。");
        }
        if (assets.referenceCount(assetId) > 0) {
            throw MediaFailure.conflict("图片仍被商品引用，请先解除关联。");
        }
        if (assets.updateStatus(assetId, asset.status(), "DELETING") != 1) {
            throw MediaFailure.conflict("图片状态已变化，请重试。");
        }
        return asset;
    }

    @Transactional
    public void finish(long assetId) {
        assets.updateStatus(assetId, "DELETING", "DELETED");
    }

    @Transactional
    public void restore(long assetId, String previousStatus) {
        assets.updateStatus(assetId, "DELETING", previousStatus);
    }
}
