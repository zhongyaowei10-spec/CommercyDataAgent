package com.commerce.dataagent.domain.dto.customer;

/**
 * 顾客修改密码的请求，必须同时提供原密码。
 *
 * @param currentPassword 当前密码原文，用于验证身份。
 * @param newPassword 新密码原文，校验规则与注册一致。
 */
public record PasswordChangeRequest(String currentPassword, String newPassword) {
}
