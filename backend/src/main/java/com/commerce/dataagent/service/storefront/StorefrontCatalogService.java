 package com.commerce.dataagent.service.storefront;

import com.commerce.dataagent.domain.dto.business.CatalogQuery;
import com.commerce.dataagent.domain.rule.storefront.StorefrontCatalogRules;
import com.commerce.dataagent.domain.vo.storefront.CategoryVO;
import com.commerce.dataagent.domain.vo.storefront.ProductCardVO;
import com.commerce.dataagent.domain.vo.storefront.ProductDetailVO;
import com.commerce.dataagent.domain.vo.storefront.ProductPageVO;
import com.commerce.dataagent.domain.po.storefront.PublicProductPO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CatalogMapper;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/** 游客目录：只读取已发布商品、启用分类与受控图片。 */
@Service
public class StorefrontCatalogService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalDate BASE_MONDAY = LocalDate.of(1970,1,5);
    private final Clock clock;

    private final CatalogMapper catalog;

    StorefrontCatalogService(CatalogMapper catalog,Clock clock) {
        this.clock = clock;
        this.catalog = catalog;
    }

    public List<CategoryVO> categories() {
        return catalog.listActiveCategories();
    }

    public List<ProductCardVO> weeklyRecommendations(){
        LocalDate today = LocalDate.now(
                clock.withZone(BUSINESS_ZONE));
        long weekIndex = ChronoUnit.WEEKS.between(BASE_MONDAY, today);

        return  catalog.listWeeklyRecommendations(weekIndex);
    }

    public ProductPageVO products(String keyword, Long categoryId, int offset, int limit) {
        CatalogQuery filter = query(keyword, categoryId, offset, limit);
        return new ProductPageVO(catalog.listPublicProducts(filter), catalog.countPublicProducts(filter), offset, limit);
    }

    @Transactional(readOnly = true)
    public ProductDetailVO detail(long productId) {
        PublicProductPO product = catalog.findPublicProduct(productId)
                .orElseThrow(() -> OrderFailure.missing("商品不存在或已下架。"));
        var skus = catalog.listPublicSkus(productId);
        if (skus.isEmpty()) {
            throw OrderFailure.missing("商品不存在或已下架。");
        }
        return new ProductDetailVO(product.id(), product.name(), product.description(),
                product.categoryName(), catalog.listPublicImages(productId), skus);
    }

    private static CatalogQuery query(String keyword, Long categoryId, int offset, int limit) {
        try {
            return StorefrontCatalogRules.normalize(keyword, categoryId, offset, limit);
        } catch (IllegalArgumentException invalid) {
            throw OrderFailure.invalid(invalid.getMessage());
        }
    }
}
