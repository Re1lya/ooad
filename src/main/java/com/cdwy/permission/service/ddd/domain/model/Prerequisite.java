package com.cdwy.permission.service.ddd.domain.model;

import com.cdwy.permission.service.port.error.ConflictException;
import java.util.Set;
import java.util.function.Consumer;

/** RBAC2 先决约束（REQUIRES）：拥有目标项（含继承所得）就必须同时拥有先决项；按角色的权限计时逐个角色检查。 */
public final class Prerequisite implements AssignmentConstraint {
  public String kind() {
    return "REQUIRES";
  }

  /** 不支持按角色的用户计；成员恰好两个，依次为先决项、目标项。 */
  public boolean accepts(ConstraintRule rule) {
    return !rule.getScope().equals("USERS") && rule.getMembers().size() == 2;
  }

  /** 先决项、目标项分先后，顺序相反是另一条规则；不使用上限。 */
  @Override
  public boolean same(ConstraintRule a, ConstraintRule b) {
    return a.getScope().equals(b.getScope()) && a.getMembers().equals(b.getMembers());
  }

  public void validate(ConstraintRule rule, ConstraintSet snapshot) {
    Long required = rule.getMembers().getFirst(), target = rule.getMembers().getLast();
    Consumer<Set<Long>> check =
        held -> {
          if (held.contains(target) && !held.contains(required))
            throw new ConflictException("RBAC_PREREQUISITE_MISSING", "缺少先决角色或权限");
        };
    if (rule.getScope().equals("ROLE")) snapshot.rolesOfUsers().forEach(check);
    else snapshot.permissionsOfRoles().forEach(check);
  }
}
