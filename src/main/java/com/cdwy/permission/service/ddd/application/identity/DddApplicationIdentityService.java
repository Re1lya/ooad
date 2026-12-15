package com.cdwy.permission.service.ddd.application.identity;

import com.cdwy.permission.service.auth.ConsoleCatalog;
import com.cdwy.permission.service.ddd.domain.model.*;
import com.cdwy.permission.service.ddd.domain.repository.*;
import com.cdwy.permission.service.ddd.domain.repository.AssignmentRepository.Link;
import com.cdwy.permission.service.port.auth.CredentialGateway;
import com.cdwy.permission.service.port.data.IdentityData;
import com.cdwy.permission.service.port.data.AuditData;
import com.cdwy.permission.service.port.data.PermissionData;
import com.cdwy.permission.service.port.data.UserData;
import com.cdwy.permission.service.port.error.ResourceNotFoundException;
import com.cdwy.permission.service.port.error.ForbiddenException;
import com.cdwy.permission.service.port.identity.ApplicationIdentityUseCase;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * DDD 应用服务：只负责加载聚合与编排，规则由领域对象承担。
 *
 * <ul>
 *   <li>{@link AuthorizationSnapshot}：展开角色继承、计算有效角色与应用内有效权限（信息专家）；
 *   <li>{@link ManagedSystem}：自身是否启用；{@link Account}：账号是否可用；
 *   <li>{@link ProtectedResource}：资源自己判断能否提供后端权限码、能否被调用；
 *   <li>目录查询经 {@link DepartmentDirectory}、{@link AccountRepository} 端口在数据库分页。
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@ConditionalOnProperty(name = "app.backend-strategy", havingValue = "ddd")
public class DddApplicationIdentityService implements ApplicationIdentityUseCase {
  private static final Logger log = LoggerFactory.getLogger(DddApplicationIdentityService.class);

  private final AccountRepository accounts;
  private final RoleCatalog roles;
  private final PermissionCatalog permissions;
  private final SystemCatalog systems;
  private final ResourceCatalog resources;
  private final AssignmentRepository assignments;
  private final DepartmentDirectory departments;
  private final CredentialGateway credentials;
  private final com.cdwy.permission.service.port.audit.AuditTrailUseCase audit;

  /** 返回实际装载模式。 */
  @Override
  public String strategy() {
    return "ddd";
  }

  /** 加载快照后交给领域对象计算；应用停用或账号失效时不返回任何角色与权限。 */
  @Override
  public IdentityData.Current current(Long userId, String systemCode) {
    ManagedSystem app = system(systemCode);
    Account account = account(userId);
    if (!usable(app, account))
      return new IdentityData.Current(
          account.getUsername(),
          List.of(),
          List.of(),
          account.getDisplayName(),
          account.getUsername());

    RoleContext context = roleContext(userId);
    AuthorizationSnapshot snapshot = snapshot(app, context);
    List<String> roleCodes = snapshot.effectiveRoles(context.assigned()).stream()
        .map(AccessRole::getCode)
        .filter(code -> ConsoleCatalog.isSystem(systemCode) || !ConsoleCatalog.isAdminRole(code))
        .toList();
    List<PermissionData.View> granted = snapshot.grantedIn(app.getId(), context.assigned());
    Set<String> codes = new LinkedHashSet<>();
    granted.forEach(view -> codes.add(view.code()));
    List<Long> grantedIds = granted.stream().map(PermissionData.View::id).toList();
    for (ProtectedResource resource : resources.boundTo(app.getId(), grantedIds)) {
      resource.authorityCode().ifPresent(codes::add);
    }
    log.info(
        "接入应用 {} 查询身份：用户 {} 角色 {} 个、权限码 {} 个",
        systemCode,
        account.getUsername(),
        roleCodes.size(),
        codes.size());
    return new IdentityData.Current(
        account.getUsername(),
        roleCodes,
        List.copyOf(codes),
        account.getDisplayName(),
        account.getUsername());
  }

  /** 按登录名查询人员，工号沿用登录名。 */
  @Override
  public IdentityData.User lookup(String systemCode, String userId) {
    system(systemCode);
    Account account =
        accounts
            .username(userId)
            .orElseThrow(
                () -> new ResourceNotFoundException("IDENTITY_USER_NOT_FOUND", "统一身份认证系统中没有找到该用户"));
    return new IdentityData.User(
        account.getUsername(), account.getUsername(), account.getDisplayName());
  }

  /** 由快照给出应用内有效前端权限，再看是否包含该权限码。 */
  @Override
  public boolean permitted(Long userId, String systemCode, String permission) {
    ManagedSystem app = system(systemCode);
    Account account = account(userId);
    return usable(app, account) && granted(app, roleContext(userId)).stream()
        .anyMatch(view -> view.code().equals(permission));
  }

  /** 加载应用内候选接口，交由领域规则判断共享标识和有效授权。 */
  @Override
  public IdentityData.ApiCheck apiPermission(Long userId, String systemCode, String operationId) {
    ManagedSystem app = system(systemCode);
    List<ProtectedResource> candidates = ProtectedResource.authorityCandidates(
        operationId, resources.forAuthorityCheck(app.getId(), operationId));
    if (candidates.isEmpty())
      throw new ResourceNotFoundException("API_OPERATION_NOT_FOUND", "没有找到对应的 API 操作");
    Account account = account(userId);
    if (!usable(app, account)) return new IdentityData.ApiCheck(operationId, false);
    Set<Long> grantedIds = new HashSet<>();
    granted(app, roleContext(userId)).forEach(view -> grantedIds.add(view.id()));
    if (grantedIds.isEmpty()) return new IdentityData.ApiCheck(operationId, false);
    List<Long> resourceIds = candidates.stream().map(ProtectedResource::getId).toList();
    Map<Long, List<Long>> boundByResource = new HashMap<>();
    for (Link link : assignments.bindingsFor(resourceIds)) {
      boundByResource.computeIfAbsent(link.right(), key -> new ArrayList<>()).add(link.left());
    }
    boolean allowed = candidates.stream().anyMatch(resource -> resource.callableBy(
        grantedIds, boundByResource.getOrDefault(resource.getId(), List.of())));
    return new IdentityData.ApiCheck(operationId, allowed);
  }

  /** 领域快照算出本应用的有效菜单与按钮，再由所绑定的资源自己给出可用的后端权限码。 */
  @Override
  public List<String> apiPermissions(Long userId, String systemCode) {
    ManagedSystem app = system(systemCode);
    Account account = account(userId);
    if (!usable(app, account)) return List.of();
    List<Long> grantedIds =
        granted(app, roleContext(userId)).stream().map(PermissionData.View::id).toList();
    if (grantedIds.isEmpty()) return List.of();
    Set<String> codes = new LinkedHashSet<>();
    for (ProtectedResource resource : resources.boundTo(app.getId(), grantedIds)) {
      resource.authorityCode().ifPresent(codes::add);
    }
    return List.copyOf(codes);
  }

  /** 一层部门经端口分页读取，再批量判断是否有子部门。 */
  @Override
  public IdentityData.Page<IdentityData.Department> departments(
      String systemCode, Long parentId, IdentityData.Query query) {
    system(systemCode);
    if (parentId != null && departments.find(parentId).isEmpty()) throw missingDepartment();
    UserData.Page<DepartmentNode> rows =
        departments.level(parentId, query.keyword(), query.page(), query.pageSize());
    Set<Long> parents =
        departments.withChildren(rows.items().stream().map(DepartmentNode::getId).toList());
    return new IdentityData.Page<>(
        query.page(),
        query.pageSize(),
        rows.total(),
        rows.items().stream()
            .map(
                n ->
                    new IdentityData.Department(
                        n.getId(),
                        n.getCode(),
                        n.getName(),
                        n.getParentId(),
                        parents.contains(n.getId())))
            .toList());
  }

  /** 部门存在时经端口分页读取成员。 */
  @Override
  public IdentityData.Page<IdentityData.DepartmentUser> departmentUsers(
      String systemCode, Long departmentId, IdentityData.Query query) {
    system(systemCode);
    DepartmentNode department = departments.find(departmentId).orElseThrow(this::missingDepartment);
    UserData.Page<Account> rows =
        accounts.members(departmentId, query.keyword(), query.page(), query.pageSize());
    return new IdentityData.Page<>(
        query.page(),
        query.pageSize(),
        rows.total(),
        rows.items().stream()
            .map(
                a ->
                    new IdentityData.DepartmentUser(
                        a.getUsername(),
                        a.getUsername(),
                        a.getDisplayName(),
                        department.getId(),
                        department.getName()))
            .toList());
  }

  /** 按当前用户的角色和应用读取权限，保留权限树祖先以校验启用状态。 */
  private AuthorizationSnapshot snapshot(ManagedSystem app, RoleContext context) {
    List<Long> roleIds = context.roles().stream().map(AccessRole::getId).toList();
    return new AuthorizationSnapshot(
        context.roles(),
        roleIds.isEmpty() ? List.of() : permissions.forSystem(app.getId()),
        List.of(app),
        context.edges(),
        assignments.rolePermissionsFor(roleIds, app.getId()));
  }

  /** 从本次请求的领域快照计算当前应用的有效权限。 */
  private List<PermissionData.View> granted(ManagedSystem app, RoleContext context) {
    return snapshot(app, context).grantedIn(app.getId(), context.assigned());
  }

  /** 从直接角色出发按层批量加载继承边；停用角色不会扩大下一层加载范围。 */
  private RoleContext roleContext(Long userId) {
    List<Long> assigned = assignments.rolesOf(userId);
    List<AccessRole> loaded = new ArrayList<>();
    List<Link> edges = new ArrayList<>();
    Set<Long> visited = new HashSet<>();
    List<Long> frontier = assigned;
    while (!frontier.isEmpty()) {
      List<Long> pending = frontier.stream().filter(visited::add).toList();
      if (pending.isEmpty()) break;
      List<AccessRole> batch = roles.findAll(pending);
      loaded.addAll(batch);
      List<Long> enabled = batch.stream().filter(AccessRole::getEnabled).map(AccessRole::getId).toList();
      List<Link> outgoing = assignments.hierarchyFrom(enabled);
      edges.addAll(outgoing);
      frontier = outgoing.stream().map(Link::right).toList();
    }
    return new RoleContext(assigned, loaded, edges);
  }

  /** 持久化端口为本次请求加载的角色子图。 */
  private record RoleContext(List<Long> assigned, List<AccessRole> roles, List<Link> edges) {}

  /** 应用启用且账号可用（启用、未过期）时，用户在该应用内才有任何角色与权限。 */
  private boolean usable(ManagedSystem app, Account account) {
    return app.getEnabled() && account.usable(credentials.now());
  }

  /** 以当前有效的控制台管理员角色或本应用授权判定审计查询资格。 */
  @Override
  public AuditData.Page auditLogs(Long userId, String systemCode, AuditData.Query query) {
    ManagedSystem app = system(systemCode);
    Account account = account(userId);
    if (!account.usable(credentials.now()))
      throw new ForbiddenException("当前用户在该应用内没有任何有效权限，不能查看审计日志");
    RoleContext context = roleContext(userId);
    AuthorizationSnapshot snapshot = snapshot(app, context);
    boolean administrator = snapshot.effectiveRoles(context.assigned()).stream()
        .map(AccessRole::getCode).anyMatch(ConsoleCatalog::isAdminRole);
    if (!administrator && (!app.getEnabled() || snapshot.grantedIn(app.getId(), context.assigned()).isEmpty()))
      throw new ForbiddenException("当前用户在该应用内没有任何有效权限，不能查看审计日志");
    return audit.query(systemCode, query);
  }

  /** 应用存在 → 账号存在 → 写入（操作人快照由审计服务记录）。 */
  @Override
  @Transactional
  public AuditData.Entry writeAuditLog(Long userId, String systemCode, AuditData.Write write) {
    system(systemCode);
    account(userId);
    return audit.write(systemCode, userId, write);
  }

  private Account account(Long id) {
    return accounts.find(id).orElseThrow(() -> new ResourceNotFoundException("USER_NOT_FOUND", "用户不存在"));
  }

  private ManagedSystem system(String code) {
    return systems.findByCode(code)
        .orElseThrow(() -> new ResourceNotFoundException("SYSTEM_NOT_FOUND", "接入应用不存在"));
  }

  private ResourceNotFoundException missingDepartment() {
    return new ResourceNotFoundException("IDENTITY_DEPARTMENT_NOT_FOUND", "部门不存在");
  }
}
