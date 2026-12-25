package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.cart.CartAddRequest;
import com.commerce.dataagent.domain.dto.cart.CartSelectionRequest;
import com.commerce.dataagent.domain.dto.cart.CartUpdateRequest;
import com.commerce.dataagent.domain.vo.cart.CartItemVO;
import com.commerce.dataagent.exception.CartFailure;
import com.commerce.dataagent.service.cart.CartService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 登录顾客本人购物车入口，所有条目归属由服务端身份决定。 */
@RestController
@RequestMapping("/api/customer/cart")
public class CartController {

    private final CartService cart;

    CartController(CartService cart) {
        this.cart = cart;
    }

    @GetMapping
    public List<CartItemVO> list(Authentication authentication) {
        return cart.list(authentication.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CartItemVO add(@RequestBody CartAddRequest request, Authentication authentication) {
        if (request == null) {
            throw CartFailure.invalid("请填写商品规格与数量。");
        }
        return cart.add(authentication.getName(), request.skuId(), request.quantity());
    }

    @PutMapping("/items/{itemId}")
    public CartItemVO updateQuantity(@PathVariable long itemId, @RequestBody CartUpdateRequest request,
                                     Authentication authentication) {
        if (request == null) {
            throw CartFailure.invalid("请填写数量与修订号。");
        }
        return cart.updateQuantity(authentication.getName(), itemId, request.quantity(), request.revision());
    }

    @PutMapping("/items/{itemId}/selected")
    public CartItemVO updateSelected(@PathVariable long itemId, @RequestBody CartSelectionRequest request,
                                     Authentication authentication) {
        if (request == null) {
            throw CartFailure.invalid("请填写勾选状态与修订号。");
        }
        return cart.updateSelected(authentication.getName(), itemId, request.selected(), request.revision());
    }

    @DeleteMapping("/items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long itemId, @RequestParam int revision, Authentication authentication) {
        cart.delete(authentication.getName(), itemId, revision);
    }
}
