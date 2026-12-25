package com.commerce.dataagent.domain.vo.customer;

/**
 * 顾客本人资料视图，不包含密码、哈希、凭据版本或其他顾客信息。
 *
 * @param username 登录用户名，只读。
 * @param nickname 昵称，可为空。
 * @param role 账号角色，只读。
 */
public record CustomerProfileVO(String username, String nickname, String role) {
}
