package com.cdwy.permission.service.rbac;

import com.cdwy.permission.entity.rbac.*;
import com.cdwy.permission.entity.role.Role;
import com.cdwy.permission.repository.permission.PermissionRepository;
import com.cdwy.permission.repository.rbac.*;
import com.cdwy.permission.repository.role.RoleRepository;
import com.cdwy.permission.service.permission.PermissionService;
import com.cdwy.permission.service.port.error.*;
import com.cdwy.permission.service.port.rbac.DutyUseCase;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 职责约束的结构化事务脚本实现（{@code app.backend-strategy=structured}，未配置时默认）：维护 RBAC2 规则，
 * 授权写入在同一事务里调用 {@link #validate} 对变更后的数据逐条检查启用的规则，任一不满足则整次回滚。
 *
 * <p>LIMIT 只计直接关系；SSD 与 REQUIRES 计入继承所得。SSD 的 maximum 是最多可同时持有的成员数，未填写按 1（两两互斥）；
 * REQUIRES 的成员依次为先决项、目标项。按固定顺序锁定角色，与新增继承边串行。
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.backend-strategy", havingValue = "structured", matchIfMissing = true)
@Transactional
public class DutyService implements DutyUseCase {
  private static final Set<String> SCOPES = Set.of("ROLE", "PERMISSION", "USERS");
  private static final int MEMBER_LIMIT = 500;
  private final DutyRepository data;
  private final RoleRepository roles;
  private final PermissionRepository permissions;
  private final RoleHierarchyRepository graph;
  private final UserRoleRepository assignments;
  private final RolePermissionRepository grants;

  /** 返回事务脚本实现标识。 */
  @Override
  public String strategy() {
    return "structured";
  }

  /** 事务内的授权快照：签名可信的直接关系、全部继承边，以及启用的角色和可用的权限。 */
  private record Snapshot(
      Map<Long, Set<Long>> userRoles,
      Map<Long, Set<Long>> edges,
      Map<Long, Set<Long>> rolePermissions,
      Set<Long> activeRoles,
      Set<Long> usablePermissions) {}

  private View view(DutyRule r) {
    return new View(r.getId(), r.getKind(), r.getScope(), r.getMaximum(), members(r), r.getEnabled());
  }

  private static List<Long> members(DutyRule r) {
    return r.getMembers().stream().map(DutyMember::target).toList();
  }

  @Transactional(readOnly = true)
  public List<View> list() {
    return data.findAll().stream().map(this::view).toList();
  }

  private static InvalidDataException invalid() {
    return new InvalidDataException("INVALID_RULE", "请核对约束类型、数量和成员");
  }

  /** 加锁后检查参数与成员，不能与已有规则相同，保存后按现有授权检查，冲突时规则不保存。 */
  public View create(Input input) {
    lock();
    checkInput(input);
    if (data.findAll().stream().anyMatch(existing -> same(view(existing), input)))
      throw new ConflictException("RULE_EXISTS", "已有相同的约束规则");
    DutyRule rule = new DutyRule();
    rule.setKind(input.kind());
    rule.setScope(input.scope());
    rule.setMaximum(input.maximum());
    boolean permissionMembers = input.scope().equals("PERMISSION") && !input.kind().equals("LIMIT");
    for (Long id : input.members()) {
      DutyMember member = new DutyMember();
      member.setRule(rule);
      if (permissionMembers) member.setPermission(permissions.findById(id).orElseThrow(DutyService::invalid));
      else member.setRole(roles.findById(id).orElseThrow(DutyService::invalid));
      rule.getMembers().add(member);
    }
    data.saveAndFlush(rule);
    validate();
    return view(rule);
  }

  /**
   * 参数：范围已知，成员不含空引用、不重复且不超过 500 个；LIMIT 上限为正数，按用户的角色计没有成员，其余恰好一个角色；
   * SSD 不按角色的用户计，至少两个成员，上限未填写或在 1 到成员数减一之间；REQUIRES 不按角色的用户计，恰好两个成员。
   */
  private static void checkInput(Input input) {
    List<Long> ids = input.members();
    if (input.kind() == null
        || input.scope() == null
        || !SCOPES.contains(input.scope())
        || ids == null
        || ids.size() > MEMBER_LIMIT
        || ids.stream().anyMatch(Objects::isNull)
        || new HashSet<>(ids).size() != ids.size()) throw invalid();
    Integer maximum = input.maximum();
    boolean users = input.scope().equals("USERS");
    boolean valid =
        switch (input.kind()) {
          case "LIMIT" ->
              maximum != null && maximum > 0 && ids.size() == (input.scope().equals("ROLE") ? 0 : 1);
          case "SSD" ->
              !users && ids.size() >= 2 && (maximum == null || (maximum >= 1 && maximum < ids.size()));
          case "REQUIRES" -> !users && ids.size() == 2;
          default -> false;
        };
    if (!valid) throw invalid();
  }

  /**
   * 已有规则（含停用的）与新规则相同：类型、范围、上限与成员都相同。互斥规则上限未填写与填 1 相同，先决规则不使用上限；
   * 只有先决规则的成员分先后，其余规则的成员不计顺序。
   */
  private static boolean same(View existing, Input input) {
    return existing.kind().equals(input.kind())
        && existing.scope().equals(input.scope())
        && Objects.equals(comparedMaximum(existing.kind(), existing.maximum()), comparedMaximum(input.kind(), input.maximum()))
        && (input.kind().equals("REQUIRES")
            ? existing.members().equals(input.members())
            : new HashSet<>(existing.members()).equals(new HashSet<>(input.members())));
  }

  private static Integer comparedMaximum(String kind, Integer maximum) {
    return switch (kind) {
      case "SSD" -> maximum == null ? 1 : maximum;
      case "REQUIRES" -> null;
      default -> maximum;
    };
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

  /** 对变更后的授权数据逐条检查启用的规则。 */
  public void validate() {
    data.flush();
    List<DutyRule> rules = data.findAll().stream().filter(DutyRule::getEnabled).toList();
    if (rules.isEmpty()) return;
    Snapshot s = snapshot();
    for (DutyRule rule : rules) {
      List<Long> ids = members(rule);
      switch (rule.getKind()) {
        case "LIMIT" -> checkLimit(rule.getScope(), rule.getMaximum(), ids, s);
        case "SSD" -> checkSeparation(rule.getScope(), rule.getMaximum(), ids, s);
        default -> checkPrerequisite(rule.getScope(), ids, s);
      }
    }
  }

  private Snapshot snapshot() {
    Map<Long, Set<Long>> userRoles = new HashMap<>(), edges = new HashMap<>(), rolePermissions = new HashMap<>();
    Set<Long> activeRoles = new HashSet<>(), usable = new HashSet<>();
    for (Role r : roles.findAll()) if (r.getEnabled()) activeRoles.add(r.getId());
    for (RoleHierarchy e : graph.findAll())
      edges.computeIfAbsent(e.getSeniorRole().getId(), k -> new HashSet<>()).add(e.getInheritedRole().getId());
    for (UserRole e : assignments.findAll())
      if (e.getTrusted())
        userRoles.computeIfAbsent(e.getUser().getId(), k -> new HashSet<>()).add(e.getRole().getId());
    for (RolePermission e : grants.findAll())
      if (e.getTrusted()) {
        rolePermissions.computeIfAbsent(e.getRole().getId(), k -> new HashSet<>()).add(e.getPermission().getId());
        if (PermissionService.usable(e.getPermission())) usable.add(e.getPermission().getId());
      }
    return new Snapshot(userRoles, edges, rolePermissions, activeRoles, usable);
  }

  /** 从给定角色沿继承边展开；停用的角色及只经它到达的下级不计入。 */
  private static Set<Long> expand(Snapshot s, Collection<Long> roots) {
    Set<Long> result = new HashSet<>();
    Deque<Long> queue = new ArrayDeque<>(roots);
    while (!queue.isEmpty()) {
      Long id = queue.removeFirst();
      if (s.activeRoles().contains(id) && result.add(id))
        queue.addAll(s.edges().getOrDefault(id, Set.of()));
    }
    return result;
  }

  /** 给定角色展开后的可用权限。 */
  private static Set<Long> permissionsOf(Snapshot s, Collection<Long> roots) {
    Set<Long> result = new HashSet<>();
    for (Long role : expand(s, roots)) result.addAll(s.rolePermissions().getOrDefault(role, Set.of()));
    result.retainAll(s.usablePermissions());
    return result;
  }

  /** LIMIT：按角色的用户计该角色的直接用户数，按角色的权限计该角色的直接权限数，按用户的角色计每个用户的直接角色数。 */
  private static void checkLimit(String scope, int maximum, List<Long> ids, Snapshot s) {
    long count =
        switch (scope) {
          case "USERS" -> s.userRoles().values().stream().filter(r -> r.contains(ids.getFirst())).count();
          case "PERMISSION" -> s.rolePermissions().getOrDefault(ids.getFirst(), Set.of()).size();
          default -> s.userRoles().values().stream().mapToInt(Set::size).max().orElse(0);
        };
    if (count > maximum) throw new ConflictException("RBAC_CARDINALITY_EXCEEDED", "超过直接授权数量上限");
  }

  /** SSD：用户的有效角色；或单个角色的有效权限、用户全部角色合并后的有效权限，持有的成员数都不能超过上限。 */
  private static void checkSeparation(String scope, Integer maximum, List<Long> ids, Snapshot s) {
    int limit = maximum == null ? 1 : maximum;
    if (scope.equals("ROLE")) {
      for (Set<Long> direct : s.userRoles().values()) exclusive(ids, expand(s, direct), limit);
      return;
    }
    for (Long role : s.activeRoles()) exclusive(ids, permissionsOf(s, List.of(role)), limit);
    for (Set<Long> direct : s.userRoles().values()) exclusive(ids, permissionsOf(s, direct), limit);
  }

  private static void exclusive(List<Long> ids, Set<Long> held, int limit) {
    if (ids.stream().filter(held::contains).count() > limit)
      throw new ConflictException("RBAC_MUTUAL_EXCLUSION", "同时拥有互斥的角色或权限");
  }

  /** REQUIRES：用户的有效角色或单个角色的有效权限含目标项时，必须同时含先决项。 */
  private static void checkPrerequisite(String scope, List<Long> ids, Snapshot s) {
    Long required = ids.getFirst(), target = ids.getLast();
    List<Set<Long>> held = new ArrayList<>();
    if (scope.equals("ROLE")) for (Set<Long> direct : s.userRoles().values()) held.add(expand(s, direct));
    else for (Long role : s.activeRoles()) held.add(permissionsOf(s, List.of(role)));
    for (Set<Long> set : held)
      if (set.contains(target) && !set.contains(required))
        throw new ConflictException("RBAC_PREREQUISITE_MISSING", "缺少先决角色或权限");
  }
}
