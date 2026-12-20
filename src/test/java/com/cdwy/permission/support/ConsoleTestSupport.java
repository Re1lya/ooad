package com.cdwy.permission.support;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.config.*;
import com.cdwy.permission.infrastructure.integrity.Protection;
import com.cdwy.permission.repository.rbac.*;
import com.cdwy.permission.repository.role.RoleRepository;
import com.cdwy.permission.repository.user.UserAccountRepository;
import com.cdwy.permission.service.auth.AdminBootstrapService;
import com.cdwy.permission.service.auth.ConsoleCatalog;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 控制台管理与 RBAC1/RBAC2 集成测试共享基类：统一 Spring 上下文属性以复用连接池，
 * 提供空库初始化、管理员/普通员工夹具、HTTP 调用、JWT 伪造与错误码断言辅助方法。
 */
@ActiveProfiles("test")
@Transactional
@Import(RequestTransactionBoundary.class)
@SpringBootTest(
    properties = {
      "permission.jwt.secret=first-review-integration-signing-secret-32-bytes",
      "permission.policy.external-max-days=7",
      "permission.policy.temporary-max-days=3",
      "permission.cors.allowed-origins=http://course.example, http://127.0.0.1:5173"
    })
@AutoConfigureMockMvc
public abstract class ConsoleTestSupport {
  protected static final String USERS_SEARCH_URL =
      "/api/users?page={page}&pageSize={pageSize}&keyword={keyword}";

  protected static final String DEMO_COURSES_URL = "/api/demo/courses";
  protected static final String DEPARTMENTS_URL = "/api/departments";
  protected static final String DEPARTMENT_URL = "/api/departments/{departmentId}";
  protected static final String LOGIN_URL = "/api/auth/login";
  protected static final String ME_URL = "/api/me";
  protected static final String MY_MENU_URL = "/api/me/menu";
  protected static final String MY_PASSWORD_URL = "/api/me/password";
  protected static final String MY_PERMISSIONS_URL = "/api/me/permissions";
  protected static final String PERMISSIONS_URL = "/api/permissions";
  protected static final String PERMISSION_RESOURCE_URL =
      "/api/permissions/{permissionId}/resources/{resourceId}";
  protected static final String PERMISSION_URL = "/api/permissions/{permissionId}";
  protected static final String RESOURCES_URL = "/api/resources";
  protected static final String RESOURCE_STATUS_URL = "/api/resources/{resourceId}/status";
  protected static final String RESOURCE_URL = "/api/resources/{resourceId}";
  protected static final String ROLES_URL = "/api/roles";
  protected static final String ROLE_PERMISSION_URL =
      "/api/roles/{roleId}/permissions/{permissionId}";
  protected static final String ROLE_URL = "/api/roles/{roleId}";
  protected static final String SYSTEMS_URL = "/api/systems";
  protected static final String SYSTEM_INFO_URL = "/api/system-info";
  protected static final String SYSTEM_URL = "/api/systems/{systemId}";
  protected static final String USERS_URL = "/api/users";
  protected static final String USERS_STATUS_URL = "/api/users/status";
  protected static final String USER_ROLE_URL = "/api/users/{userId}/roles/{roleId}";
  protected static final String USER_STATUS_URL = "/api/users/{userId}/status";
  protected static final String USER_URL = "/api/users/{userId}";
  protected static final String PASSWORD = "Review-2026!";
  @Autowired
  protected MockMvc mvc;
  @Autowired
  protected JsonMapper json;
  @Autowired
  protected JdbcTemplate db;
  @Autowired
  protected AdminBootstrapService bootstrap;
  @Autowired
  protected UserAccountRepository users;
  @Autowired
  protected ApplicationContext context;
  @Autowired
  @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
  protected RequestMappingHandlerMapping routes;
  protected String admin, employee;
  protected long user, system, role, menu, button, resource;
  @Autowired
  protected org.springframework.core.env.Environment environment;
  /** 与 @SpringBootTest 中 permission.jwt.secret 相同。 */
  protected static final String SIGNING_SECRET = "first-review-integration-signing-secret-32-bytes";
  protected static final String USERS_BY_KEYWORD_URL = "/api/users?keyword={keyword}";
  protected static final String USER_ROLES_URL = "/api/users/{userId}/roles";
  protected static final String MY_PERMISSION_ORIGINS_URL = "/api/me/permission-origins";
  protected static final String PERMISSION_TREE_URL = "/api/permissions/tree?systemId={systemId}";
  protected static final String PERMISSION_RESOURCES_URL = "/api/permissions/{permissionId}/resources";
  protected static final String ROLE_STATUS_URL = "/api/roles/{roleId}/status";
  protected static final String ROLE_PERMISSIONS_URL = "/api/roles/{roleId}/permissions";
  protected static final String ROLE_INHERIT_URL = "/api/roles/{roleId}/inherits/{inheritedId}";
  protected static final String ROLE_EFFECTIVE_URL = "/api/roles/{roleId}/effective-permissions";
  protected static final String SYSTEM_STATUS_URL = "/api/systems/{systemId}/status";
  protected static final String USERS_PAGE_URL = "/api/users?page={page}&pageSize={pageSize}";
  protected static final String USER_ORIGINS_URL = "/api/users/{userId}/permission-origins";
  protected static final long MISSING = 999_999_999L;
  protected static final String ME_PASSWORD_URL = "/api/me/password";
  protected static final String MENU_URL = "/api/me/menu";
  protected static final String USER_PASSWORD_URL = "/api/users/{id}/password";
  protected static final String PERMISSION_STATUS_URL = "/api/permissions/{id}/status";
  protected static final String APP_LOGIN_URL = "/api/apps/{systemCode}/auth/login";
  protected static final String CONSTRAINTS_URL = "/api/constraints";
  protected static final String CONSTRAINT_URL = "/api/constraints/{id}";
  protected static final String CONSTRAINT_STATUS_URL = "/api/constraints/{id}/status";
  protected static final String APP_AUDIT_URL = "/api/apps/{systemCode}/auth/audit-logs";
  protected static final String RESIGN_URL = "/api/integrity/{table}/{id}/resign";
  @Autowired
  protected RoleRepository roles;
  protected static final String ROLE_EFFECTIVE_PERMISSIONS_URL =
      "/api/roles/{roleId}/effective-permissions";
  protected static final String ROLE_HIERARCHY_URL = "/api/role-hierarchy";
  protected static final String USER_PERMISSION_ORIGINS_URL =
      "/api/users/{userId}/permission-origins";
  protected static final String RULES = "/api/constraints";
  protected static final String ALERTS = "/api/integrity";
  protected static final String AUDIT_LOGS_URL = "/api/audit-logs";
  protected static final String MY_MENU_OF_SYSTEM_URL = "/api/me/menu?system={system}";
  protected static final String UNREGISTERED_URL = "/api/test/unregistered";
  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  protected RequestMappingHandlerMapping mappings;
  protected long worker;
  protected String workerToken;
  protected String auditor;
  protected long auditorId;

  /** 每个测试在事务内清空业务表并建立基础夹具：管理员、员工、应用、角色、菜单、按钮与示例接口。 */
  @BeforeEach
  protected void fixture() throws Exception {
    TestDatabase.clear(db);
    bootstrap.initialize("admin", PASSWORD);
    admin = login("admin", PASSWORD);
    user = create(USERS_URL, Map.of("username", "worker", "displayName", "员工", "password", PASSWORD));
    employee = login("worker", PASSWORD);
    worker = user;
    workerToken = employee;
    system = create(SYSTEMS_URL, Map.of("code", "course", "name", "课程管理系统"));
    role = create(ROLES_URL, Map.of("code", "teacher", "name", "教师"));
    menu =
        create(
            PERMISSIONS_URL,
            Map.of(
                "systemId", system,
                "code", "course:menu",
                "name", "课程管理",
                "type", "MENU",
                "menuPath", "/courses"));
    button =
        create(
            PERMISSIONS_URL,
            Map.of(
                "systemId", system,
                "code", "course:list",
                "name", "查看课程",
                "type", "BUTTON",
                "parentId", menu));
    resource =
        create(
            RESOURCES_URL,
            Map.of("systemId", system, "name", "课程列表", "method", "GET", "path", DEMO_COURSES_URL));
  }

  /** 初始化仅含管理员与无授权审计员的控制台权限夹具（供 FR-38 使用）。 */
  protected void setupAuditorFixture() throws Exception {
    TestDatabase.clear(db);
    bootstrap.initialize("admin", PASSWORD);
    admin = login("admin");
    auditorId =
        result(
                call(
                    "POST",
                    USERS_URL,
                    admin,
                    Map.of("username", "auditor", "displayName", "审计员", "password", PASSWORD),
                    201))
            .get("id")
            .asLong();
    auditor = login("auditor");
  }

  /** 初始化含两级部门与两名工号员工的检索夹具（供 FR-03 部门工号分页检索使用）。 */
  protected void setupDepartmentSearchFixture() throws Exception {
    TestDatabase.clear(db);
    bootstrap.initialize("admin", PASSWORD);
    admin = login("admin", PASSWORD);
    long hq = create(DEPARTMENTS_URL, Map.of("name", "总公司", "code", "HQ"));
    long engineering = create(DEPARTMENTS_URL, Map.of("name", "工程管理部", "parentId", hq, "code", "HQ-ENG"));
    create(DEPARTMENTS_URL, Map.of("name", "综合办公室", "parentId", hq, "code", "HQ-OFF"));
    long rd = create(DEPARTMENTS_URL, Map.of("name", "道路工程分公司", "code", "RD"));
    long roadOffice = create(DEPARTMENTS_URL, Map.of("name", "综合办公室", "parentId", rd, "code", "RD-OFF"));
    create(
        USERS_URL,
        Map.of("username", "SG000001", "displayName", "林思远", "password", PASSWORD, "departmentId", engineering));
    create(
        USERS_URL,
        Map.of("username", "SG000191", "displayName", "周雨桐", "password", PASSWORD, "departmentId", roadOffice));
  }

  protected JsonNode result(MvcResult result) {
    return json.readTree(
        new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8));
  }
  protected MockHttpServletRequestBuilder send(String method, String path, String token, Object body) {
    MockHttpServletRequestBuilder b =
        request(org.springframework.http.HttpMethod.valueOf(method), path)
            .contentType(MediaType.APPLICATION_JSON);
    if (token != null) b.header("Authorization", "Bearer " + token);
    if (body != null) b.content(json.writeValueAsString(body));
    return b;
  }
  protected MvcResult call(String method, String path, String token, Object body, int status)
      throws Exception {
    return mvc.perform(send(method, path, token, body)).andExpect(status().is(status)).andReturn();
  }
  protected long create(String path, Object input) throws Exception {
    return result(call("POST", path, admin, input, 201)).get("id").asLong();
  }
  protected String login(String name, String password) throws Exception {
    return result(
            call(
                "POST",
                LOGIN_URL,
                null,
                Map.of("username", name, "password", password),
                200))
        .get("accessToken")
        .asString();
  }
  protected void grant() throws Exception {
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
  }
  protected void demo(int expected) throws Exception {
    call("GET", DEMO_COURSES_URL, employee, null, expected);
  }
  /** 用测试配置的签名密钥构造令牌；为 null 的字段不写入。 */
  protected String forge(Object subject, Long version, List<String> audience, Instant issuedAt, Instant expiration) {
    io.jsonwebtoken.JwtBuilder builder = io.jsonwebtoken.Jwts.builder();
    if (subject != null) builder.subject(subject.toString());
    if (audience != null) builder.audience().add(audience).and();
    if (issuedAt != null) builder.issuedAt(Date.from(issuedAt));
    if (expiration != null) builder.expiration(Date.from(expiration));
    if (version != null) builder.claim("cv", version);
    return builder
        .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(SIGNING_SECRET.getBytes(StandardCharsets.UTF_8)))
        .compact();
  }
  /** 本类按默认配置运行，没有设置 app.backend-strategy；DDD 子类改成 ddd。 */
  protected String strategy() {
    return "structured";
  }
  /** 完整授权链：按钮绑定示例接口、角色获得按钮、用户获得角色。 */
  protected void grantDemo() throws Exception {
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
  }
  protected long role(String code) throws Exception {
    return create(ROLES_URL, Map.of("code", code, "name", code));
  }

  protected long role(String code, String name) throws Exception {
    return create(ROLES_URL, Map.of("code", code, "name", name));
  }
  protected void edge(long senior, long inherited, int status) throws Exception {
    call("PUT", url(ROLE_INHERIT_URL, senior, inherited), admin, null, status);
  }
  protected void loginStatus(String username, String password, int status) throws Exception {
    call("POST", LOGIN_URL, null, Map.of("username", username, "password", password), status);
  }
  /** 本人改密；失败时返回业务错误码，成功返回 null。 */
  protected String changePassword(String token, String current, String next, int status) throws Exception {
    MvcResult r =
        call("PUT", MY_PASSWORD_URL, token, Map.of("currentPassword", current, "newPassword", next), status);
    return status >= 400 ? result(r).get("code").asString() : null;
  }
  protected void createUser(String username, String displayName, int status) throws Exception {
    call("POST", USERS_URL, admin, Map.of("username", username, "displayName", displayName, "password", PASSWORD), status);
  }
  protected void createMenu(String code, String name, String path, int status) throws Exception {
    call(
        "POST",
        PERMISSIONS_URL,
        admin,
        Map.of("systemId", system, "code", code, "name", name, "type", "MENU", "menuPath", path),
        status);
  }
  protected long createResource(String name, String method, String path, String code, String operationId, int status)
      throws Exception {
    Map<String, Object> body = new HashMap<>(Map.of("systemId", system, "name", name, "method", method, "path", path));
    if (code != null) body.put("code", code);
    if (operationId != null) body.put("operationId", operationId);
    MvcResult r = call("POST", RESOURCES_URL, admin, body, status);
    return status == 201 ? result(r).get("id").asLong() : 0;
  }
  protected JsonNode find(JsonNode list, long id) {
    for (JsonNode node : list) if (node.get("id").asLong() == id) return node;
    return null;
  }
  protected Set<String> codes(MvcResult r) {
    Set<String> codes = new HashSet<>();
    result(r).forEach(p -> codes.add(p.get("code").asString()));
    return codes;
  }
  protected List<Long> ids(JsonNode array) {
    List<Long> ids = new ArrayList<>();
    array.forEach(n -> ids.add(n.asLong()));
    return ids;
  }
  /** 登记一条“id 不存在”的检查，失败信息带上接口和参数，便于一次看到全部不符合项。 */
  protected void missing(
      List<Executable> checks, HttpMethod method, String url, Object body, String code, Object... ids) {
    checks.add(() -> expectError(method, url, admin, body, 404, code, ids));
  }
  protected long id(String sql) {
    return db.queryForObject(sql, Long.class);
  }
  protected Map<String, Object> user(String username) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("username", username);
    body.put("displayName", username);
    body.put("password", PASSWORD);
    body.put("personType", "EMPLOYEE");
    return body;
  }
  /** 职责约束请求体；上限和成员都可以不合法。 */
  protected Map<String, Object> constraint(String kind, String scope, Integer maximum, List<?> members) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("kind", kind);
    body.put("scope", scope);
    body.put("maximum", maximum);
    body.put("members", members);
    return body;
  }
  protected Map<String, Object> menuBody(String code, String path, Long parentId) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("systemId", system);
    body.put("code", code);
    body.put("name", code);
    body.put("type", "MENU");
    body.put("menuPath", path);
    if (parentId != null) body.put("parentId", parentId);
    return body;
  }
  protected Map<String, Object> buttonBody(String code, Long parentId) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("systemId", system);
    body.put("code", code);
    body.put("name", code);
    body.put("type", "BUTTON");
    if (parentId != null) body.put("parentId", parentId);
    return body;
  }
  protected MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder builder) {
    return builder.contentType(MediaType.APPLICATION_JSON).header("Authorization", "Bearer " + admin);
  }
  protected MockHttpServletRequestBuilder send(
      HttpMethod method, String url, String token, Object body, Object... vars) {
    MockHttpServletRequestBuilder builder =
        request(method, url, vars).contentType(MediaType.APPLICATION_JSON);
    if (token != null) builder.header("Authorization", "Bearer " + token);
    if (body != null) builder.content(json.writeValueAsString(body));
    return builder;
  }
  protected JsonNode call(
      HttpMethod method, String url, String token, Object body, int status, Object... vars)
      throws Exception {
    MockHttpServletResponse response = mvc.perform(send(method, url, token, body, vars)).andReturn().getResponse();
    String text = response.getContentAsString(StandardCharsets.UTF_8);
    assertEquals(status, response.getStatus(), () -> method + " " + url + " " + List.of(vars) + "：" + text);
    return text.isEmpty() ? null : json.readTree(text);
  }
  protected void expectError(
      HttpMethod method, String url, String token, Object body, int status, String code, Object... vars)
      throws Exception {
    JsonNode error = call(method, url, token, body, status, vars);
    assertEquals(code, error.get("code").asString(), () -> method + " " + url + " " + List.of(vars));
  }
  protected void assertBadRequest(MockHttpServletRequestBuilder builder) throws Exception {
    expectErrorResponse(mvc.perform(builder).andReturn().getResponse(), 400, "BAD_REQUEST");
  }
  protected void expectErrorResponse(MockHttpServletResponse response, int status, String code)
      throws Exception {
    String text = response.getContentAsString(StandardCharsets.UTF_8);
    assertEquals(status, response.getStatus(), text);
    assertEquals(code, json.readTree(text).get("code").asString(), text);
  }
  protected String login(String username) throws Exception {
    return call(HttpMethod.POST, LOGIN_URL, null, Map.of("username", username, "password", PASSWORD), 200)
        .get("accessToken")
        .asString();
  }
  /**
   * 两个线程同时写入方向相反的继承边。并发请求运行在各自的连接上，只能看到已提交的数据，所以这个测试不在回滚事务里运行，
   * 结束后自行清空提交的数据。
   */
  protected void opposingEdgesRace() throws Exception {
    long other = role("other");
    java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(2);
    try (java.util.concurrent.ExecutorService executor =
        java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
      java.util.concurrent.Future<Integer> forward =
          executor.submit(
              () -> {
                barrier.await();
                return mvc.perform(
                        send("PUT", url(ROLE_INHERIT_URL, role, other), admin, null))
                    .andReturn()
                    .getResponse()
                    .getStatus();
              });
      java.util.concurrent.Future<Integer> reverse =
          executor.submit(
              () -> {
                barrier.await();
                return mvc.perform(
                        send("PUT", url(ROLE_INHERIT_URL, other, role), admin, null))
                    .andReturn()
                    .getResponse()
                    .getStatus();
              });
      List<Integer> statuses =
          new ArrayList<>(
              List.of(
                  forward.get(10, java.util.concurrent.TimeUnit.SECONDS),
                  reverse.get(10, java.util.concurrent.TimeUnit.SECONDS)));
      statuses.sort(Integer::compareTo);
      assertEquals(List.of(204, 400), statuses);
      assertEquals(1, result(call("GET", ROLE_HIERARCHY_URL, admin, null, 200)).size());
    }
  }
  /** 调用继承端点；第一个角色获得第二个角色的权限。 */
  protected void edge(long senior, long inherited, String method, int status) throws Exception {
    call(method, url(ROLE_INHERIT_URL, senior, inherited), admin, null, status);
  }
  protected long rule(String kind, String scope, long... ids) throws Exception {
    return create(RULES, Map.of("kind", kind, "scope", scope, "members", ids, "maximum", 1));
  }
  protected void grant(String path, String failure) throws Exception {
    MvcResult response = call("PUT", path, admin, null, failure == null ? 204 : 409);
    if (failure != null) assertTrue(result(response).toString().contains(failure));
  }
  /** 新建规则的请求体；上限可以不填。 */
  protected Map<String, Object> ruleBody(String kind, String scope, Integer maximum, long... ids) {
    Map<String, Object> body = new HashMap<>();
    body.put("kind", kind);
    body.put("scope", scope);
    body.put("maximum", maximum);
    body.put("members", ids);
    return body;
  }
  /** 某用户当前的直接角色数。 */
  protected int roleCount(long id) throws Exception {
    return result(call("GET", USERS_URL + "/" + id + "/roles", admin, null, 200)).size();
  }
  protected long count(String sql) {
    return db.queryForObject(sql, Long.class);
  }
}
