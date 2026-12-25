package com.commerce.dataagent.config;

import com.commerce.dataagent.config.PublicCatalogSecurityTest.TestSecurity;
import com.commerce.dataagent.controller.PublicCatalogController;
import com.commerce.dataagent.domain.vo.storefront.CategoryVO;
import com.commerce.dataagent.domain.vo.storefront.ProductDetailVO;
import com.commerce.dataagent.domain.vo.storefront.ProductPageVO;
import com.commerce.dataagent.mapper.AccountMapper;
import com.commerce.dataagent.service.storefront.StorefrontCatalogService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 公开目录只开放 GET，且不需要登录。 */
@WebMvcTest(PublicCatalogController.class)
@ContextConfiguration(classes = {SecurityConfiguration.class, PublicCatalogController.class, TestSecurity.class})
class PublicCatalogSecurityTest {

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class TestSecurity {
    }

    @Autowired MockMvc mvc;
    @MockitoBean AccountMapper accounts;
    @MockitoBean StorefrontCatalogService catalog;

    @Test
    void guestsCanReadCategoriesProductsAndDetail() throws Exception {
        when(catalog.categories()).thenReturn(List.of(new CategoryVO(1L, "家居", "HOME")));
        when(catalog.products(anyString(), any(), anyInt(), anyInt())).thenReturn(new ProductPageVO(List.of(), 0, 0, 12));
        when(catalog.detail(1L)).thenReturn(new ProductDetailVO(1L, "商品", "描述", "家居", List.of(), List.of()));

        mvc.perform(get("/api/public/catalog/categories"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("家居"));
        mvc.perform(get("/api/public/catalog/products").param("keyword", "收纳"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/public/catalog/products/1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("商品"));
    }

    @Test
    void publicCatalogDoesNotOpenWriteMethods() throws Exception {
        mvc.perform(post("/api/public/catalog/products")).andExpect(status().is4xxClientError());
        verifyNoInteractions(catalog);
    }
}
