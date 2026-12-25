package com.commerce.dataagent.domain.po;

/**
 * 顾客本人资料投影，不含密码哈希。
 *
 * @param id 账号数据库主键。
 * @param username 登录用户名。
 * @param nickname 昵称，可为空。
 * @param role 账号角色。
 * @param credentialsVersion 当前凭据版本，登录会话须与之一致。
 */
public record AccountProfilePO(long id, String username, String nickname, String role, int credentialsVersion) {
}
