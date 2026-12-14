package com.cdwy.permission.reactive.domain;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 领域模型所需的只读查询能力和读取结果。 */
public interface IdentityRepository {
  Mono<AccountRow> account(long id);
  Flux<SignedLink> assigned(long userId);
  Flux<Role> roles(Set<Long> ids);
  Flux<Edge> inheritance(Set<Long> seniorIds);
  Flux<SignedLink> grants(Set<Long> roleIds, Long applicationId);
  Mono<Application> application(String code);
  Flux<Application> applications();
  Flux<Permission> permissions(Long applicationId);
  Flux<Resource> resources(long applicationId);
  Flux<Edge> bindings(Set<Long> resourceIds);
  Mono<Boolean> departmentExists(long id);
  Flux<Department> departments(DepartmentQuery query);
  Mono<Long> countDepartments(DepartmentQuery query);

  /** 账号和人员信息的持久化投影。 */
  record AccountRow(long id, String username, String passwordHash, String encryptedName, String phone,
                    boolean enabled, boolean administrator, long credentialVersion, String personType,
                    Instant expiresAt, Long departmentId, String companyName, String jobTitle,
                    String sourceDepartment, String signature) {}

  /** 带完整性签名的用户角色或角色权限关联。 */
  record SignedLink(long id, long left, long right, String signature) {}

  /** 只读关联的起点与终点。 */
  record Edge(long left, long right) {}

  /** 角色含启用状态，供继承展开时判断。 */
  record Role(long id, String code, boolean enabled) {}

  /** 应用编码与当前启停状态。 */
  record Application(long id, String code, boolean enabled) {}

  /** 前端权限同时作为菜单节点的数据。 */
  record Permission(long id, long systemId, String code, String name, String type,
                    String menuPath, Long parentId, boolean active) {}

  /** 已登记的后端接口资源。 */
  record Resource(long id, String code, String operationId, String method, String path, boolean active) {}

  /** 部门目录中的一行及下钻标记。 */
  record Department(long id, String code, String name, Long parentId, boolean hasChildren) {}

  /** 控制器已校验的分页条件。 */
  record DepartmentQuery(Long parentId, String keyword, int page, int pageSize) {
    /** 从 1 开始的 API 页码转换为数据库偏移。 */
    public long offset() {
      return (long) (page - 1) * pageSize;
    }
  }

  /** 部门列表和分页元信息。 */
  record DepartmentPage(int page, int pageSize, long total, List<Department> items) {}
}
