package com.cdwy.permission.infrastructure.integrity;

import com.cdwy.permission.entity.user.UserAccount;
import com.cdwy.permission.entity.rbac.*;
import com.cdwy.permission.service.port.rbac.*;
import com.cdwy.permission.service.port.error.*;
import jakarta.persistence.*;
import java.util.*;

/** 重签须由管理员在核对原始记录后单独发起，再校验授权约束。 */
@org.springframework.stereotype.Service
@org.springframework.transaction.annotation.Transactional
@lombok.RequiredArgsConstructor
public class IntegrityService implements IntegrityUseCase {
  private final EntityManager em;
  private final SignatureListener listener;
  private final DutyUseCase duties;
  private static final Map<String, Class<? extends SignedRow>> TYPES = Map.of(
      "sys_user", UserAccount.class, "sys_user_role", UserRole.class,
      "sys_role_permission", RolePermission.class);

  public List<Alert> alerts() {
    List<Alert> result = new ArrayList<>();
    TYPES.forEach((table, type) -> em.createQuery("from " + type.getSimpleName(), type)
        .getResultList().stream().filter(row -> !row.getTrusted())
        .forEach(row -> result.add(new Alert(table, row.getId()))));
    return result;
  }

  public void resign(String table, Long id) {
    duties.lock();
    Class<? extends SignedRow> type = TYPES.get(table);
    SignedRow row = type == null ? null : em.find(type, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null) throw new ResourceNotFoundException("ROW_NOT_FOUND", "记录不存在");
    if (row.getTrusted()) return;
    row.setTrusted(true);
    listener.sign(row);
    duties.validate();
  }
}
