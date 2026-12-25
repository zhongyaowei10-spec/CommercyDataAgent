package com.commerce.dataagent.service.checkout;

import com.commerce.dataagent.domain.dto.checkout.SubmissionRequest;
import com.commerce.dataagent.domain.po.checkout.PreviewItemPO;
import com.commerce.dataagent.domain.po.checkout.PreviewPO;
import com.commerce.dataagent.domain.po.checkout.SubmissionPO;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.exception.PreviewFailure;
import com.commerce.dataagent.mapper.CartMapper;
import com.commerce.dataagent.mapper.CheckoutPreviewMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/** 幂等提交编排：先查已有结果再校验预览消费，唯一键竞争后独立事务读取已提交订单。 */
@Service
public class CheckoutSubmissionService {

    private final CartMapper cart;
    private final CheckoutPreviewMapper previews;
    private final CheckoutSubmissionTransactionService transactions;

    CheckoutSubmissionService(CartMapper cart, CheckoutPreviewMapper previews,
                              CheckoutSubmissionTransactionService transactions) {
        this.cart = cart;
        this.previews = previews;
        this.transactions = transactions;
    }

    public OrderDetailVO create(String username, SubmissionRequest request) {
        if (request == null || request.idempotencyKey() == null
                || request.idempotencyKey().isBlank() || request.idempotencyKey().length() > 100) {
            throw PreviewFailure.invalid("请提供 1 至 100 字的幂等键。");
        }
        Long ownerId = cart.findOwnerId(username);
        if (ownerId == null) {
            throw PreviewFailure.missing("顾客账号不存在。");
        }
        PreviewPO preview = previews.findPreview(request.previewId())
                .orElseThrow(() -> PreviewFailure.missing("结算预览不存在。"));
        if (preview.ownerId() != ownerId) {
            throw PreviewFailure.missing("结算预览不存在。");
        }
        String digest = digest(preview, previews.listItems(request.previewId()));
        Optional<SubmissionPO> existing = transactions.findSubmission(ownerId, request.idempotencyKey());
        if (existing.isPresent()) {
            return transactions.loadResult(username, request.idempotencyKey(), digest);
        }
        try {
            return transactions.submit(username, request.previewId(), request.idempotencyKey(), digest);
        } catch (DuplicateKeyException race) {
            // PG 唯一键冲突会使当前事务不可用，必须在独立事务中读取已提交结果。
            return transactions.loadResult(username, request.idempotencyKey(), digest);
        }
    }

    private static String digest(PreviewPO preview, List<PreviewItemPO> items) {
        StringBuilder canonical = new StringBuilder().append(preview.id()).append('|')
                .append(preview.addressJson()).append('|').append(preview.totalAmount());
        for (PreviewItemPO item : items) {
            canonical.append('|').append(item.cartItemId()).append(':').append(item.skuId())
                    .append(':').append(item.quantity()).append(':').append(item.unitPrice())
                    .append(':').append(item.itemRevision());
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("当前 JDK 缺少 SHA-256。", impossible);
        }
    }
}
