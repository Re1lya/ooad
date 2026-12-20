package com.cdwy.permission.dto.rbac;

import java.util.List;

/**
 * 新建职责约束的请求。参数是否合法取决于类型，由职责约束用例统一检查，不合法返回 {@code INVALID_RULE}。
 *
 * @param kind 类型：LIMIT 直接授权上限，SSD 静态职责分离，REQUIRES 先决条件
 * @param scope 范围：ROLE 用户的角色，PERMISSION 角色的权限，USERS 角色的用户（仅 LIMIT）
 * @param maximum LIMIT 为直接关系上限；SSD 为最多可同时持有的成员数，未填写按 1（两两互斥）；REQUIRES 不使用
 * @param members 成员标识：LIMIT 按用户的角色计时为空，其余为一个角色；SSD 至少两个；REQUIRES 依次为先决项、目标项
 */
public record DutyRuleCreateDTO(String kind, String scope, Integer maximum, List<Long> members) {}
