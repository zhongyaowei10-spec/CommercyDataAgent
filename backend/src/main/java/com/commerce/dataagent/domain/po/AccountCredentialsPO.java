package com.commerce.dataagent.domain.po;

/** 仅供认证读取的账号凭据投影，密码哈希不得返回接口或写入日志。 */
public record AccountCredentialsPO(String username, String passwordHash, String role) {
}
