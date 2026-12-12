package com.commerce.dataagent.service.business;

import com.commerce.dataagent.domain.dto.business.CatalogRequest;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.BusinessMapper;
import com.commerce.dataagent.security.AnalyticsPermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 商品目录维护与结算目录锁；分类是商品权威值，SKU兼容列同步更新。 */
@Service
public class CatalogService {
    private final BusinessMapper mapper;
    private final InventoryService inventory;
    private final Clock clock;

    public CatalogService(BusinessMapper mapper, InventoryService inventory, Clock clock) {
        this.mapper=mapper; this.inventory=inventory; this.clock=clock;
    }

    public Map<String,Object> list() {
        AnalyticsPermissions.requireOperatorOrAdmin();
        return Map.of("categories",mapper.categories(),"products",mapper.products(),"skus",mapper.skus(),"limit",200);
    }

    public List<Map<String,Object>> movements(long sku, long after) {
        AnalyticsPermissions.requireOperatorOrAdmin();
        if (sku<=0 || after<0) { throw OrderFailure.invalid("流水分页参数无效。"); }
        return mapper.movements(sku,after);
    }

    @Transactional
    public long saveCategory(Long id, CatalogRequest r) {
        AnalyticsPermissions.requireOperatorOrAdmin(); validate(r,id==null);
        if (id==null) { mapper.createCategory(r); return mapper.lastId(); }
        if (mapper.lockCategory(id)==null) { throw OrderFailure.invalid("分类不存在。"); }
        mapper.updateCategory(id,r.getName(),"ACTIVE".equals(r.getStatus()));
        return id;
    }

    @Transactional
    public long saveProduct(Long id, CatalogRequest r) {
        AnalyticsPermissions.requireOperatorOrAdmin(); validate(r,id==null);
        if (r.getCategoryId()==null) { throw OrderFailure.invalid("请选择分类。"); }
        Set<Long> categories = new TreeSet<>(); categories.add(r.getCategoryId());
        Long old = id==null ? null : mapper.productCategory(id);
        if (id!=null && old==null) { throw OrderFailure.invalid("商品不存在。"); }
        if (old!=null) { categories.add(old); }
        for (Long category:categories) {
            Map<String,Object> locked=mapper.lockCategory(category);
            boolean changingCategory=id==null || !r.getCategoryId().equals(old);
            if (locked==null || (changingCategory && category.equals(r.getCategoryId()) && !Boolean.TRUE.equals(locked.get("active")))) {
                throw OrderFailure.conflict("目标分类不存在或已停用。");
            }
        }
        if (id==null) { mapper.createProduct(r); return mapper.lastId(); }
        Map<String,Object> product=mapper.lockProduct(id);
        if (((Number)product.get("category_id")).longValue()!=old) { throw OrderFailure.conflict("商品分类已变化，请重试。"); }
        mapper.lockProductSkus(id);
        mapper.updateProduct(id,r); mapper.productCategoryChanged(id,r.getCategoryId());
        return id;
    }

    @Transactional
    public long saveSku(Long id, CatalogRequest r) {
        String actor=AnalyticsPermissions.requireOperator(); validate(r,id==null);
        if (r.getProductId()==null || r.getUnitPrice()==null || r.getUnitPrice().signum()<0
                || r.getUnitPrice().scale()>2 || r.getUnitPrice().compareTo(new java.math.BigDecimal("9999999999.99"))>0) {
            throw OrderFailure.invalid("请选择商品并填写两位小数的非负售价。");
        }
        Long category=mapper.productCategory(r.getProductId());
        Map<String,Object> lockedCategory=category==null ? null : mapper.lockCategory(category);
        if (lockedCategory==null) { throw OrderFailure.invalid("所属商品不存在。"); }
        Map<String,Object> product=mapper.lockProduct(r.getProductId());
        if (((Number)product.get("category_id")).longValue()!=category) { throw OrderFailure.conflict("商品分类已变化，请重试。"); }
        r.setCategoryId(category);
        if (id==null) {
            if (!Boolean.TRUE.equals(lockedCategory.get("active")) || !"ACTIVE".equals(product.get("status"))) { throw OrderFailure.conflict("所属分类或商品已停用。"); }
            mapper.createSku(r,clock.instant()); long sku=mapper.lastId();
            inventory.change(sku,"OPENING",0,0,null,"opening",null,actor);
            return sku;
        }
        mapper.lockStock(id);
        Map<String,Object> sku=mapper.reference(id);
        if (sku==null || ((Number)sku.get("product_id")).longValue()!=r.getProductId()) {
            throw OrderFailure.invalid("规格不存在或不属于该商品。");
        }
        mapper.updateSku(id,r); return id;
    }

    /** 调用方已开启下单事务；目录可能变更时拒绝重试，不反向抢锁。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public void lockForCheckout(List<Long> ids) {
        Set<Long> categories=new TreeSet<>(); Set<Long> products=new TreeSet<>();
        List<Map<String,Object>> references=new ArrayList<>();
        for (Long id:ids) {
            Map<String,Object> r=mapper.reference(id);
            if (r==null) { throw OrderFailure.conflict("商品已不可用。"); }
            references.add(r); categories.add(((Number)r.get("category_id")).longValue());
            products.add(((Number)r.get("product_id")).longValue());
        }
        for (Long id:categories) {
            Map<String,Object> r=mapper.lockCategory(id);
            if (r==null || !Boolean.TRUE.equals(r.get("active"))) { throw OrderFailure.conflict("分类已停用。"); }
        }
        for (Long id:products) {
            Map<String,Object> r=mapper.lockProduct(id);
            if (r==null || !"ACTIVE".equals(r.get("status")) || !categories.contains(((Number)r.get("category_id")).longValue())) {
                throw OrderFailure.conflict("商品已停用或分类发生变化。");
            }
        }
    }

    private void validate(CatalogRequest r, boolean create) {
        if (r==null || r.getName()==null || r.getName().isBlank() || r.getName().length()>100
                || (create && (r.getCode()==null || !r.getCode().matches("[A-Za-z0-9_-]{1,40}")))
                || !Set.of("ACTIVE","INACTIVE").contains(String.valueOf(r.getStatus()))
                || r.getDescription()==null || r.getDescription().length()>2000
                || r.getSpecification()==null || r.getSpecification().length()>300) {
            throw OrderFailure.invalid("商品名称、编码、状态或描述无效。");
        }
        r.setName(r.getName().strip());
    }
}
