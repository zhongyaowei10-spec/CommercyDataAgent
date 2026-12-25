package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.customer.PasswordChangeRequest;
import com.commerce.dataagent.domain.dto.customer.ProfileUpdateRequest;
import com.commerce.dataagent.domain.vo.customer.CustomerProfileVO;
import com.commerce.dataagent.service.customer.CustomerAccountService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 顾客本人资料与密码维护，身份只取自服务端会话。 */
@RestController
@RequestMapping("/api/customer")
public class CustomerAccountController {

    private final CustomerAccountService accounts;

    CustomerAccountController(CustomerAccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/profile")
    CustomerProfileVO profile(Authentication authentication) {
        return accounts.profile(authentication.getName());
    }

    @PutMapping("/profile")
    CustomerProfileVO updateProfile(@RequestBody(required = false) ProfileUpdateRequest request,
                                    Authentication authentication) {
        return accounts.updateProfile(authentication.getName(), request);
    }

    /** 成功后凭据版本递增，该账号全部既有会话在下一个请求失效。 */
    @PutMapping("/password")
    ResponseEntity<Void> changePassword(@RequestBody(required = false) PasswordChangeRequest request,
                                       Authentication authentication) {
        accounts.changePassword(authentication.getName(), request);
        return ResponseEntity.noContent().build();
    }
}
