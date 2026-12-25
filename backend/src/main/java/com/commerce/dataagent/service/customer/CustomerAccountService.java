package com.commerce.dataagent.service.customer;

import com.commerce.dataagent.domain.dto.customer.PasswordChangeRequest;
import com.commerce.dataagent.domain.dto.customer.ProfileUpdateRequest;
import com.commerce.dataagent.domain.dto.customer.RegisterRequest;
import com.commerce.dataagent.domain.po.AccountCredentialsPO;
import com.commerce.dataagent.domain.po.AccountProfilePO;
import com.commerce.dataagent.domain.rule.customer.CustomerAccountRules;
import com.commerce.dataagent.domain.vo.customer.CustomerProfileVO;
import com.commerce.dataagent.exception.CustomerFailure;
import com.commerce.dataagent.mapper.AccountMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 顾客自助注册与本人资料、密码维护。
 * 角色与用户名不可通过本服务修改，密码只以编码哈希保存。
 */
@Service
public class CustomerAccountService {

    private final AccountMapper accounts;
    private final PasswordEncoder passwordEncoder;

    CustomerAccountService(AccountMapper accounts, PasswordEncoder passwordEncoder) {
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
    }

    /** 公开注册只创建 CUSTOMER；用户名唯一性由 LOWER(username) 唯一索引保证，并发重复注册返回冲突。 */
    @Transactional
    public CustomerProfileVO register(RegisterRequest request) {
        if (request == null) {
            throw CustomerFailure.invalid("请填写用户名和密码。");
        }
        if (request.role() != null && !"CUSTOMER".equalsIgnoreCase(request.role())) {
            throw CustomerFailure.invalid("注册只能创建顾客账号。");
        }
        String username = CustomerAccountRules.requireUsername(request.username());
        String password = CustomerAccountRules.requirePassword(request.password(), "密码");
        String nickname = CustomerAccountRules.normalizeNickname(request.nickname());
        long customerId;
        try {
            customerId = accounts.insertCustomer(username, passwordEncoder.encode(password), nickname);
        } catch (DuplicateKeyException failure) {
            throw CustomerFailure.conflict("该用户名已被占用，请更换后再试。");
        }
        accounts.insertCustomerProfile(customerId);
        return new CustomerProfileVO(username, nickname, "CUSTOMER");
    }

    @Transactional(readOnly = true)
    public CustomerProfileVO profile(String username) {
        AccountProfilePO account = requireCustomer(username);
        return new CustomerProfileVO(account.username(), account.nickname(), account.role());
    }

    /** 只允许修改昵称等非身份资料，用户名与角色不在可修改范围。 */
    @Transactional
    public CustomerProfileVO updateProfile(String username, ProfileUpdateRequest request) {
        AccountProfilePO account = requireCustomer(username);
        String nickname = CustomerAccountRules.normalizeNickname(request == null ? null : request.nickname());
        if (accounts.updateNickname(account.username(), nickname) != 1) {
            throw CustomerFailure.missing("顾客账号不存在。");
        }
        return new CustomerProfileVO(account.username(), nickname, account.role());
    }

    /**
     * 校验原密码后修改密码并递增凭据版本，使该账号全部既有登录会话失效。
     * 版本条件更新保证并发改密只有一次生效。
     */
    @Transactional
    public void changePassword(String username, PasswordChangeRequest request) {
        if (request == null) {
            throw CustomerFailure.invalid("请填写原密码和新密码。");
        }
        AccountCredentialsPO account = accounts.findByUsername(username)
                .orElseThrow(() -> CustomerFailure.missing("顾客账号不存在。"));
        if (!"CUSTOMER".equals(account.role())) {
            throw CustomerFailure.missing("顾客账号不存在。");
        }
        String currentPassword = request.currentPassword();
        if (currentPassword == null || currentPassword.isEmpty()
                || !passwordEncoder.matches(currentPassword, account.passwordHash())) {
            throw CustomerFailure.invalid("原密码不正确。");
        }
        String newPassword = CustomerAccountRules.requirePassword(request.newPassword(), "新密码");
        int updated = accounts.updatePassword(account.username(), passwordEncoder.encode(newPassword),
                account.credentialsVersion());
        if (updated != 1) {
            throw CustomerFailure.conflict("密码已被其他操作修改，请重新登录后再试。");
        }
    }

    private AccountProfilePO requireCustomer(String username) {
        AccountProfilePO account = accounts.findProfile(username)
                .orElseThrow(() -> CustomerFailure.missing("顾客账号不存在。"));
        if (!"CUSTOMER".equals(account.role())) {
            throw CustomerFailure.missing("顾客账号不存在。");
        }
        return account;
    }
}
