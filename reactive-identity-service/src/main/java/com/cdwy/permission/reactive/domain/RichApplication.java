package com.cdwy.permission.reactive.domain;

import static com.cdwy.permission.reactive.domain.IdentityFailure.forbidden;

import com.cdwy.permission.reactive.domain.IdentityRepository.Application;
import com.cdwy.permission.reactive.domain.IdentityRepository.DepartmentPage;
import com.cdwy.permission.reactive.domain.IdentityRepository.DepartmentQuery;
import com.cdwy.permission.reactive.domain.IdentityRepository.Edge;
import com.cdwy.permission.reactive.domain.IdentityRepository.Permission;
import com.cdwy.permission.reactive.domain.IdentityRepository.Resource;
import com.cdwy.permission.reactive.domain.RichAccount.Principal;
import com.cdwy.permission.reactive.domain.RichRoleGraph.Access;
import com.cdwy.permission.reactive.domain.RichRoleGraph.Menu;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import reactor.core.publisher.Mono;

/** 应用聚合自行读取资源与权限，计算该应用的身份、接口授权和部门目录。 */
public final class RichApplication {
  private static final Access EMPTY = new Access(List.of(), List.of(), java.util.Map.of());
  private final IdentityRepository repository;
  private final RichRoleGraph graph;
  private final ResourcePaths paths;

  public RichApplication(IdentityRepository repository, RichRoleGraph graph, ResourcePaths paths) {
    this.repository = repository;
    this.graph = graph;
    this.paths = paths;
  }

  /** 返回应用内身份和有效权限码，控制台管理员角色只向控制台呈现。 */
  public Mono<Current> current(Principal user, String code) {
    return application(code).flatMap(app -> access(user, app).flatMap(access -> {
      List<String> roleCodes = access.roles().stream()
          .filter(role -> "rbac".equals(code) || !"rbac-admin".equals(role)).toList();
      Set<String> codes = new LinkedHashSet<>();
      access.granted().stream().map(Permission::code).forEach(codes::add);
      if (codes.isEmpty()) return Mono.just(new Current(user, roleCodes, List.of()));
      return boundCodes(app, access.grantedIds()).map(apiCodes -> {
        codes.addAll(apiCodes);
        return new Current(user, roleCodes, List.copyOf(codes));
      });
    }));
  }

  /** 检查当前应用的前端权限码。 */
  public Mono<Boolean> permitted(Principal user, String code, String permission) {
    return application(code).flatMap(app -> access(user, app))
        .map(access -> access.granted().stream().anyMatch(grant -> grant.code().equals(permission)));
  }

  /** 精确操作标识优先，启用的共享资源可通过相同权限码参与判断。 */
  public Mono<Boolean> apiPermission(Principal user, String code, String operationId) {
    return application(code).flatMap(app -> repository.resources(app.id())
        .filter(resource -> operationId.equals(resource.operationId()) || operationId.equals(resource.code()))
        .collectList().flatMap(resources -> {
          if (resources.isEmpty()) return Mono.error(new IdentityFailure(
              404, "API_OPERATION_NOT_FOUND", "没有找到对应的 API 操作"));
          Optional<Resource> exact = resources.stream().filter(resource ->
              operationId.equals(resource.operationId()) && !operationId.equals(resource.code())).findFirst();
          List<Resource> candidates = exact.map(List::of).orElse(resources);
          return access(user, app).flatMap(access -> callable(candidates, access.grantedIds()));
        }));
  }

  /** 个人菜单使用全局权限目录，应用筛选只约束菜单的实际授权。 */
  public Mono<List<Menu>> menu(Principal user, String code) {
    if (code == null) return graph.access(user.id(), null).map(access -> access.menu(null));
    return application(code).flatMap(app -> graph.access(user.id(), null).map(access -> access.menu(app.id())));
  }

  /** 目录匹配先于授权，停用的具体路由不会被更宽泛的路由替代。 */
  public Mono<Void> requireDepartmentAccess(Principal user, String code) {
    return repository.application(code).filter(Application::enabled)
        .flatMap(app -> repository.resources(app.id()).collectList()
            .flatMap(resources -> Mono.justOrEmpty(paths.bestGet(resources, "/auth/departments"))))
        .switchIfEmpty(Mono.error(() -> forbidden("此接口尚未注册为有效 API 资源")))
        .flatMap(resource -> {
          if (!resource.active()) return Mono.error(forbidden("此 API 资源已停用"));
          return graph.access(user.id(), null).flatMap(access -> callable(List.of(resource), access.grantedIds()));
        })
        .flatMap(allowed -> allowed ? Mono.empty()
            : Mono.error(forbidden("当前用户没有此 API 资源的访问权限")));
  }

  /** 上级存在后才查询本级分页。 */
  public Mono<DepartmentPage> readDepartmentPage(DepartmentQuery query) {
    Mono<Boolean> parentExists = query.parentId() == null ? Mono.just(true)
        : repository.departmentExists(query.parentId());
    return parentExists.flatMap(exists -> {
      if (!exists) return Mono.error(new IdentityFailure(404, "IDENTITY_DEPARTMENT_NOT_FOUND", "部门不存在"));
      return Mono.zip(repository.countDepartments(query), repository.departments(query).collectList())
          .map(rows -> new DepartmentPage(query.page(), query.pageSize(), rows.getT1(), rows.getT2()));
    });
  }

  /** 仅返回当前应用中绑定且启用的资源权限码，保持资源主键顺序。 */
  private Mono<List<String>> boundCodes(Application app, Set<Long> grantedIds) {
    return repository.resources(app.id()).filter(resource -> resource.active() && resource.code() != null)
        .collectList().flatMap(resources -> boundResourceIds(resources, grantedIds)
            .map(ids -> resources.stream().filter(resource -> ids.contains(resource.id())).map(Resource::code).toList()));
  }

  /** API 资源需至少绑定一项真实有效权限。 */
  private Mono<Boolean> callable(List<Resource> resources, Set<Long> grantedIds) {
    return boundResourceIds(resources.stream().filter(Resource::active).toList(), grantedIds)
        .map(ids -> !ids.isEmpty());
  }

  private Mono<Set<Long>> boundResourceIds(List<Resource> resources, Set<Long> grantedIds) {
    if (resources.isEmpty() || grantedIds.isEmpty()) return Mono.just(Set.of());
    Set<Long> ids = new LinkedHashSet<>();
    resources.stream().map(Resource::id).forEach(ids::add);
    return repository.bindings(ids).filter(link -> grantedIds.contains(link.left()))
        .map(Edge::right).collect(java.util.stream.Collectors.toSet());
  }

  private Mono<Application> application(String code) {
    return repository.application(code).switchIfEmpty(Mono.error(() ->
        new IdentityFailure(404, "SYSTEM_NOT_FOUND", "接入应用不存在")));
  }

  private Mono<Access> access(Principal user, Application app) {
    return app.enabled() ? graph.access(user.id(), app) : Mono.just(EMPTY);
  }

  /** 领域通过端口选择最具体的 GET 资源。 */
  public interface ResourcePaths {
    Optional<Resource> bestGet(List<Resource> resources, String path);
  }

  /** 当前身份的业务结果。 */
  public record Current(Principal user, List<String> roles, List<String> permissions) {}
}
