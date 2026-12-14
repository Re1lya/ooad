package com.cdwy.permission.service.port.rbac;

import java.util.List;

/** 完整性告警仅返回表和记录编号。 */
public interface IntegrityUseCase {
  record Alert(String table, Long id) {}
  List<Alert> alerts();
  void resign(String table, Long id);
}
