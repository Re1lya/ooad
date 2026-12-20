package com.cdwy.permission.support;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.service.auth.AdminBootstrapService;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 接入应用统一身份鉴权（FR-27~FR-37、FR-39、FR-51）测试基类：
 * 构造课程管理系统、两级部门与角色继承夹具，并复用统一 Spring 测试上下文。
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
@ExtendWith(OutputCaptureExtension.class)
public abstract class IdentityTestSupport {
  protected static final String PASSWORD = "Review-2026!";
  protected static final String CPM = "course-project-management";
  protected static final String BASE = "/api/apps/" + CPM;
  protected static final String APP_API_PERMISSIONS_URL = "/api/apps/{systemCode}/auth/api-permissions";
  protected static final String APP_AUDIT_LOGS_URL = "/api/apps/{systemCode}/auth/audit-logs";
  protected static final String APP_LOGIN_URL = "/api/apps/{systemCode}/auth/login";
  protected static final String APP_ME_URL = "/api/apps/{systemCode}/auth/me";
  protected static final String AUDIT_LOGS_OF_SYSTEM_URL = "/api/audit-logs?system={system}";
  protected static final String AUDIT_LOGS_URL = "/api/audit-logs";
  protected static final String CPM_API_PERMISSIONS_URL = BASE + "/auth/api-permissions";
  protected static final String CPM_API_PERMISSION_URL = BASE + "/auth/api-permissions/{operationId}";
  protected static final String CPM_AUDIT_LOGS_BY_TARGET_URL =
      BASE + "/auth/audit-logs?target={target}";
  protected static final String CPM_AUDIT_LOGS_PAGE_URL =
      BASE + "/auth/audit-logs?page={page}&pageSize={pageSize}";
  protected static final String CPM_AUDIT_LOGS_URL = BASE + "/auth/audit-logs";
  protected static final String CPM_DEPARTMENTS_PAGE_URL = BASE + "/auth/departments?page={page}";
  protected static final String CPM_DEPARTMENTS_SEARCH_URL =
      BASE + "/auth/departments?keyword={keyword}";
  protected static final String CPM_DEPARTMENTS_SIZE_URL =
      BASE + "/auth/departments?pageSize={pageSize}";
  protected static final String CPM_DEPARTMENTS_URL = BASE + "/auth/departments";
  protected static final String CPM_DEPARTMENT_USERS_SEARCH_URL =
      BASE + "/auth/departments/{departmentId}/users?keyword={keyword}";
  protected static final String CPM_DEPARTMENT_USERS_URL =
      BASE + "/auth/departments/{departmentId}/users";
  protected static final String CPM_LEGACY_IDENTITY_USER_URL = BASE + "/identity/users/SG000191";
  protected static final String CPM_LOGIN_URL = BASE + "/auth/login";
  protected static final String CPM_LOGOUT_URL = BASE + "/auth/logout";
  protected static final String CPM_ME_URL = BASE + "/auth/me";
  protected static final String CPM_PERMISSION_URL = BASE + "/auth/permissions/{permission}";
  protected static final String CPM_SUBDEPARTMENTS_PAGE_URL =
      BASE + "/auth/departments?parentId={parentId}&page={page}&pageSize={pageSize}";
  protected static final String CPM_SUBDEPARTMENTS_SEARCH_URL =
      BASE + "/auth/departments?parentId={parentId}&keyword={keyword}";
  protected static final String CPM_SUBDEPARTMENTS_URL =
      BASE + "/auth/departments?parentId={parentId}";
  protected static final String CPM_USER_URL = BASE + "/auth/users/{userId}";
  protected static final String DEPARTMENTS_URL = "/api/departments";
  protected static final String DEPARTMENT_URL = "/api/departments/{departmentId}";
  protected static final String LOGIN_URL = "/api/auth/login";
  protected static final String ME_URL = "/api/me";
  protected static final String PERMISSIONS_URL = "/api/permissions";
  protected static final String PERMISSION_RESOURCE_URL =
      "/api/permissions/{permissionId}/resources/{resourceId}";
  protected static final String RESOURCES_URL = "/api/resources";
  protected static final String RESOURCE_STATUS_URL = "/api/resources/{resourceId}/status";
  protected static final String ROLES_URL = "/api/roles";
  protected static final String ROLE_INHERIT_URL = "/api/roles/{roleId}/inherits/{inheritedId}";
  protected static final String ROLE_PERMISSION_URL =
      "/api/roles/{roleId}/permissions/{permissionId}";
  protected static final String ROLE_STATUS_URL = "/api/roles/{roleId}/status";
  protected static final String SYSTEMS_URL = "/api/systems";
  protected static final String SYSTEM_STATUS_URL = "/api/systems/{systemId}/status";
  protected static final String USERS_BY_KEYWORD_URL = "/api/users?keyword={keyword}";
  protected static final String USERS_PAGE_URL = "/api/users?page={page}&pageSize={pageSize}";
  protected static final String USERS_SEARCH_URL =
      "/api/users?page={page}&pageSize={pageSize}&keyword={keyword}";
  protected static final String USERS_URL = "/api/users";
  protected static final String USER_ROLE_URL = "/api/users/{userId}/roles/{roleId}";
  protected static final String USER_STATUS_URL = "/api/users/{userId}/status";
  protected static final String USER_URL = "/api/users/{userId}";
  protected static final String CPM_ROOTS_PAGED_URL = BASE + "/auth/departments?page={page}&pageSize={pageSize}";
  protected static final String CPM_DEPARTMENT_USERS_PAGED_URL =
      BASE + "/auth/departments/{departmentId}/users?page={page}&pageSize={pageSize}";
  protected static final String USER_PASSWORD_URL = "/api/users/{userId}/password";
  @Autowired
  protected MockMvc mvc;
  @Autowired
  protected JsonMapper json;
  @Autowired
  protected JdbcTemplate db;
  @Autowired
  protected AdminBootstrapService bootstrap;
  protected String admin, teacher, outsider;
  protected long lin, cpm, other, teacherRole, adminRole, menu, button, addTeacher, otherMenu, hq, rd;

  @BeforeEach
  protected void fixture() throws Exception {
    TestDatabase.clear(db);
    bootstrap.initialize("admin", PASSWORD);
    admin = login("admin", PASSWORD);
    hq = create(DEPARTMENTS_URL, Map.of("name", "总公司", "code", "HQ"));
    long engineering = create(DEPARTMENTS_URL, Map.of("name", "工程管理部", "parentId", hq, "code", "HQ-ENG"));
    create(DEPARTMENTS_URL, Map.of("name", "综合办公室", "parentId", hq, "code", "HQ-OFF"));
    rd = create(DEPARTMENTS_URL, Map.of("name", "道路工程分公司", "code", "RD"));
    long roadOffice = create(DEPARTMENTS_URL, Map.of("name", "综合办公室", "parentId", rd, "code", "RD-OFF"));
    lin =
        create(
            USERS_URL,
            Map.of(
                "username", "SG000001", "displayName", "林思远", "password", PASSWORD,
                "departmentId", engineering));
    create(
        USERS_URL,
        Map.of(
            "username", "SG000191", "displayName", "周雨桐", "password", PASSWORD, "departmentId",
            roadOffice));
    cpm = create(SYSTEMS_URL, Map.of("code", CPM, "name", "课程项目管理"));
    other = create(SYSTEMS_URL, Map.of("code", "oa", "name", "办公系统"));
    teacherRole = create(ROLES_URL, Map.of("code", "teacher", "name", "教师"));
    adminRole = create(ROLES_URL, Map.of("code", "course-admin", "name", "课程管理员"));
    menu = permission("MCO", "课程管理", "MENU", null);
    button = permission("MCOR", "审核课程", "BUTTON", menu);
    addTeacher = permission("MTEC", "添加教师", "BUTTON", menu);
    otherMenu =
        create(
            PERMISSIONS_URL,
            Map.of("systemId", other, "code", "OA-HOME", "name", "办公首页", "type", "MENU"));
    long viewApi = resource("管理员课程列表", "GET", "/admin/courses", "CV", "listAdminCourses");
    long reviewApi = resource("审核课程", "POST", "/courses/{courseId}/review", "CR", "reviewCourse");
    bind(menu, viewApi);
    bind(button, reviewApi);
    bind(addTeacher, resource("部门列表", "GET", "/auth/departments", null, "listIdentityDepartments"));
    bind(
        addTeacher,
        resource(
            "部门用户",
            "GET",
            "/auth/departments/{departmentId}/users",
            null,
            "listIdentityDepartmentUsers"));
    bind(addTeacher, resource("查询统一身份用户", "GET", "/auth/users/{userId}", "UL", "lookupIdentityUser"));
    call("PUT", url(ROLE_PERMISSION_URL, teacherRole, menu), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, teacherRole, otherMenu), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, adminRole, button), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, adminRole, addTeacher), admin, null, 204);
    call("PUT", url(ROLE_INHERIT_URL, adminRole, teacherRole), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, lin, adminRole), admin, null, 204);
    teacher = appLogin("SG000001", List.of(CPM));
    outsider = appLogin("SG000191", List.of(CPM));
  }
  protected Map<String, Object> auditEntry(String requestId, String target) {
    return Map.of(
        "requestId", requestId, "type", "ROSTER_CHANGED", "objectType", "class", "objectId", "cpm-class-9",
        "target", target, "before", Map.of("imported", 0), "after", Map.of("imported", 1));
  }
  /** 用课程管理员的令牌按条件查询本应用审计，返回响应；参数按 名称, 值 成对给出。 */
  protected MvcResult auditQuery(int status, String... pairs) throws Exception {
    MockHttpServletRequestBuilder request = get(CPM_AUDIT_LOGS_URL).header("Authorization", "Bearer " + teacher);
    for (int i = 0; i < pairs.length; i += 2) request.param(pairs[i], pairs[i + 1]);
    return mvc.perform(request).andExpect(status().is(status)).andReturn();
  }
  protected long auditTotal(String... pairs) throws Exception {
    return result(auditQuery(200, pairs)).get("total").asLong();
  }
  /** 结构化模式的服务层日志标签。 */
  protected String layer() {
    return "Service";
  }
  protected long permission(String code, String name, String type, Long parent) throws Exception {
    Map<String, Object> body = new HashMap<>();
    body.put("systemId", cpm);
    body.put("code", code);
    body.put("name", name);
    body.put("type", type);
    if (parent != null) body.put("parentId", parent);
    return create(PERMISSIONS_URL, body);
  }
  protected long resource(String name, String method, String path, String code, String operationId)
      throws Exception {
    Map<String, Object> body = new HashMap<>();
    body.put("systemId", cpm);
    body.put("name", name);
    body.put("method", method);
    body.put("path", path);
    body.put("operationId", operationId);
    if (code != null) body.put("code", code);
    return create(RESOURCES_URL, body);
  }
  protected void bind(long permission, long resource) throws Exception {
    call("PUT", url(PERMISSION_RESOURCE_URL, permission, resource), admin, null, 204);
  }
  protected long resourceId(String code) throws Exception {
    for (JsonNode resource : result(call("GET", RESOURCES_URL, admin, null, 200)))
      if (code.equals(resource.get("code").asString(null))) return resource.get("id").asLong();
    throw new AssertionError("没有权限码为 " + code + " 的资源");
  }
  protected boolean allowed(String path, String token) throws Exception {
    return result(call("GET", path, token, null, 200)).get("allowed").asBoolean();
  }
  protected Set<String> fields(JsonNode node) {
    Set<String> names = new TreeSet<>();
    node.propertyNames().forEach(names::add);
    return names;
  }
  protected List<String> codes(JsonNode page) {
    List<String> values = new ArrayList<>();
    page.get("items").forEach(item -> values.add(item.get("code").asString()));
    return values;
  }
  protected Set<String> texts(JsonNode array) {
    Set<String> values = new TreeSet<>();
    array.forEach(v -> values.add(v.asString()));
    return values;
  }
  /** 全部后端权限码：每个码只出现一次。 */
  protected Set<String> authorityCodes(String token) throws Exception {
    JsonNode codes = result(call("GET", CPM_API_PERMISSIONS_URL, token, null, 200)).get("operationIds");
    Set<String> distinct = texts(codes);
    assertEquals(codes.size(), distinct.size(), "权限码不重复");
    return distinct;
  }
  protected JsonNode result(MvcResult result) {
    byte[] body = result.getResponse().getContentAsByteArray();
    return body.length == 0
        ? json.createObjectNode()
        : json.readTree(new String(body, StandardCharsets.UTF_8));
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
  /** 控制台登录（令牌目标系统为 rbac）。 */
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
  /** 接入应用登录（令牌目标系统为 systems）。 */
  protected String appLogin(String name, List<String> systems) throws Exception {
    return appLogin(name, systems, PASSWORD);
  }
  /** 用指定密码在课程系统登录，返回令牌。 */
  protected String appLogin(String name, List<String> systems, String password) throws Exception {
    return result(
            call(
                "POST",
                CPM_LOGIN_URL,
                null,
                Map.of("username", name, "password", password, "systems", systems),
                200))
        .get("accessToken")
        .asString();
  }
  /** 课程系统登录请求体（测试数据的默认密码）。 */
  protected Map<String, Object> appLoginBody(String name, List<String> systems) {
    return Map.of("username", name, "password", PASSWORD, "systems", systems);
  }

  protected static final String SIGNING_SECRET = "first-review-integration-signing-secret-32-bytes";
  protected static final String COURSE_ORIGIN = "http://course.example";

  protected MockHttpServletRequestBuilder send(
      org.springframework.http.HttpMethod method, String path, String token, Object body, Object... vars)
      throws Exception {
    MockHttpServletRequestBuilder builder =
        request(method, path, vars).contentType(MediaType.APPLICATION_JSON);
    if (token != null) builder.header("Authorization", "Bearer " + token);
    if (body != null) builder.content(json.writeValueAsString(body));
    return builder;
  }

  protected JsonNode call(
      org.springframework.http.HttpMethod method,
      String path,
      String token,
      Object body,
      int status,
      Object... vars)
      throws Exception {
    org.springframework.mock.web.MockHttpServletResponse response =
        mvc.perform(send(method, path, token, body, vars)).andReturn().getResponse();
    String text = response.getContentAsString(StandardCharsets.UTF_8);
    assertEquals(status, response.getStatus(), () -> method + " " + path + "：" + text);
    return text.isEmpty() ? null : json.readTree(text);
  }

  protected void expectError(
      org.springframework.http.HttpMethod method,
      String path,
      String token,
      Object body,
      int status,
      String code,
      Object... vars)
      throws Exception {
    JsonNode error = call(method, path, token, body, status, vars);
    assertEquals(code, error.get("code").asString(), () -> method + " " + path);
  }

  protected JsonNode body(MvcResult output) {
    return result(output);
  }

  protected String forge(long subject, List<String> audiences, long version, String secret) {
    java.time.Instant now = java.time.Instant.now();
    return io.jsonwebtoken.Jwts.builder()
        .subject(Long.toString(subject))
        .audience()
        .add(audiences)
        .and()
        .claim("cv", version)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plusSeconds(300)))
        .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
        .compact();
  }

}
