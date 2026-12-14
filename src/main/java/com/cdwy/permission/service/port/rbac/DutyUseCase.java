package com.cdwy.permission.service.port.rbac;

import java.util.List;

/** 职责规则管理及事务内授权校验端口。 */
public interface DutyUseCase {
  record Input(String kind, String scope, Integer maximum, List<Long> members) {}
  record View(Long id, String kind, String scope, Integer maximum, List<Long> members, boolean enabled) {}
  List<View> list();
  View create(Input input);
  void status(Long id, boolean enabled);
  void delete(Long id);
  void lock();
  void validate();
}
