package com.cdwy.permission.service.rbac;

import com.cdwy.permission.entity.rbac.*;
import com.cdwy.permission.repository.rbac.*;
import com.cdwy.permission.repository.role.RoleRepository;
import com.cdwy.permission.repository.permission.PermissionRepository;
import com.cdwy.permission.service.port.rbac.DutyUseCase;
import com.cdwy.permission.service.port.error.*;
import com.cdwy.permission.service.ddd.domain.model.*;
import com.cdwy.permission.service.permission.PermissionService;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;

/** 两种实现共享同一事务快照；按固定顺序锁定角色，与新增继承边串行。 */
@org.springframework.stereotype.Service
@lombok.RequiredArgsConstructor
@Transactional
public class DutyService implements DutyUseCase {
  private final DutyRepository data;
  private final RoleRepository roles;
  private final PermissionRepository permissions;
  private final RoleHierarchyRepository graph;
  private final UserRoleRepository assignments;
  private final RolePermissionRepository grants;
  private final List<AssignmentConstraint> strategies;

  private View view(DutyRule r) {
    return new View(r.getId(), r.getKind(), r.getScope(), r.getMaximum(),
        r.getMembers().stream().map(DutyMember::target).toList(), r.getEnabled());
  }

  public List<View> list() {
    return data.findAll().stream().map(this::view).toList();
  }

  private InvalidDataException invalid() {
    return new InvalidDataException("INVALID_RULE", "请核对约束类型、数量和成员");
  }

  private AssignmentConstraint strategy(View v) {
    return strategies.stream().filter(s -> s.kind().equals(v.kind()) && s.accepts(v))
        .findFirst().orElseThrow(this::invalid);
  }

  public View create(Input input) {
    lock();
    List<Long> ids = input.members();
    if (ids == null || ids.size() > 500 || ids.stream().anyMatch(Objects::isNull)
        || new HashSet<>(ids).size() != ids.size() || input.scope() == null
        || !Set.of("ROLE", "PERMISSION", "USERS").contains(input.scope())) throw invalid();
    strategy(new View(null, input.kind(), input.scope(), input.maximum(), ids, true));
    DutyRule rule = new DutyRule();
    rule.setKind(input.kind());
    rule.setScope(input.scope());
    rule.setMaximum(input.maximum());
    for (Long id : ids) {
      DutyMember member = new DutyMember();
      member.setRule(rule);
      if (input.scope().equals("PERMISSION") && !input.kind().equals("LIMIT"))
        member.setPermission(permissions.findById(id).orElseThrow(this::invalid));
      else member.setRole(roles.findById(id).orElseThrow(this::invalid));
      rule.getMembers().add(member);
    }
    data.saveAndFlush(rule);
    validate();
    return view(rule);
  }

  private DutyRule require(Long id) {
    return data.findById(id).orElseThrow(() -> new ResourceNotFoundException("RULE_NOT_FOUND", "规则不存在"));
  }

  public void status(Long id, boolean enabled) {
    lock();
    require(id).setEnabled(enabled);
    if (enabled) validate();
  }

  public void delete(Long id) {
    lock();
    data.delete(require(id));
  }

  public void lock() {
    roles.lockHierarchyRoles();
  }

  /** 在同一事务中对变更后的候选图做校验，任一策略失败则整次回滚。 */
  public void validate() {
    data.flush();
    List<View> rules = list().stream().filter(View::enabled).toList();
    if (rules.isEmpty()) return;
    ConstraintSet state = new ConstraintSet();
    roles.findAll().forEach(r -> state.role(r.getId(), r.getEnabled()));
    graph.findAll().forEach(e -> state.inherit(e.getSeniorRole().getId(), e.getInheritedRole().getId()));
    assignments.findAll().stream().filter(UserRole::getTrusted)
        .forEach(e -> state.assign(e.getUser().getId(), e.getRole().getId()));
    grants.findAll().stream().filter(RolePermission::getTrusted)
        .forEach(e -> state.grant(e.getRole().getId(), e.getPermission().getId(), PermissionService.usable(e.getPermission())));
    rules.forEach(rule -> strategy(rule).validate(rule, state));
  }
}
