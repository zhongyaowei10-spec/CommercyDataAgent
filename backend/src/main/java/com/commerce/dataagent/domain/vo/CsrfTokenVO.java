package com.commerce.dataagent.domain.vo;

/**
 * 供前端提交写请求使用的 CSRF 请求头名称及令牌。
 *
 * @param headerName 提交写请求时携带 CSRF 令牌的 HTTP 头名称。
 * @param token 当前会话的 CSRF 令牌。
 */
public record CsrfTokenVO(String headerName, String token) {
}
