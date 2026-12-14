package com.cdwy.permission.service.ddd.domain.model;

import com.cdwy.permission.service.port.rbac.DutyUseCase.View;

/** 每个策略同时负责自身参数与授权不变量，未知规则默认拒绝。 */
public interface AssignmentConstraint {
  String kind();
  boolean accepts(View rule);
  void validate(View rule, ConstraintSet snapshot);
}
