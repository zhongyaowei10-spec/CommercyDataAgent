package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.vo.storefront.CategoryVO;
import com.commerce.dataagent.domain.vo.storefront.ProductCardVO;
import com.commerce.dataagent.domain.vo.storefront.ProductDetailVO;
import com.commerce.dataagent.domain.vo.storefront.ProductPageVO;
import com.commerce.dataagent.service.storefront.StorefrontCatalogService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 游客可读的目录与详情；旧 /api/customer/catalog 保持原适配不变。 */
@RestController
public class PublicCatalogController {

    private final StorefrontCatalogService catalog;

    PublicCatalogController(StorefrontCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/api/public/catalog/categories")
    public List<CategoryVO> categories() {
        return catalog.categories();
    }

    @GetMapping("/api/public/catalog/products")
    public ProductPageVO products(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "12") int limit) {
        return catalog.products(keyword, categoryId, offset, limit);
    }

    @GetMapping("/api/public/catalog/products/{productId}")
    public ProductDetailVO detail(@PathVariable long productId) {
        return catalog.detail(productId);
    }

    @GetMapping("/api/public/catalog/weekly-recommendations")
    public List<ProductCardVO> weeklyRecommendations(){
        return catalog.weeklyRecommendations();
    }
}
