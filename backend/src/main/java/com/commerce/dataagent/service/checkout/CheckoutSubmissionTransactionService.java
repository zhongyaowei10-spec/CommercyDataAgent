package com.commerce.dataagent.service.checkout;

import com.commerce.dataagent.domain.dto.AddressDTO;
import com.commerce.dataagent.domain.dto.CheckoutRequest;
import com.commerce.dataagent.domain.entity.CustomerAddress;
import com.commerce.dataagent.domain.po.SkuPO;
import com.commerce.dataagent.domain.po.cart.CartRowPO;
import com.commerce.dataagent.domain.po.checkout.PreviewItemPO;
import com.commerce.dataagent.domain.po.checkout.PreviewPO;
import com.commerce.dataagent.domain.po.checkout.SubmissionPO;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.exception.PreviewFailure;
import com.commerce.dataagent.mapper.CartMapper;
import com.commerce.dataagent.mapper.CatalogMapper;
import com.commerce.dataagent.mapper.CheckoutPreviewMapper;
import com.commerce.dataagent.mapper.CustomerAddressMapper;
import com.commerce.dataagent.service.business.CatalogService;
import com.commerce.dataagent.service.order.CheckoutService;
import com.commerce.dataagent.service.order.OrderQueryService;
import tools.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 幂等提交的短事务步骤：领取幂等键 → 锁账号/预览/购物车/目录 → 下单/预占/移除选中/消费预览。
 * 锁序固定为 accounts → checkout_submissions → checkout_previews → cart_items → categories → products → skus，
 * 与地址、购物车和目录写入无反向依赖。
 */
@Service
public class CheckoutSubmissionTransactionService {

    private final CartMapper cart;
    private final CatalogMapper catalogMapper;
    private final CheckoutPreviewMapper previews;
    private final CustomerAddressMapper addresses;
    private final CatalogService catalog;
    private final CheckoutService checkout;
    private final OrderQueryService queries;
    private final Clock clock;
    private final JsonMapper json;

    CheckoutSubmissionTransactionService(CartMapper cart, CatalogMapper catalogMapper,
                                         CheckoutPreviewMapper previews, CustomerAddressMapper addresses,
                                         CatalogService catalog,
                                         CheckoutService checkout, OrderQueryService queries,
                                         Clock clock, JsonMapper json) {
        this.cart = cart;
        this.catalogMapper = catalogMapper;
        this.previews = previews;
        this.addresses = addresses;
        this.catalog = catalog;
        this.checkout = checkout;
        this.queries = queries;
        this.clock = clock;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public Optional<SubmissionPO> findSubmission(long ownerId, String key) {
        return previews.findSubmission(ownerId, key);
    }

    @Transactional
    public OrderDetailVO submit(String username, long previewId, String key, String digest) {
        Long ownerId = cart.findOwnerId(username);
        if (ownerId == null) {
            throw PreviewFailure.missing("顾客账号不存在。");
        }
        if (previews.insertSubmission(ownerId, key, digest, previewId) != 1) {
            throw new DuplicateKeyException("并发重复提交，稍后读取已提交结果。");
        }
        // 领取幂等键后锁账号，保证同一顾客的购物车与地址变更不会与提交交错。
        cart.lockOwnerId(username);
        PreviewPO preview = previews.lockPreview(previewId)
                .orElseThrow(() -> PreviewFailure.missing("结算预览不存在。"));
        if (preview.ownerId() != ownerId) {
            throw PreviewFailure.missing("结算预览不存在。");
        }
        if (!"ACTIVE".equals(preview.status()) || preview.consumedOrderNumber() != null
                || !preview.expiresAt().isAfter(clock.instant())) {
            throw PreviewFailure.conflict("结算预览已失效，请重新预览。");
        }
        CustomerAddress address = addresses.findOwned(preview.addressId(), ownerId);
        if (address == null || address.revision() != preview.addressRevision()) {
            throw PreviewFailure.conflict("收货地址已变化，请重新预览。");
        }

        List<CartRowPO> selected = cart.lockSelected(ownerId);
        List<PreviewItemPO> items = previews.listItems(previewId);
        verifyCartMatchesPreview(selected, items);

        SortedMap<Long, PreviewItemPO> ordered = new TreeMap<>();
        for (PreviewItemPO item : items) {
            ordered.put(item.skuId(), item);
        }
        List<CheckoutRequest.RequestedItem> requested = new ArrayList<>();
        for (PreviewItemPO item : ordered.values()) {
            requested.add(new CheckoutRequest.RequestedItem(item.skuId(), item.quantity(), item.unitPrice()));
        }
        catalog.lockForCheckout(new ArrayList<>(ordered.keySet()));
        for (PreviewItemPO item : ordered.values()) {
            SkuPO sku = catalogMapper.lock(item.skuId());
            if (sku == null || !sku.unitPrice().equals(item.unitPrice())
                    || sku.availableQuantity() < item.quantity()) {
                throw PreviewFailure.conflict("商品售价或可售库存已变化，请重新预览。");
            }
        }

        AddressDTO snapshot = readAddress(preview.addressJson());
        OrderDetailVO order = checkout.create(username, new CheckoutRequest(requested, snapshot));
        List<Long> committedCartIds = new ArrayList<>();
        for (PreviewItemPO item : items) {
            committedCartIds.add(item.cartItemId());
        }
        cart.deleteSelectedIds(ownerId, committedCartIds);
        if (previews.consume(previewId, order.orderNumber()) != 1) {
            throw PreviewFailure.conflict("结算预览已被消费，请重新预览。");
        }
        if (previews.completeSubmission(ownerId, key, order.orderNumber()) != 1) {
            throw PreviewFailure.conflict("结算提交状态冲突。");
        }
        return order;
    }

    @Transactional(readOnly = true)
    public OrderDetailVO loadResult(String username, String key, String digest) {
        Long ownerId = cart.findOwnerId(username);
        if (ownerId == null) {
            throw PreviewFailure.missing("顾客账号不存在。");
        }
        SubmissionPO submission = previews.findSubmission(ownerId, key)
                .orElseThrow(() -> PreviewFailure.conflict("结算提交尚未完成，请重试。"));
        if (!digest.equals(submission.requestDigest())) {
            throw PreviewFailure.conflict("同一幂等键不能用于不同的结算内容。");
        }
        if (submission.orderNumber() == null || !"DONE".equals(submission.status())) {
            throw PreviewFailure.conflict("结算提交仍在进行中，请稍后重试。");
        }
        return queries.owned(submission.orderNumber(), username);
    }

    private static void verifyCartMatchesPreview(List<CartRowPO> selected, List<PreviewItemPO> items) {
        Map<Long, CartRowPO> byCartItem = new java.util.HashMap<>();
        for (CartRowPO row : selected) {
            byCartItem.put(row.id(), row);
        }
        if (selected.size() < items.size()) {
            throw PreviewFailure.conflict("购物车条目已变化，请重新预览。");
        }
        for (PreviewItemPO item : items) {
            CartRowPO row = byCartItem.get(item.cartItemId());
            if (row == null || row.skuId() != item.skuId() || row.quantity() != item.quantity()
                    || row.revision() != item.itemRevision()
                    || row.confirmedUnitPrice().compareTo(item.unitPrice()) != 0) {
                throw PreviewFailure.conflict("购物车条目或修订已变化，请重新预览。");
            }
        }
        for (CartRowPO row : selected) {
            if (!byCartItem.containsKey(row.id()) || previewContains(items, row.id())) {
                continue;
            }
            // 预览未纳入的勾选条目只能是库存不足或已下架，保持原样供顾客删除。
            boolean invalid = !row.categoryActive() || !"ACTIVE".equals(row.productStatus())
                    || !"ACTIVE".equals(row.skuStatus()) || row.availableQuantity() < row.quantity();
            if (!invalid) {
                throw PreviewFailure.conflict("购物车条目已变化，请重新预览。");
            }
        }
    }

    private static boolean previewContains(List<PreviewItemPO> items, long cartItemId) {
        for (PreviewItemPO item : items) {
            if (item.cartItemId() == cartItemId) {
                return true;
            }
        }
        return false;
    }

    private AddressDTO readAddress(String jsonText) {
        try {
            return json.readValue(jsonText, AddressDTO.class);
        } catch (tools.jackson.core.JacksonException failure) {
            throw new IllegalStateException("地址快照读取失败。", failure);
        }
    }
}
