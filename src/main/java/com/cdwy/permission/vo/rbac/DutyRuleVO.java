package com.cdwy.permission.vo.rbac;

import java.util.List;

/**
 * 职责约束规则。
 *
 * @param id 标识
 * @param kind 类型：LIMIT、SSD 或 REQUIRES
 * @param scope 范围：ROLE、PERMISSION 或 USERS
 * @param maximum 上限：LIMIT 为直接关系上限，SSD 为最多可同时持有的成员数（空表示 1），REQUIRES 不使用
 * @param members 成员标识，先决规则依次为先决项、目标项
 * @param enabled 是否启用
 */
public record DutyRuleVO(
    Long id, String kind, String scope, Integer maximum, List<Long> members, boolean enabled) {}
