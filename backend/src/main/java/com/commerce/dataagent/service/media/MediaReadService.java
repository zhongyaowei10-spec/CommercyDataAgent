package com.commerce.dataagent.service.media;

import com.commerce.dataagent.domain.entity.MediaAsset;
import com.commerce.dataagent.domain.rule.media.ImageRules.Format;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.integration.storage.ImageStorage;
import com.commerce.dataagent.mapper.MediaAssetMapper;
import com.commerce.dataagent.mapper.ProductMediaMapper;
import com.commerce.dataagent.security.AnalyticsPermissions;
import java.io.IOException;
import org.springframework.stereotype.Service;

/** 按已发布商品关联或后台角色判定单张图片的可读性。 */
@Service
public class MediaReadService {

    /** 受控读取结果，只含字节与内容类型。 */
    public record MediaContent(byte[] data, String contentType) {
    }

    private final MediaAssetMapper assets;
    private final ProductMediaMapper productMedia;
    private final ImageStorage storage;

    MediaReadService(MediaAssetMapper assets, ProductMediaMapper productMedia, ImageStorage storage) {
        this.assets = assets;
        this.productMedia = productMedia;
        this.storage = storage;
    }

    /** 游客仅可读已发布商品引用的图片；后台角色可读待关联图片但不读已删除文件。 */
    public MediaContent read(long assetId) {
        MediaAsset asset = assets.find(assetId)
                .orElseThrow(() -> MediaFailure.missing("图片不存在。"));
        if ("DELETING".equals(asset.status()) || "DELETED".equals(asset.status())) {
            throw MediaFailure.missing("图片不可访问。");
        }
        if (!AnalyticsPermissions.isOperatorOrAdmin() && productMedia.publishedProduct(assetId) == null) {
            throw MediaFailure.missing("图片不可访问。");
        }
        try {
            Format format = Format.valueOf(asset.format());
            return new MediaContent(storage.read(asset.objectKey()), format.contentType());
        } catch (IOException failure) {
            throw MediaFailure.missing("图片文件不可用。");
        }
    }
}
