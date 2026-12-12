package com.commerce.dataagent.domain.vo;

/** 供前端提交写请求使用的 CSRF 请求头名称及令牌。 */
public record CsrfTokenVO(String headerName, String token) {
}
