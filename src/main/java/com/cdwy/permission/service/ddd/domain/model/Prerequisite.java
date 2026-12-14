package com.cdwy.permission.service.ddd.domain.model;

import com.cdwy.permission.service.port.rbac.DutyUseCase.View;
import com.cdwy.permission.service.port.error.ConflictException;

/** RBAC2 REQUIRES 约束。 */
@org.springframework.stereotype.Component
public class Prerequisite implements AssignmentConstraint {
  public String kind() {
    return "REQUIRES";
  }

  public boolean accepts(View rule) {
    return !rule.scope().equals("USERS") && rule.members().size() == 2;
  }

  public void validate(View rule, ConstraintSet snapshot) {
    snapshot.inspect(rule.scope(), ids -> {
      if (ids.contains(rule.members().getLast()) && !ids.contains(rule.members().getFirst()))
        throw new ConflictException("RBAC_PREREQUISITE_MISSING", "缺少先决角色或权限");
    });
  }
}
