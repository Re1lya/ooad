package com.cdwy.permission.service.ddd.domain.model;

import com.cdwy.permission.service.port.rbac.DutyUseCase.View;
import com.cdwy.permission.service.port.error.ConflictException;

/** RBAC2 LIMIT 约束。 */
@org.springframework.stereotype.Component
public class Cardinality implements AssignmentConstraint {
  public String kind() {
    return "LIMIT";
  }

  public boolean accepts(View rule) {
    return rule.maximum() != null && rule.maximum() > 0
        && rule.members().size() == (rule.scope().equals("ROLE") ? 0 : 1);
  }

  public void validate(View rule, ConstraintSet snapshot) {
    if (snapshot.maximum(rule.scope(), rule.members()) > rule.maximum())
      throw new ConflictException("RBAC_CARDINALITY_EXCEEDED", "超过直接授权数量上限");
  }
}
