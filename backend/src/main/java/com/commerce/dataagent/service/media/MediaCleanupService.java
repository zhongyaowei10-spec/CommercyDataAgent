package com.commerce.dataagent.service.media;

import com.commerce.dataagent.domain.entity.MediaAsset;
import com.commerce.dataagent.exception.MediaFailure;
import com.commerce.dataagent.integration.storage.ImageStorage;
import com.commerce.dataagent.security.AnalyticsPermissions;
import java.io.IOException;
import org.springframework.stereotype.Service;

/** 引用保护与文件删除的编排；文件 I/O 不在数据库事务中执行。 */
@Service
public class MediaCleanupService {

    private final MediaCleanupTransactionService transactions;
    private final ImageStorage storage;

    MediaCleanupService(MediaCleanupTransactionService transactions, ImageStorage storage) {
        this.transactions = transactions;
        this.storage = storage;
    }

    /** 只有管理员可清理；状态先提交，文件删除失败时恢复为原状态并明确报错。 */
    public void cleanup(long assetId) {
        if (!AnalyticsPermissions.isAdmin()) {
            throw MediaFailure.invalid("只有管理员可以清理图片。");
        }
        MediaAsset asset = transactions.begin(assetId);
        try {
            storage.delete(asset.objectKey());
        } catch (IOException failure) {
            transactions.restore(assetId, asset.status());
            throw MediaFailure.conflict("删除图片文件失败，已恢复原状态：" + failure.getMessage());
        }
        transactions.finish(assetId);
    }
}
