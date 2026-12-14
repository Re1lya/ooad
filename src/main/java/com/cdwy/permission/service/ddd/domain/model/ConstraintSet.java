package com.cdwy.permission.service.ddd.domain.model;

import java.util.*;

/** 事务内的授权快照。直接授权用于计数，有效集合通过可用的继承路径展开。 */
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

  /** 直接关系重复写入不增加基数。 */
  public long maximum(String scope, List<Long> members) {
    if (scope.equals("USERS"))
      return users.values().stream().filter(ids -> ids.contains(members.getFirst())).count();
    if (scope.equals("PERMISSION")) return permissions.get(members.getFirst()).size();
    return users.values().stream().mapToInt(Set::size).max().orElse(0);
  }

  private Set<Long> expand(Collection<Long> roots) {
    Set<Long> result = new HashSet<>();
    Deque<Long> queue = new ArrayDeque<>(roots);
    while (!queue.isEmpty()) {
      Long id = queue.removeFirst();
      if (active.contains(id) && result.add(id)) queue.addAll(edges.getOrDefault(id, Set.of()));
    }
    return result;
  }

  /** 同一用户的多条角色路径先合并；权限按每个角色分别展开。 */
  public void inspect(String scope, java.util.function.Consumer<Set<Long>> check) {
    if (scope.equals("ROLE")) {
      users.values().forEach(ids -> check.accept(expand(ids)));
      return;
    }
    for (Long id : active) {
      Set<Long> effective = new HashSet<>();
      for (Long source : expand(List.of(id))) effective.addAll(permissions.get(source));
      effective.retainAll(usable);
      check.accept(effective);
    }
  }
}
