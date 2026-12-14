package com.cdwy.permission.reactive.api;

import com.cdwy.permission.reactive.domain.IdentityFailure;
import com.cdwy.permission.reactive.domain.IdentityRepository.Department;
import com.cdwy.permission.reactive.domain.IdentityRepository.DepartmentQuery;
import com.cdwy.permission.reactive.domain.IdentityRepository.Permission;
import com.cdwy.permission.reactive.domain.RichAccount.Principal;
import com.cdwy.permission.reactive.domain.RichApplication;
import com.cdwy.permission.reactive.domain.RichRoleGraph.Menu;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;

/** 映射 HTTP 请求与响应，授权规则由领域聚合处理。 */
@Configuration(proxyBeanMethods = false)
public class IdentityRoutes {
  private static final String PREFIX = "/api/apps/{systemCode}/auth/";

  @Bean
  RouterFunction<ServerResponse> identityEndpoints(RichApplication applications) {
    return RouterFunctions.route()
        .GET(PREFIX + "me", request -> principal(request)
            .flatMap(user -> applications.current(user, system(request)))
            .flatMap(result -> ok(new CurrentVO(result.user().username(), result.roles(), result.permissions(),
                result.user().name(), result.user().username()))))
        .GET(PREFIX + "permissions/{permission}", request -> principal(request)
            .flatMap(user -> applications.permitted(user, system(request),
                limited("permission", request.pathVariable("permission"), 128)))
            .flatMap(allowed -> ok(new PermissionCheckVO(allowed))))
        .GET(PREFIX + "api-permissions/{operationId}", request -> principal(request).flatMap(user -> {
          String operation = limited("operationId", request.pathVariable("operationId"), 128);
          return applications.apiPermission(user, system(request), operation)
              .flatMap(allowed -> ok(new ApiCheckVO(operation, allowed)));
        }))
        .GET(PREFIX + "departments", request -> principal(request)
            .flatMap(user -> applications.requireDepartmentAccess(user, system(request)))
            .then(Mono.defer(() -> applications.readDepartmentPage(departmentQuery(request))))
            .flatMap(page -> ok(new PageVO(page.page(), page.pageSize(), page.total(),
                page.items().stream().map(IdentityRoutes::department).toList()))))
        .GET("/api/me/menu", request -> principal(request)
            .flatMap(user -> applications.menu(user, limited("system", request.queryParam("system").orElse(null), 64)))
            .flatMap(menu -> ok(menu.stream().map(IdentityRoutes::menu).toList())))
        .filter((request, next) -> Mono.defer(() -> next.handle(request))
            .onErrorResume(IdentityFailure.class, failure -> ServerResponse.status(failure.status())
                .header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("code", failure.code(), "message", failure.getMessage()))))
        .build();
  }

  /** 响应式安全过滤器只把已验证身份写入上下文。 */
  private static Mono<Principal> principal(ServerRequest request) {
    return request.principal().cast(Authentication.class).map(auth -> (Principal) auth.getPrincipal())
        .switchIfEmpty(Mono.error(IdentityFailure::unauthorized));
  }

  private static String system(ServerRequest request) {
    return request.pathVariable("systemCode");
  }

  /** 参数规则与 MVC 契约一致，空分页参数使用默认值。 */
  private static DepartmentQuery departmentQuery(ServerRequest request) {
    String keyword = limited("keyword", request.queryParam("keyword").orElse(null), 100);
    Long parent = null;
    int page;
    int size;
    try {
      String value = request.queryParam("parentId").orElse("");
      if (!value.isEmpty()) parent = Long.valueOf(value.trim());
      page = Integer.parseInt(request.queryParam("page").filter(p -> !p.isEmpty()).orElse("1").trim());
      size = Integer.parseInt(request.queryParam("pageSize").filter(p -> !p.isEmpty()).orElse("20").trim());
    } catch (NumberFormatException failure) {
      throw badRequest("请求格式不正确，请检查字段类型、必填参数和 JSON");
    }
    if (parent != null && parent < 1) throw badRequest("parentId：须大于等于 1");
    if (page < 1) throw badRequest("page：须大于等于 1");
    if (size < 1 || size > 100) throw badRequest("pageSize：须在 1 到 100 之间");
    return new DepartmentQuery(parent, keyword, page, size);
  }

  private static String limited(String name, String value, int max) {
    if (value != null && value.length() > max) throw badRequest(name + "：最长 " + max + " 个字符");
    return value;
  }

  private static IdentityFailure badRequest(String message) {
    return new IdentityFailure(400, "BAD_REQUEST", message);
  }

  private static Mono<ServerResponse> ok(Object value) {
    return ServerResponse.ok().header("Cache-Control", "no-store")
        .contentType(MediaType.APPLICATION_JSON).bodyValue(value);
  }

  private static DepartmentVO department(Department value) {
    return new DepartmentVO(value.id(), value.code(), value.name(), value.parentId(), value.hasChildren());
  }

  private static MenuVO menu(Menu value) {
    Permission p = value.permission();
    return new MenuVO(new PermissionVO(p.id(), p.systemId(), p.code(), p.name(), p.type(), p.menuPath(), p.parentId(),
        p.active()), value.granted(), value.children().stream().map(IdentityRoutes::menu).toList());
  }

  /** 接入应用读取的当前身份。 */
  public record CurrentVO(String subject, List<String> roles, List<String> permissions, String name, String no) {}

  /** 前端权限查询结果。 */
  public record PermissionCheckVO(boolean allowed) {}

  /** 后端操作权限查询结果。 */
  public record ApiCheckVO(String operationId, boolean allowed) {}

  /** 本级部门目录分页。 */
  public record PageVO(int page, int pageSize, long total, List<DepartmentVO> items) {}

  /** 部门行与下钻标记。 */
  public record DepartmentVO(long id, String code, String name, Long parentId, boolean hasChildren) {}

  /** 菜单和按钮的可见属性。 */
  public record PermissionVO(long id, long systemId, String code, String name, String type,
                             String menuPath, Long parentId, boolean active) {}

  /** 用户导航树节点，容器可见不等于拥有权限。 */
  public record MenuVO(PermissionVO permission, boolean granted, List<MenuVO> children) {}
}
