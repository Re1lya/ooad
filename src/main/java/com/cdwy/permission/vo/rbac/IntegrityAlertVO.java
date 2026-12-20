package com.cdwy.permission.vo.rbac;

/**
 * 签名校验失败的授权记录。
 *
 * @param table 表名
 * @param id 记录标识
 */
public record IntegrityAlertVO(String table, Long id) {}
