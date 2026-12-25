package com.commerce.dataagent.domain.dto.customer;

/**
 * 顾客修改本人非身份资料的请求。用户名与角色不在可修改范围内。
 *
 * @param nickname 新昵称，空白视为清空，最多 50 个字符。
 */
public record ProfileUpdateRequest(String nickname) {
}
