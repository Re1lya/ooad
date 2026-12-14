package com.cdwy.permission.reactive.domain;

import com.cdwy.permission.reactive.domain.IdentityRepository.Application;
import com.cdwy.permission.reactive.domain.IdentityRepository.Edge;
import com.cdwy.permission.reactive.domain.IdentityRepository.Permission;
import com.cdwy.permission.reactive.domain.IdentityRepository.Role;
import com.cdwy.permission.reactive.domain.IdentityRepository.SignedLink;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import reactor.core.publisher.Mono;

/** RBAC1 聚合按层读取启用角色，自行展开继承并计算已验签的授权。 */
public final class RichRoleGraph {
  private final IdentityRepository repository;
  private final Integrity integrity;

  public RichRoleGraph(IdentityRepository repository, Integrity integrity) {
    this.repository = repository;
    this.integrity = integrity;
  }

  /** 为指定应用或整个目录生成当前用户的授权与菜单快照。 */
  public Mono<Access> access(long userId, Application scope) {
    return repository.assigned(userId)
        .filter(link -> integrity.valid(link.signature(), "sys_user_role", link.id(), userId, link.right()))
        .map(SignedLink::right).collectList()
        .flatMap(roots -> Mono.just(new Traversal(roots))
            .expand(traversal -> loadNext(traversal)).last()
            .flatMap(traversal -> readAccess(traversal, scope)));
  }

  /** 批量加载下一层，仅从启用角色沿继承边前进。 */
  private Mono<Traversal> loadNext(Traversal traversal) {
    Set<Long> pending = new LinkedHashSet<>(traversal.frontier);
    pending.removeAll(traversal.visited);
    if (pending.isEmpty()) return Mono.empty();
    traversal.visited.addAll(pending);
    return repository.roles(pending).filter(Role::enabled).collectList()
        .flatMap(roles -> {
          Set<Long> enabled = new LinkedHashSet<>();
          for (Role role : roles) {
            traversal.roles.put(role.id(), role);
            enabled.add(role.id());
          }
          return enabled.isEmpty() ? Mono.just(List.<Edge>of())
              : repository.inheritance(enabled).collectList();
        })
        .map(edges -> {
          for (Edge edge : edges) {
            traversal.children.computeIfAbsent(edge.left(), id -> new ArrayList<>()).add(edge.right());
          }
          traversal.frontier = edges.stream().map(Edge::right).toList();
          return traversal;
        });
  }

  /** 与 MVC 一样，先按直接角色顺序，再按各直接角色的广度优先顺序读取有效权限。 */
  private Mono<Access> readAccess(Traversal traversal, Application scope) {
    Set<Long> ordered = traversal.orderedIds();
    if (ordered.isEmpty()) return Mono.just(new Access(List.of(), List.of(), Map.of()));
    Long applicationId = scope == null ? null : scope.id();
    Mono<List<Application>> apps = scope == null ? repository.applications().collectList()
        : Mono.just(List.of(scope));
    return Mono.zip(apps, repository.permissions(applicationId).collectList(),
        repository.grants(ordered, applicationId)
            .filter(link -> integrity.valid(link.signature(), "sys_role_permission", link.id(),
                link.left(), link.right())).collectList())
        .map(data -> {
          Map<Long, Permission> nodes = new HashMap<>();
          data.getT2().forEach(permission -> nodes.put(permission.id(), permission));
          Set<Long> enabled = new HashSet<>();
          data.getT1().stream().filter(Application::enabled).forEach(app -> enabled.add(app.id()));
          Map<Long, List<SignedLink>> byRole = new HashMap<>();
          data.getT3().forEach(link -> byRole.computeIfAbsent(link.left(), id -> new ArrayList<>()).add(link));
          Set<Long> grants = new LinkedHashSet<>();
          for (long roleId : ordered) {
            for (SignedLink link : byRole.getOrDefault(roleId, List.of())) {
              if (usable(link.right(), nodes, enabled)) grants.add(link.right());
            }
          }
          return new Access(ordered.stream().map(traversal.roles::get).map(Role::code).toList(),
              grants.stream().map(nodes::get).toList(), Map.copyOf(nodes));
        });
  }

  /** 停用权限、停用应用和祖先环都会使该授权失效。 */
  private static boolean usable(long id, Map<Long, Permission> nodes, Set<Long> enabled) {
    Set<Long> seen = new HashSet<>();
    for (Permission node = nodes.get(id); node != null;
        node = node.parentId() == null ? null : nodes.get(node.parentId())) {
      if (!seen.add(node.id()) || !node.active() || !enabled.contains(node.systemId())) return false;
    }
    return nodes.containsKey(id);
  }

  /** 单次订阅独占的继承加载状态。 */
  private static final class Traversal {
    private final List<Long> roots;
    private final Set<Long> visited = new HashSet<>();
    private final Map<Long, Role> roles = new HashMap<>();
    private final Map<Long, List<Long>> children = new HashMap<>();
    private List<Long> frontier;

    private Traversal(List<Long> roots) {
      this.roots = roots;
      this.frontier = roots;
    }

    private Set<Long> orderedIds() {
      Set<Long> ordered = new LinkedHashSet<>();
      for (long root : roots) {
        Deque<Long> pending = new ArrayDeque<>();
        pending.add(root);
        while (!pending.isEmpty()) {
          long id = pending.removeFirst();
          if (roles.containsKey(id) && ordered.add(id)) pending.addAll(children.getOrDefault(id, List.of()));
        }
      }
      return ordered;
    }
  }

  /** 请求内有效授权，由目录补全导航祖先。 */
  public record Access(List<String> roles, List<Permission> granted, Map<Long, Permission> directory) {
    public Set<Long> grantedIds() {
      Set<Long> ids = new LinkedHashSet<>();
      granted.forEach(permission -> ids.add(permission.id()));
      return ids;
    }

    /** 应用过滤只约束真实授权节点，补出的祖先仍沿原目录读取。 */
    public List<Menu> menu(Long applicationId) {
      Set<Long> exact = new LinkedHashSet<>();
      Set<Long> included = new LinkedHashSet<>();
      for (Permission grant : granted) {
        if (applicationId != null && applicationId != grant.systemId()) continue;
        exact.add(grant.id());
        for (Permission node = grant; node != null && included.add(node.id());
            node = node.parentId() == null ? null : directory.get(node.parentId())) {
          // 父级已经补全时，该路径的更高层已由此前的权限处理。
        }
      }
      Map<Long, List<Permission>> children = new LinkedHashMap<>();
      List<Permission> roots = new ArrayList<>();
      for (long id : included) {
        Permission node = directory.get(id);
        if (node.parentId() == null) roots.add(node);
        else children.computeIfAbsent(node.parentId(), key -> new ArrayList<>()).add(node);
      }
      return branches(roots, children, exact);
    }

    private static List<Menu> branches(Collection<Permission> nodes,
        Map<Long, List<Permission>> children, Set<Long> exact) {
      return nodes.stream().map(node -> new Menu(node, exact.contains(node.id()),
          branches(children.getOrDefault(node.id(), List.of()), children, exact))).toList();
    }
  }

  /** 页面导航树，祖先可出现但不自动授予权限。 */
  public record Menu(Permission permission, boolean granted, List<Menu> children) {}
}
