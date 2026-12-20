package com.cdwy.permission.service.ddd.domain.model;

import com.cdwy.permission.service.port.error.InvalidDataException;
import java.util.*;
import lombok.Getter;

/**
 * 职责约束聚合：一条可独立启停的 RBAC2 规则。建立后只有启停状态可变；先决规则的成员按录入顺序为“先决项、目标项”。
 */
@Getter
public final class ConstraintRule {
  /** 一条规则最多 500 个成员。 */
  static final int MEMBER_LIMIT = 500;

  private static final Set<String> SCOPES = Set.of("ROLE", "PERMISSION", "USERS");
  private final Long id;
  private final String kind;
  private final String scope;
  private final Integer maximum;
  private final List<Long> members;
  private boolean enabled;

  private ConstraintRule(
      Long id, String kind, String scope, Integer maximum, List<Long> members, boolean enabled) {
    this.id = id;
    this.kind = kind;
    this.scope = scope;
    this.maximum = maximum;
    this.members = List.copyOf(members);
    this.enabled = enabled;
  }

  /** 参数不合法时的统一错误。 */
  public static InvalidDataException invalid() {
    return new InvalidDataException("INVALID_RULE", "请核对约束类型、数量和成员");
  }

  /**
   * 新建启用的规则：范围已知，成员不含空引用、不重复且不超过 500 个，再由该类型的策略认可上限与成员个数；
   * 没有策略（类型未知）或任一条件不满足都抛 {@code INVALID_RULE}。
   */
  static ConstraintRule define(
      String kind, String scope, Integer maximum, List<Long> members, AssignmentConstraint policy) {
    if (policy == null
        || scope == null
        || !SCOPES.contains(scope)
        || members == null
        || members.size() > MEMBER_LIMIT
        || members.stream().anyMatch(Objects::isNull)
        || new HashSet<>(members).size() != members.size()) throw invalid();
    ConstraintRule rule = new ConstraintRule(null, kind, scope, maximum, members, true);
    if (!policy.accepts(rule)) throw invalid();
    return rule;
  }

  /** 由仓储还原已保存的规则，不重复检查参数。 */
  public static ConstraintRule restore(
      Long id, String kind, String scope, Integer maximum, List<Long> members, boolean enabled) {
    return new ConstraintRule(id, kind, scope, maximum, members, enabled);
  }

  /** 启用或停用；启用后由应用服务按当前授权重新检查。 */
  public void changeStatus(boolean value) {
    enabled = value;
  }

  /** 成员是否为前端权限：按角色权限计的互斥与先决规则；直接授权上限的成员始终是角色。 */
  public boolean targetsPermissions() {
    return scope.equals("PERMISSION") && !kind.equals("LIMIT");
  }
}
