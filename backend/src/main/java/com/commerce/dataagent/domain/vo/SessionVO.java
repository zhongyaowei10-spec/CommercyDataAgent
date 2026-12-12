package com.commerce.dataagent.domain.vo;

/** 当前登录用户及业务角色，不包含密码或会话内部凭据。 */
public record SessionVO(String username, String role) {
}
