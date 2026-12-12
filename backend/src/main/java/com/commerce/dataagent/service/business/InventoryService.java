package com.commerce.dataagent.service.business;

import com.commerce.dataagent.domain.po.business.InventoryPO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.BusinessMapper;
import com.commerce.dataagent.security.AnalyticsPermissions;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 当前余额和流水在同一个业务事务中变更；幂等键不允许复用不同载荷。 */
@Service
public class InventoryService {
    private final BusinessMapper mapper;
    private final Clock clock;

    public InventoryService(BusinessMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional
    public void adjust(long sku, int quantity, String reason, String remark, String key) {
        String actor = AnalyticsPermissions.requireOperator();
        if (quantity == 0 || reason == null || !Set.of("REPLENISH","COUNT","DAMAGE","OTHER").contains(reason)
                || remark == null || remark.isBlank() || remark.length()>500) {
            throw OrderFailure.invalid("请填写非零调整数量、有效原因和最多500字的备注。");
        }
        change(sku,"MANUAL_ADJUST",quantity,0,null,key,reason,remark,actor);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void change(long sku, String type, int delta, int reservedDelta, Long order, String key, String reason, String actor) {
        change(sku,type,delta,reservedDelta,order,key,reason,null,actor);
    }

    private void change(long sku, String type, int delta, int reservedDelta, Long order, String key,
                        String reason, String remark, String actor) {
        if (key==null || key.isBlank() || key.length()>100) {
            throw OrderFailure.invalid("请提供1至100字的幂等键。");
        }
        InventoryPO before = mapper.lockStock(sku);
        if (before==null) { throw OrderFailure.invalid("商品规格不存在。"); }
        Map<String,Object> existing = mapper.movement(sku,key);
        if (existing!=null) {
            if (!type.equals(existing.get("movement_type")) || ((Number)existing.get("stock_delta")).intValue()!=delta
                    || ((Number)existing.get("reserved_delta")).intValue()!=reservedDelta
                    || !Objects.equals(order, existing.get("order_id"))
                    || !Objects.equals(reason,existing.get("reason_code")) || !Objects.equals(remark,existing.get("remark"))) {
                throw OrderFailure.conflict("幂等键已用于不同的库存操作。");
            }
            return;
        }
        long after = (long)before.getStockQuantity()+delta;
        long reservedAfter = (long)before.getReservedQuantity()+reservedDelta;
        if (after>Integer.MAX_VALUE || reservedAfter>Integer.MAX_VALUE || reservedAfter<0 || after<reservedAfter) {
            throw OrderFailure.conflict("库存不足、预占不一致或数量超出上限。");
        }
        if (mapper.stock(sku,(int)after,(int)reservedAfter,before.getInventoryVersion(),clock.instant())!=1) {
            throw OrderFailure.conflict("库存已变化，请刷新。");
        }
        String role = actor==null ? "SYSTEM" : mapper.actorRole(actor);
        if (role==null) { throw OrderFailure.invalid("操作身份无效。"); }
        mapper.addMovement(before,type,delta,reservedDelta,(int)after,(int)reservedAfter,order,key,reason,remark,
                actor,role,order==null ? "INVENTORY" : "ORDER",clock.instant());
    }
}
