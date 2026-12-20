package com.cdwy.permission.service.ddd.domain.model;

import com.cdwy.permission.service.port.error.ConflictException;

/** RBAC2 基数约束（LIMIT）：只计直接关系，不计继承所得。 */
public final class Cardinality implements AssignmentConstraint {
  public String kind() {
    return "LIMIT";
  }

  /** 上限为正数；按用户的角色计时没有成员，按角色的用户或角色的权限计时恰好指定一个角色。 */
  public boolean accepts(ConstraintRule rule) {
    return rule.getMaximum() != null
        && rule.getMaximum() > 0
        && rule.getMembers().size() == (rule.getScope().equals("ROLE") ? 0 : 1);
  }

  public void validate(ConstraintRule rule, ConstraintSet snapshot) {
    if (snapshot.directCount(rule.getScope(), rule.getMembers()) > rule.getMaximum())
      throw new ConflictException("RBAC_CARDINALITY_EXCEEDED", "超过直接授权数量上限");
  }
}
