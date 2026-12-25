package com.commerce.dataagent.service.media;

import com.commerce.dataagent.domain.dto.media.MediaAssetDraft;
import com.commerce.dataagent.domain.rule.media.ImageRules;
import com.commerce.dataagent.domain.rule.media.ImageRules.Inspection;
import com.commerce.dataagent.domain.rule.media.MediaLimits;
import com.commerce.dataagent.domain.vo.media.MediaAssetVO;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.integration.storage.ImageStorage;
import com.commerce.dataagent.mapper.MediaAssetMapper;
import java.io.IOException;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** 上传校验、临时文件补偿与资产状态落库；文件 I/O 不包在长事务中。 */
@Service
public class ImageUploadService {

    private final MediaAssetMapper assets;
    private final ImageStorage storage;
    private final MediaLimits limits;

    ImageUploadService(MediaAssetMapper assets, ImageStorage storage, MediaLimits limits) {
        this.assets = assets;
        this.storage = storage;
        this.limits = limits;
    }

    /** 校验内容后先落 UPLOADING 记录，再在事务外写文件，最后短事务置为待关联。 */
    public MediaAssetVO upload(String username, byte[] data, String contentType) {
        Inspection inspection;
        try {
            inspection = ImageRules.inspect(data, contentType, limits);
        } catch (IllegalArgumentException invalid) {
            throw MediaFailure.invalid(invalid.getMessage());
        }
        Long ownerId = assets.findAccountId(username);
        if (ownerId == null) {
            throw MediaFailure.missing("上传账号不存在。");
        }
        String objectKey = UUID.randomUUID() + "." + inspection.format().extension();
        MediaAssetDraft draft = new MediaAssetDraft(objectKey, inspection.format().name(), data.length,
                inspection.width(), inspection.height(), inspection.sha256(), "UPLOADING", ownerId);
        long assetId = assets.insert(draft);

        try {
            storage.writeTemporary(objectKey, data);
            storage.promote(objectKey);
        } catch (IOException failure) {
            removeCommittedFiles(objectKey);
            assets.markUploadFailed(assetId, limitReason(failure.getMessage()));
            throw MediaFailure.invalid("图片写入失败：" + failure.getMessage());
        }
        if (assets.updateStatus(assetId, "UPLOADING", "READY_UNBOUND") != 1) {
            removeCommittedFiles(objectKey);
            assets.markUploadFailed(assetId, "图片状态更新失败");
            throw MediaFailure.conflict("图片状态更新失败，请重新上传。");
        }
        return new MediaAssetVO(assetId, "/api/media/" + assetId, inspection.format().name(),
                inspection.width(), inspection.height(), data.length, "READY_UNBOUND");
    }

    private void removeCommittedFiles(String objectKey) {
        try {
            storage.delete(objectKey);
        } catch (IOException ignored) {
            // 补偿失败保留 UPLOAD_FAILED 记录，由人工核对清单处理，不伪报成功。
        }
    }

    private static String limitReason(String message) {
        String reason = message == null ? "图片写入失败" : message;
        return reason.length() > 200 ? reason.substring(0, 200) : reason;
    }
}
