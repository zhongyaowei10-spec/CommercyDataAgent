package com.commerce.dataagent.domain.dto.customer;

/**
 * 顾客自助注册请求。角色不由客户端决定，提交非 CUSTOMER 角色一律拒绝。
 *
 * @param username 登录用户名，3–32 位 ASCII 字母、数字、下划线或连字符，不区分大小写唯一。
 * @param password 注册密码原文，仅用于服务端编码，不进入响应或日志。
 * @param nickname 可选昵称，最多 50 个字符。
 * @param role 客户端提交的角色字段，仅用于拒绝提权尝试。
 */
public record RegisterRequest(String username, String password, String nickname, String role) {
}
