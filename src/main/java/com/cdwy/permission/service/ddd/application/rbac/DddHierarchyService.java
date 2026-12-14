package com.cdwy.permission.service.ddd.application.rbac;

import com.cdwy.permission.service.ddd.domain.model.*;
import com.cdwy.permission.service.ddd.domain.repository.*;
import com.cdwy.permission.service.port.data.*;
import com.cdwy.permission.service.port.error.*;
import com.cdwy.permission.service.port.rbac.HierarchyUseCase;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** DddHierarchyService 应用服务：编排领域对象与仓储端口，禁止依赖 JPA。 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@ConditionalOnProperty(name = "app.backend-strategy", havingValue = "ddd")
public class DddHierarchyService implements HierarchyUseCase {
  private final com.cdwy.permission.service.port.rbac.DutyUseCase duties;
  /** 返回实际装载模式。 */
  @Override
  public String strategy() {
    return "ddd";
  }

  private static final Logger log = LoggerFactory.getLogger(DddHierarchyService.class);
  private final RoleCatalog roles;
  private final AssignmentRepository assignments;
  private final com.cdwy.permission.service.port.audit.AuditTrailUseCase audit;

  /** 读取业务角色。 */
  private AccessRole require(Long id) {
    return roles.find(id).orElseThrow(() -> new ResourceNotFoundException("ROLE_NOT_FOUND", "角色不存在"));
  }

  /** 只返回显式边。 */
  public List<HierarchyData.Edge> edges() {
    Map<Long, AccessRole> byId = new LinkedHashMap<>();
    roles.all().forEach(r -> byId.put(r.getId(), r));
    return assignments.hierarchy().stream()
        .map(
            e ->
                new HierarchyData.Edge(
                    e.left(),
                    byId.get(e.left()).getName(),
                    e.right(),
                    byId.get(e.right()).getName()))
        .toList();
  }

  /** 加锁后由领域图完成防环，重复边保持幂等。 */
  @Transactional
  public void inherit(Long senior, Long inherited) {
    roles.lockGraph();
    AccessRole first = require(senior), second = require(inherited);
    RoleGraph graph = RoleGraph.from(roles.all(), assignments.hierarchy());
    if (!graph.shouldInherit(first, second)) return;
    assignments.inherit(senior, inherited);
    duties.validate();
    log.info(
        "角色继承已建立：{}({}) 继承 {}({})，下一次鉴权即按新继承图计算",
        first.getCode(),
        senior,
        second.getCode(),
        inherited);
    audit.record(
        "ROLE_INHERITANCE_ADDED",
        "role",
        "rbac-role-" + senior,
        first.getName() + " 继承 " + second.getName(),
        Map.of("inherits", false),
        Map.of("seniorRoleId", senior, "inheritedRoleId", inherited, "inherits", true));
  }

  /** 解除直接边不影响其他路径。 */
  @Transactional
  public void remove(Long senior, Long inherited) {
    roles.lockGraph();
    AccessRole first = require(senior), second = require(inherited);
    RoleGraph graph = RoleGraph.from(roles.all(), assignments.hierarchy());
    if (!graph.contains(senior, inherited)) return;
    assignments.removeInheritance(senior, inherited);
    duties.validate();
    log.info(
        "角色继承已解除：{}({}) 不再继承 {}({})",
        first.getCode(),
        senior,
        second.getCode(),
        inherited);
    audit.record(
        "ROLE_INHERITANCE_REMOVED",
        "role",
        "rbac-role-" + senior,
        first.getName() + " 解除继承 " + second.getName(),
        Map.of("seniorRoleId", senior, "inheritedRoleId", inherited, "inherits", true),
        Map.of("inherits", false));
  }
}
