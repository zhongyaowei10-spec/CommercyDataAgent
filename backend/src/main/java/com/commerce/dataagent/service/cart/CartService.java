package com.commerce.dataagent.service.cart;

import com.commerce.dataagent.domain.po.cart.CartRowPO;
import com.commerce.dataagent.domain.rule.cart.CartRules;
import com.commerce.dataagent.domain.vo.cart.CartItemVO;
import com.commerce.dataagent.exception.CartFailure;
import com.commerce.dataagent.mapper.CartMapper;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 登录顾客持久购物车：按账号串行化写入、按修订号保护并发，不预占库存。 */
@Service
public class CartService {

    private final CartMapper cart;

    CartService(CartMapper cart) {
        this.cart = cart;
    }

    public List<CartItemVO> list(String username) {
        List<CartItemVO> views = new java.util.ArrayList<>();
        for (CartRowPO row : cart.listOwned(lockOwner(username))) {
            views.add(toView(row));
        }
        return views;
    }

    @Transactional
    public CartItemVO add(String username, long skuId, int quantity) {
        int amount = requireQuantity(quantity);
        long ownerId = lockOwner(username);
        BigDecimal current = currentPrice(skuId);
        List<CartRowPO> existing = cart.listOwned(ownerId);
        for (CartRowPO row : existing) {
            if (row.skuId() == skuId) {
                int merged = Math.min(CartRules.MAX_QUANTITY, row.quantity() + amount);
                requireAffected(cart.updateQuantity(row.id(), ownerId, merged, current, row.revision()));
                return cart.findItem(ownerId, row.id()).map(CartService::toView)
                        .orElseThrow(() -> CartFailure.missing("购物车条目不存在。"));
            }
        }
        if (existing.size() >= CartRules.MAX_ITEMS || cart.countOwned(ownerId) >= CartRules.MAX_ITEMS) {
            throw CartFailure.invalid("购物车最多保存 100 种商品。");
        }
        long itemId = cart.insert(ownerId, skuId, amount, current);
        return cart.findItem(ownerId, itemId).map(CartService::toView)
                .orElseThrow(() -> CartFailure.missing("购物车条目不存在。"));
    }

    @Transactional
    public CartItemVO updateQuantity(String username, long itemId, int quantity, int revision) {
        int amount = requireQuantity(quantity);
        int expectedRevision = requireRevision(revision);
        long ownerId = lockOwner(username);
        CartRowPO row = requireRow(ownerId, itemId);
        if ("UNAVAILABLE".equals(toView(row).issue())) {
            throw CartFailure.conflict("该商品已下架，请从购物车移除。");
        }
        BigDecimal current = currentPrice(row.skuId());
        requireAffected(cart.updateQuantity(itemId, ownerId, amount, current, expectedRevision));
        return toView(new CartRowPO(row.id(), ownerId, row.skuId(), row.skuCode(), row.name(),
                row.categoryName(), row.specification(), amount, row.selected(), current, current,
                row.availableQuantity(), expectedRevision + 1, row.skuStatus(), row.productStatus(),
                row.categoryActive()));
    }

    @Transactional
    public CartItemVO updateSelected(String username, long itemId, boolean selected, int revision) {
        int expectedRevision = requireRevision(revision);
        long ownerId = lockOwner(username);
        CartRowPO row = requireRow(ownerId, itemId);
        if (selected && "UNAVAILABLE".equals(toView(row).issue())) {
            throw CartFailure.conflict("失效商品不能参与结算，请先移除。");
        }
        requireAffected(cart.updateSelected(itemId, ownerId, selected, expectedRevision));
        return toView(new CartRowPO(row.id(), ownerId, row.skuId(), row.skuCode(), row.name(),
                row.categoryName(), row.specification(), row.quantity(), selected, row.confirmedUnitPrice(),
                row.currentUnitPrice(), row.availableQuantity(), expectedRevision + 1, row.skuStatus(),
                row.productStatus(), row.categoryActive()));
    }

    @Transactional
    public void delete(String username, long itemId, int revision) {
        int expectedRevision = requireRevision(revision);
        long ownerId = lockOwner(username);
        requireAffected(cart.deleteOwned(itemId, ownerId, expectedRevision));
    }

    @Transactional
    public void deleteSelected(String username) {
        cart.deleteSelected(lockOwner(username));
    }

    private static int requireQuantity(int quantity) {
        try {
            return CartRules.requireQuantity(quantity);
        } catch (IllegalArgumentException invalid) {
            throw CartFailure.invalid(invalid.getMessage());
        }
    }

    private static int requireRevision(int revision) {
        try {
            return CartRules.requireRevision(revision);
        } catch (IllegalArgumentException invalid) {
            throw CartFailure.invalid(invalid.getMessage());
        }
    }

    private BigDecimal currentPrice(long skuId) {
        return cart.findCurrentPrice(skuId)
                .orElseThrow(() -> CartFailure.invalid("商品规格不存在或已停用。"));
    }

    private static void requireAffected(int affected) {
        if (affected != 1) {
            throw CartFailure.conflict("购物车已变化，请刷新后重试。");
        }
    }

    private static CartItemVO toView(CartRowPO row) {
        String issue = null;
        if (!row.categoryActive() || !"ACTIVE".equals(row.productStatus()) || !"ACTIVE".equals(row.skuStatus())) {
            issue = "UNAVAILABLE";
        } else if (row.availableQuantity() <= 0) {
            issue = "OUT_OF_STOCK";
        } else if (row.confirmedUnitPrice().compareTo(row.currentUnitPrice()) != 0) {
            issue = "PRICE_CHANGED";
        }
        return new CartItemVO(row.id(), row.skuId(), row.skuCode(), row.name(), row.categoryName(),
                row.specification(), row.confirmedUnitPrice(), row.currentUnitPrice(), row.quantity(),
                row.availableQuantity(), row.selected(), row.revision(), issue);
    }

    private CartRowPO requireRow(long ownerId, long itemId) {
        for (CartRowPO row : cart.listOwned(ownerId)) {
            if (row.id() == itemId) {
                return row;
            }
        }
        throw CartFailure.missing("购物车条目不存在。");
    }

    private long lockOwner(String username) {
        Long ownerId = cart.lockOwnerId(username);
        if (ownerId == null) {
            throw CartFailure.missing("顾客账号不存在。");
        }
        return ownerId;
    }
}
