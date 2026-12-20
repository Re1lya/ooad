package com.cdwy.permission.service.ddd.domain.model;

import com.cdwy.permission.service.port.error.ConflictException;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * RBAC2 静态职责分离（SSD）：持有的集合成员（含继承所得）不能超过上限 t，未填写时 t 为 1，即两两互斥。
 * 按角色的权限计时，单个角色的有效权限、同一用户全部角色合并后的有效权限都要满足。
 */
public final class SeparationOfDuty implements AssignmentConstraint {
  /** 未填写上限时最多持有一个成员。 */
  static final int EXCLUSIVE = 1;

  public String kind() {
    return "SSD";
  }

  /** 不支持按角色的用户计；至少两个成员；上限须在 1 到成员数减一之间，等于成员数时规则不起作用。 */
  public boolean accepts(ConstraintRule rule) {
    Integer limit = rule.getMaximum();
    return !rule.getScope().equals("USERS")
        && rule.getMembers().size() >= 2
        && (limit == null || (limit >= 1 && limit < rule.getMembers().size()));
  }

  /** 上限未填写与填 1 相同，成员不计顺序。 */
  @Override
  public boolean same(ConstraintRule a, ConstraintRule b) {
    return a.getScope().equals(b.getScope())
        && limit(a) == limit(b)
        && new HashSet<>(a.getMembers()).equals(new HashSet<>(b.getMembers()));
  }

  private static int limit(ConstraintRule rule) {
    return rule.getMaximum() == null ? EXCLUSIVE : rule.getMaximum();
  }

  public void validate(ConstraintRule rule, ConstraintSet snapshot) {
    int limit = limit(rule);
    Consumer<Set<Long>> check =
        held -> {
          if (rule.getMembers().stream().filter(held::contains).count() > limit)
            throw new ConflictException("RBAC_MUTUAL_EXCLUSION", "同时拥有互斥的角色或权限");
        };
    if (rule.getScope().equals("ROLE")) {
      snapshot.rolesOfUsers().forEach(check);
      return;
    }
    snapshot.permissionsOfRoles().forEach(check);
    snapshot.permissionsOfUsers().forEach(check);
  }
}
