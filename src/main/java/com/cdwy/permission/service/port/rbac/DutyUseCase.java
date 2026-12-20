package com.cdwy.permission.service.port.rbac;

import java.util.List;

/** 职责规则管理及事务内授权校验端口。 */
public interface DutyUseCase {
  record Input(String kind, String scope, Integer maximum, List<Long> members) {}
  record View(Long id, String kind, String scope, Integer maximum, List<Long> members, boolean enabled) {}

  /** 实际装载的设计路线：structured 或 ddd。 */
  String strategy();

  List<View> list();

  View create(Input input);

  void status(Long id, boolean enabled);

  void delete(Long id);

  /** 按固定顺序锁定全部角色，授权写入前调用，与职责校验串行。 */
  void lock();

  /** 在当前事务中对变更后的授权检查全部启用的规则。 */
  void validate();
}
