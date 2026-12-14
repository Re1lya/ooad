package com.cdwy.permission.service.ddd.domain.model;

import com.cdwy.permission.service.port.rbac.DutyUseCase.View;
import com.cdwy.permission.service.port.error.ConflictException;

/** RBAC2 SSD 约束。 */
@org.springframework.stereotype.Component
public class SeparationOfDuty implements AssignmentConstraint {
  public String kind() {
    return "SSD";
  }

  public boolean accepts(View rule) {
    return !rule.scope().equals("USERS") && rule.members().size() >= 2;
  }

  public void validate(View rule, ConstraintSet snapshot) {
    snapshot.inspect(rule.scope(), ids -> {
      if (rule.members().stream().filter(ids::contains).limit(2).count() > 1)
        throw new ConflictException("RBAC_MUTUAL_EXCLUSION", "同时拥有互斥的角色或权限");
    });
  }
}
