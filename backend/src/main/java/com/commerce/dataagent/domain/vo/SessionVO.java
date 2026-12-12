package com.commerce.dataagent.domain.vo;

/**
 * 当前登录用户及业务角色，不包含密码或会话内部凭据。
 *
 * @param username 账号登录用户名。
 * @param role 账号角色标识，决定商城或后台操作权限。
 */
public record SessionVO(String username, String role) {
}
