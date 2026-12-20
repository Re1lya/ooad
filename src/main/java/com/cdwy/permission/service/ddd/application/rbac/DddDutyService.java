package com.cdwy.permission.service.ddd.application.rbac;

import com.cdwy.permission.service.ddd.domain.model.*;
import com.cdwy.permission.service.ddd.domain.repository.*;
import com.cdwy.permission.service.port.error.ResourceNotFoundException;
import com.cdwy.permission.service.port.rbac.DutyUseCase;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * DddDutyService 应用服务：规则聚合检查自身参数，领域服务按类型选择策略检查授权不变量；
 * 授权写入在同一事务里调用 {@link #validate}，任一规则不满足则整次回滚。禁止依赖 JPA。
 */
@Service
@RequiredArgsConstructor
@Transactional
@ConditionalOnProperty(name = "app.backend-strategy", havingValue = "ddd")
public class DddDutyService implements DutyUseCase {
  private final ConstraintCatalog rules;
  private final ConstraintPolicy policy;
  private final RoleCatalog roles;
  private final PermissionCatalog permissions;
  private final SystemCatalog systems;
  private final AssignmentRepository assignments;

  /** 返回实际装载模式。 */
  @Override
  public String strategy() {
    return "ddd";
  }

  private View view(ConstraintRule rule) {
    return new View(
        rule.getId(), rule.getKind(), rule.getScope(), rule.getMaximum(), rule.getMembers(), rule.getEnabled());
  }

  @Transactional(readOnly = true)
  public List<View> list() {
    return rules.all().stream().map(this::view).toList();
  }

  /** 加锁后建规则，成员须已存在、不能与已有规则相同，保存后按现有授权检查，冲突时规则不保存。 */
  public View create(Input input) {
    lock();
    ConstraintRule rule = policy.define(input.kind(), input.scope(), input.maximum(), input.members());
    boolean present =
        rule.targetsPermissions()
            ? rule.getMembers().stream().allMatch(id -> permissions.find(id).isPresent())
            : roles.findAll(rule.getMembers()).size() == rule.getMembers().size();
    if (!present) throw ConstraintRule.invalid();
    policy.requireNew(rule, rules.all());
    ConstraintRule saved = rules.save(rule);
    validate();
    return view(saved);
  }

  private ConstraintRule require(Long id) {
    return rules.find(id).orElseThrow(() -> new ResourceNotFoundException("RULE_NOT_FOUND", "规则不存在"));
  }

  public void status(Long id, boolean enabled) {
    lock();
    ConstraintRule rule = require(id);
    rule.changeStatus(enabled);
    rules.save(rule);
    if (enabled) validate();
  }

  public void delete(Long id) {
    lock();
    rules.delete(require(id).getId());
  }

  public void lock() {
    roles.lockGraph();
  }

  /** 对变更后的授权快照执行全部启用的规则；只计签名可信的直接关系。 */
  public void validate() {
    List<ConstraintRule> enabled = rules.all().stream().filter(ConstraintRule::getEnabled).toList();
    if (enabled.isEmpty()) return;
    ConstraintSet snapshot = new ConstraintSet();
    roles.all().forEach(r -> snapshot.role(r.getId(), r.getEnabled()));
    assignments.hierarchy().forEach(e -> snapshot.inherit(e.left(), e.right()));
    assignments.userRoles().forEach(e -> snapshot.assign(e.left(), e.right()));
    PermissionDirectory directory = new PermissionDirectory(permissions.all(), systems.all());
    assignments.rolePermissions()
        .forEach(e -> snapshot.grant(e.left(), e.right(), directory.usable(e.right())));
    policy.enforce(enabled, snapshot);
  }
}
