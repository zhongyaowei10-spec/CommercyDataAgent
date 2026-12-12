package com.commerce.dataagent.domain.po;

/**
 * 仅供认证读取的账号凭据投影，密码哈希不得返回接口或写入日志。
 *
 * @param username 账号登录用户名。
 * @param passwordHash 账号密码的编码哈希，仅用于认证，不对业务问数开放。
 * @param role 账号角色标识，决定商城或后台操作权限。
 */
public record AccountCredentialsPO(String username, String passwordHash, String role) {
}
