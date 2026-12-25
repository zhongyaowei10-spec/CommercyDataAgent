package com.commerce.dataagent.service.checkout;

import com.commerce.dataagent.domain.dto.AddressDTO;
import com.commerce.dataagent.domain.dto.checkout.PreviewRequest;
import com.commerce.dataagent.domain.entity.CustomerAddress;
import com.commerce.dataagent.domain.po.cart.CartRowPO;
import com.commerce.dataagent.domain.po.checkout.PreviewItemPO;
import com.commerce.dataagent.domain.po.checkout.PreviewPO;
import com.commerce.dataagent.domain.vo.checkout.CheckoutPreviewVO;
import com.commerce.dataagent.domain.vo.checkout.PriceChangeVO;
import com.commerce.dataagent.domain.vo.checkout.PreviewItemVO;
import com.commerce.dataagent.exception.PreviewFailure;
import com.commerce.dataagent.mapper.CartMapper;
import com.commerce.dataagent.mapper.CheckoutPreviewMapper;
import com.commerce.dataagent.mapper.CustomerAddressMapper;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 限时结算预览：冻结本人地址与选中条目修订，不预占库存。 */
@Service
public class PreviewService {

    static final Duration TTL = Duration.ofMinutes(10);

    private final CartMapper cart;
    private final CustomerAddressMapper addresses;
    private final CheckoutPreviewMapper previews;
    private final Clock clock;
    private final JsonMapper json;

    PreviewService(CartMapper cart, CustomerAddressMapper addresses, CheckoutPreviewMapper previews,
                   Clock clock, JsonMapper json) {
        this.cart = cart;
        this.addresses = addresses;
        this.previews = previews;
        this.clock = clock;
        this.json = json;
    }

    @Transactional
    public CheckoutPreviewVO create(String username, PreviewRequest request) {
        if (request == null) {
            throw PreviewFailure.invalid("请选择本人地址后生成预览。");
        }
        Long ownerId = cart.lockOwnerId(username);
        if (ownerId == null) {
            throw PreviewFailure.missing("顾客账号不存在。");
        }
        CustomerAddress address = addresses.findOwned(request.addressId(), ownerId);
        if (address == null) {
            throw PreviewFailure.invalid("收货地址不存在或不属于本人。");
        }
        List<CartRowPO> selected = cart.lockSelected(ownerId);
        if (selected.isEmpty()) {
            throw PreviewFailure.invalid("请先勾选要结算的商品。");
        }
        List<PriceChangeVO> changes = new ArrayList<>();
        List<CartRowPO> effective = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (CartRowPO row : selected) {
            boolean invalid = !row.categoryActive() || !"ACTIVE".equals(row.productStatus())
                    || !"ACTIVE".equals(row.skuStatus()) || row.availableQuantity() < row.quantity();
            if (invalid) {
                // 首次提示库存不足；顾客确认后剔除失效条目，失效条目仍留在购物车供删除。
                if (!request.excludeInvalid()) {
                    throw PreviewFailure.conflict("选中的商品库存不足或已下架，请调整或移除后重新预览。");
                }
                continue;
            }
            if (row.confirmedUnitPrice().compareTo(row.currentUnitPrice()) != 0) {
                changes.add(new PriceChangeVO(row.id(), row.skuId(), row.name(),
                        row.confirmedUnitPrice(), row.currentUnitPrice()));
            }
            CartRowPO current = row;
            if (row.confirmedUnitPrice().compareTo(row.currentUnitPrice()) != 0 && request.acceptPriceChanges()) {
                if (cart.acceptPrice(row.id(), ownerId, row.currentUnitPrice(), row.revision()) != 1) {
                    throw PreviewFailure.conflict("购物车已变化，请重新预览。");
                }
                current = withConfirmedPrice(row, row.currentUnitPrice(), row.revision() + 1);
            }
            effective.add(current);
            total = total.add(current.confirmedUnitPrice().multiply(BigDecimal.valueOf(current.quantity())));
        }
        if (effective.isEmpty()) {
            throw PreviewFailure.conflict("没有可结算的商品，请调整购物车。");
        }
        if (!changes.isEmpty() && !request.acceptPriceChanges()) {
            throw PreviewFailure.priceChange("商品售价已变化，请确认当前价后再生成预览。", changes);
        }

        AddressDTO snapshot = new AddressDTO(address.recipient(), address.phone(), address.street());
        String snapshotJson;
        try {
            snapshotJson = json.writeValueAsString(snapshot);
        } catch (tools.jackson.core.JacksonException failure) {
            throw new IllegalStateException("地址快照序列化失败。", failure);
        }
        Instant expiresAt = clock.instant().plus(TTL);
        long previewId = previews.insertPreview(ownerId, address.id(), address.revision(),
                snapshotJson, total, expiresAt);
        for (CartRowPO row : effective) {
            previews.insertItem(previewId, row.id(), row.skuId(), row.revision(), row.quantity(),
                    row.confirmedUnitPrice(), row.confirmedUnitPrice().multiply(BigDecimal.valueOf(row.quantity())));
        }
        List<PreviewItemVO> items = new ArrayList<>();
        for (CartRowPO row : effective) {
            items.add(new PreviewItemVO(row.id(), row.skuId(), row.name(), row.specification(),
                    row.quantity(), row.confirmedUnitPrice(),
                    row.confirmedUnitPrice().multiply(BigDecimal.valueOf(row.quantity())), row.revision()));
        }
        return new CheckoutPreviewVO(previewId, address.id(), address.revision(), snapshot,
                items, total, BigDecimal.ZERO, expiresAt, List.of());
    }

    public CheckoutPreviewVO get(String username, long previewId) {
        Long ownerId = cart.findOwnerId(username);
        PreviewPO preview = previews.findPreview(previewId)
                .orElseThrow(() -> PreviewFailure.missing("结算预览不存在。"));
        if (ownerId == null || preview.ownerId() != ownerId) {
            throw PreviewFailure.missing("结算预览不存在。");
        }
        if (!"ACTIVE".equals(preview.status()) || !preview.expiresAt().isAfter(clock.instant())) {
            throw PreviewFailure.conflict("结算预览已失效，请重新预览。");
        }
        return view(preview, previews.listItems(previewId));
    }

    private static CartRowPO withConfirmedPrice(CartRowPO row, BigDecimal price, int revision) {
        return new CartRowPO(row.id(), row.ownerId(), row.skuId(), row.skuCode(), row.name(),
                row.categoryName(), row.specification(), row.quantity(), row.selected(), price,
                row.currentUnitPrice(), row.availableQuantity(), revision, row.skuStatus(),
                row.productStatus(), row.categoryActive());
    }

    private CheckoutPreviewVO view(PreviewPO preview, List<PreviewItemPO> rows) {
        List<PreviewItemVO> items = new ArrayList<>();
        for (PreviewItemPO row : rows) {
            items.add(new PreviewItemVO(row.cartItemId(), row.skuId(), row.name(), row.specification(),
                    row.quantity(), row.unitPrice(), row.lineAmount(), row.itemRevision()));
        }
        AddressDTO address;
        try {
            address = json.readValue(preview.addressJson(), AddressDTO.class);
        } catch (tools.jackson.core.JacksonException failure) {
            throw new IllegalStateException("地址快照读取失败。", failure);
        }
        return new CheckoutPreviewVO(preview.id(), preview.addressId(), preview.addressRevision(),
                address, items, preview.totalAmount(), BigDecimal.ZERO, preview.expiresAt(), List.of());
    }
}
