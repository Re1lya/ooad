package com.cdwy.permission.infrastructure.persistence;

import com.cdwy.permission.entity.rbac.DutyMember;
import com.cdwy.permission.entity.rbac.DutyRule;
import com.cdwy.permission.repository.permission.PermissionRepository;
import com.cdwy.permission.repository.rbac.DutyRepository;
import com.cdwy.permission.repository.role.RoleRepository;
import com.cdwy.permission.service.ddd.domain.model.ConstraintRule;
import com.cdwy.permission.service.ddd.domain.repository.ConstraintCatalog;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

/**
 * ConstraintCatalog 的 JPA 适配器：成员是子表中引用角色或权限的外键行，与领域对象的标识列表逐个转换，
 * 实体不离开基础设施边界。
 */
@Repository
@RequiredArgsConstructor
public class JpaConstraintCatalogAdapter implements ConstraintCatalog {
  private final DutyRepository data;
  private final RoleRepository roles;
  private final PermissionRepository permissions;

  @Override
  public List<ConstraintRule> all() {
    return data.findAll(Sort.by("id")).stream().map(this::model).toList();
  }

  @Override
  public Optional<ConstraintRule> find(Long id) {
    return data.findById(id).map(this::model);
  }

  /** 新规则的成员按类型引用权限或角色；已有规则只覆盖启停状态，成员不可变。 */
  @Override
  public ConstraintRule save(ConstraintRule value) {
    DutyRule e = value.getId() == null ? create(value) : data.findById(value.getId()).orElseThrow();
    e.setEnabled(value.getEnabled());
    return model(data.saveAndFlush(e));
  }

  @Override
  public void delete(Long id) {
    data.findById(id).ifPresent(data::delete);
  }

  private DutyRule create(ConstraintRule value) {
    DutyRule e = new DutyRule();
    e.setKind(value.getKind());
    e.setScope(value.getScope());
    e.setMaximum(value.getMaximum());
    for (Long id : value.getMembers()) {
      DutyMember member = new DutyMember();
      member.setRule(e);
      if (value.targetsPermissions()) member.setPermission(permissions.getReferenceById(id));
      else member.setRole(roles.getReferenceById(id));
      e.getMembers().add(member);
    }
    return e;
  }

  private ConstraintRule model(DutyRule e) {
    return ConstraintRule.restore(
        e.getId(),
        e.getKind(),
        e.getScope(),
        e.getMaximum(),
        e.getMembers().stream().map(DutyMember::target).toList(),
        e.getEnabled());
  }
}
