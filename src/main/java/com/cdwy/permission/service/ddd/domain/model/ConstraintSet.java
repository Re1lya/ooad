package com.cdwy.permission.service.ddd.domain.model;

import java.util.*;
import java.util.stream.Stream;

/** 事务内的授权快照。直接关系用于计数，有效集合通过启用角色的继承路径展开。 */
public final class ConstraintSet {
  private final Map<Long, Set<Long>> users = new HashMap<>();
  private final Map<Long, Set<Long>> permissions = new HashMap<>();
  private final Map<Long, Set<Long>> edges = new HashMap<>();
  private final Set<Long> active = new HashSet<>();
  private final Set<Long> usable = new HashSet<>();

  public void role(Long id, boolean enabled) {
    permissions.put(id, new HashSet<>());
    if (enabled) active.add(id);
  }

  public void inherit(Long senior, Long junior) {
    edges.computeIfAbsent(senior, k -> new HashSet<>()).add(junior);
  }

  public void assign(Long user, Long role) {
    users.computeIfAbsent(user, k -> new HashSet<>()).add(role);
  }

  public void grant(Long role, Long permission, boolean enabled) {
    permissions.get(role).add(permission);
    if (enabled) usable.add(permission);
  }

  /** 直接关系数：按角色的用户计该角色的用户数，按角色的权限计该角色的权限数，按用户的角色计各用户角色数的最大值。 */
  public long directCount(String scope, List<Long> members) {
    if (scope.equals("USERS"))
      return users.values().stream().filter(ids -> ids.contains(members.getFirst())).count();
    if (scope.equals("PERMISSION")) return permissions.get(members.getFirst()).size();
    return users.values().stream().mapToInt(Set::size).max().orElse(0);
  }

  /** 沿继承边展开；停用的角色及只经它到达的下级不计入。 */
  private Set<Long> expand(Collection<Long> roots) {
    Set<Long> result = new HashSet<>();
    Deque<Long> queue = new ArrayDeque<>(roots);
    while (!queue.isEmpty()) {
      Long id = queue.removeFirst();
      if (active.contains(id) && result.add(id)) queue.addAll(edges.getOrDefault(id, Set.of()));
    }
    return result;
  }

  /** 给定角色展开后的可用权限。 */
  private Set<Long> permissionsOf(Collection<Long> roots) {
    Set<Long> effective = new HashSet<>();
    for (Long source : expand(roots)) effective.addAll(permissions.get(source));
    effective.retainAll(usable);
    return effective;
  }

  /** 每个用户的有效角色：同一用户的多条角色路径先合并。 */
  public Stream<Set<Long>> rolesOfUsers() {
    return users.values().stream().map(this::expand);
  }

  /** 每个启用角色的有效权限，含继承所得。 */
  public Stream<Set<Long>> permissionsOfRoles() {
    return active.stream().map(id -> permissionsOf(List.of(id)));
  }

  /** 每个用户全部角色合并后的有效权限。 */
  public Stream<Set<Long>> permissionsOfUsers() {
    return users.values().stream().map(this::permissionsOf);
  }
}
