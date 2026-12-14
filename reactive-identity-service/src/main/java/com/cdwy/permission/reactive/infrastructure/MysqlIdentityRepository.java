package com.cdwy.permission.reactive.infrastructure;

import com.cdwy.permission.reactive.domain.IdentityRepository;
import io.r2dbc.spi.Row;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Set;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 通过 R2DBC 查询主工程现有表，所有标识与查询参数使用绑定变量。 */
@Repository
class MysqlIdentityRepository implements IdentityRepository {
  private static final String DEPARTMENT_FILTER = """
      FROM sys_department d
      WHERE d.parent_id <=> :parent
        AND (:pattern IS NULL OR LOWER(d.name) LIKE :pattern ESCAPE '!'
          OR LOWER(d.code) LIKE :pattern ESCAPE '!')
      """;
  private final DatabaseClient client;

  MysqlIdentityRepository(DatabaseClient client) {
    this.client = client;
  }

  /** MySQL DATETIME 按主工程写入协议解释为 UTC，BIT 从 SQL 显式转换。 */
  @Override
  public Mono<AccountRow> account(long id) {
    return client.sql("""
        SELECT u.id, a.username, a.password_hash, u.display_name, u.phone,
          u.enabled + 0 AS enabled, u.administrator + 0 AS administrator,
          u.credential_version, u.person_type, u.expires_at, u.department_id,
          u.company_name, u.job_title, u.source_department, u.signature
        FROM sys_user u JOIN sys_account a ON a.user_id = u.id WHERE u.id = :id
        """).bind("id", id).map((row, metadata) -> new AccountRow(
            id(row, "id"), text(row, "username"), text(row, "password_hash"), text(row, "display_name"),
            text(row, "phone"), flag(row, "enabled"), flag(row, "administrator"), id(row, "credential_version"),
            text(row, "person_type"), instant(row), row.get("department_id", Long.class),
            text(row, "company_name"), text(row, "job_title"), text(row, "source_department"),
            text(row, "signature"))).one();
  }

  @Override
  public Flux<SignedLink> assigned(long userId) {
    return client.sql("""
        SELECT id, user_id AS left_id, role_id AS right_id, signature
        FROM sys_user_role WHERE user_id = :id ORDER BY id
        """).bind("id", userId).map((row, metadata) -> signedLink(row)).all();
  }

  @Override
  public Flux<Role> roles(Set<Long> ids) {
    return client.sql("SELECT id, code, enabled + 0 AS enabled FROM sys_role WHERE id IN (:ids) ORDER BY id")
        .bind("ids", ids).map((row, metadata) ->
            new Role(id(row, "id"), text(row, "code"), flag(row, "enabled"))).all();
  }

  @Override
  public Flux<Edge> inheritance(Set<Long> seniorIds) {
    return client.sql("""
        SELECT senior_role_id AS left_id, inherited_role_id AS right_id
        FROM sys_role_hierarchy WHERE senior_role_id IN (:ids) ORDER BY id
        """).bind("ids", seniorIds).map((row, metadata) -> edge(row)).all();
  }

  @Override
  public Flux<SignedLink> grants(Set<Long> roleIds, Long applicationId) {
    String query = """
        SELECT g.id, g.role_id AS left_id, g.permission_id AS right_id, g.signature
        FROM sys_role_permission g JOIN sys_permission p ON p.id = g.permission_id
        WHERE g.role_id IN (:ids)
        """ + (applicationId == null ? "" : " AND p.system_id = :app") + " ORDER BY g.id";
    DatabaseClient.GenericExecuteSpec sql = client.sql(query).bind("ids", roleIds);
    if (applicationId != null) sql = sql.bind("app", applicationId);
    return sql.map((row, metadata) -> signedLink(row)).all();
  }

  @Override
  public Mono<Application> application(String code) {
    return client.sql("SELECT id, code, enabled + 0 AS enabled FROM biz_system WHERE code = :code")
        .bind("code", code).map((row, metadata) -> application(row)).one();
  }

  @Override
  public Flux<Application> applications() {
    return client.sql("SELECT id, code, enabled + 0 AS enabled FROM biz_system ORDER BY id")
        .map((row, metadata) -> application(row)).all();
  }

  @Override
  public Flux<Permission> permissions(Long applicationId) {
    String query = "SELECT id, system_id, code, name, type, menu_path, parent_id, active + 0 AS active"
        + " FROM sys_permission" + (applicationId == null ? "" : " WHERE system_id = :app") + " ORDER BY id";
    DatabaseClient.GenericExecuteSpec sql = client.sql(query);
    if (applicationId != null) sql = sql.bind("app", applicationId);
    return sql.map((row, metadata) -> new Permission(id(row, "id"), id(row, "system_id"), text(row, "code"),
        text(row, "name"), text(row, "type"), text(row, "menu_path"), row.get("parent_id", Long.class),
        flag(row, "active"))).all();
  }

  @Override
  public Flux<Resource> resources(long applicationId) {
    return client.sql("""
        SELECT id, code, operation_id, method, path, active + 0 AS active
        FROM api_resource WHERE system_id = :app ORDER BY id
        """).bind("app", applicationId).map((row, metadata) -> new Resource(id(row, "id"), text(row, "code"),
            text(row, "operation_id"), text(row, "method"), text(row, "path"), flag(row, "active"))).all();
  }

  @Override
  public Flux<Edge> bindings(Set<Long> resourceIds) {
    return client.sql("""
        SELECT permission_id AS left_id, resource_id AS right_id
        FROM permission_api WHERE resource_id IN (:ids) ORDER BY id
        """).bind("ids", resourceIds).map((row, metadata) -> edge(row)).all();
  }

  @Override
  public Mono<Boolean> departmentExists(long id) {
    return client.sql("SELECT id FROM sys_department WHERE id = :id").bind("id", id)
        .map((row, metadata) -> id(row, "id")).one().hasElement();
  }

  /** 部门按原契约的编码、主键顺序分页，数据库计算是否有直接子部门。 */
  @Override
  public Flux<Department> departments(DepartmentQuery query) {
    return departmentFilter("""
        SELECT d.id, d.code, d.name, d.parent_id,
          EXISTS(SELECT 1 FROM sys_department child WHERE child.parent_id = d.id) AS has_children
        """ + DEPARTMENT_FILTER + " ORDER BY d.code, d.id LIMIT :size OFFSET :offset", query)
        .bind("size", query.pageSize()).bind("offset", query.offset())
        .map((row, metadata) -> new Department(id(row, "id"), text(row, "code"), text(row, "name"),
            row.get("parent_id", Long.class), flag(row, "has_children"))).all();
  }

  @Override
  public Mono<Long> countDepartments(DepartmentQuery query) {
    return departmentFilter("SELECT COUNT(*) AS total " + DEPARTMENT_FILTER, query)
        .map((row, metadata) -> id(row, "total")).one();
  }

  private DatabaseClient.GenericExecuteSpec departmentFilter(String query, DepartmentQuery criteria) {
    DatabaseClient.GenericExecuteSpec sql = client.sql(query);
    Long parent = criteria.parentId();
    sql = parent == null ? sql.bindNull("parent", Long.class) : sql.bind("parent", parent);
    String keyword = criteria.keyword();
    if (keyword == null || keyword.isBlank()) return sql.bindNull("pattern", String.class);
    String escaped = keyword.trim().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
    return sql.bind("pattern", "%" + escaped + "%");
  }

  private static SignedLink signedLink(Row row) {
    return new SignedLink(id(row, "id"), id(row, "left_id"), id(row, "right_id"), text(row, "signature"));
  }

  private static Edge edge(Row row) {
    return new Edge(id(row, "left_id"), id(row, "right_id"));
  }

  private static Application application(Row row) {
    return new Application(id(row, "id"), text(row, "code"), flag(row, "enabled"));
  }

  private static String text(Row row, String name) {
    return row.get(name, String.class);
  }

  private static long id(Row row, String name) {
    return row.get(name, Long.class);
  }

  private static boolean flag(Row row, String name) {
    return id(row, name) != 0;
  }

  private static Instant instant(Row row) {
    LocalDateTime value = row.get("expires_at", LocalDateTime.class);
    return value == null ? null : value.toInstant(ZoneOffset.UTC);
  }
}
