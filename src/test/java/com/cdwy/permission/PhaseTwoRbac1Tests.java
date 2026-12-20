package com.cdwy.permission;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.infrastructure.integrity.Protection;
import com.cdwy.permission.config.*;
import com.cdwy.permission.repository.rbac.*;
import com.cdwy.permission.repository.user.UserAccountRepository;
import com.cdwy.permission.service.auth.AdminBootstrapService;
import com.cdwy.permission.support.RequestTransactionBoundary;
import com.cdwy.permission.support.TestDatabase;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** HTTP 级业务验收：相同 Token 下的授权变化、实际资源映射与无会话登录。 */
@ActiveProfiles("test")
@Transactional
@Import(RequestTransactionBoundary.class)
@SpringBootTest(
    properties = {
      "permission.jwt.secret=first-review-integration-signing-secret-32-bytes",
      "permission.policy.external-max-days=7",
      "permission.policy.temporary-max-days=3"
    })
@AutoConfigureMockMvc
class PhaseTwoRbac1Tests {
  private static final String DEMO_COURSES_URL = "/api/demo/courses";
  private static final String LOGIN_URL = "/api/auth/login";
  private static final String MY_PERMISSIONS_URL = "/api/me/permissions";
  private static final String MY_PERMISSION_ORIGINS_URL = "/api/me/permission-origins";
  private static final String PERMISSIONS_URL = "/api/permissions";
  private static final String PERMISSION_RESOURCE_URL =
      "/api/permissions/{permissionId}/resources/{resourceId}";
  private static final String RESOURCES_URL = "/api/resources";
  private static final String ROLES_URL = "/api/roles";
  private static final String ROLE_EFFECTIVE_PERMISSIONS_URL =
      "/api/roles/{roleId}/effective-permissions";
  private static final String ROLE_HIERARCHY_URL = "/api/role-hierarchy";
  private static final String ROLE_INHERIT_URL = "/api/roles/{roleId}/inherits/{inheritedId}";
  private static final String ROLE_PERMISSION_URL =
      "/api/roles/{roleId}/permissions/{permissionId}";
  private static final String ROLE_STATUS_URL = "/api/roles/{roleId}/status";
  private static final String ROLE_URL = "/api/roles/{roleId}";
  private static final String SYSTEMS_URL = "/api/systems";
  private static final String USERS_URL = "/api/users";
  private static final String USER_PERMISSION_ORIGINS_URL =
      "/api/users/{userId}/permission-origins";
  private static final String USER_ROLE_URL = "/api/users/{userId}/roles/{roleId}";

  static final String PASSWORD = "Review-2026!";
  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;
  @Autowired JdbcTemplate db;
  @Autowired AdminBootstrapService bootstrap;
  @Autowired UserAccountRepository users;
  @Autowired ApplicationContext context;
  @Autowired @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping routes;
  String admin, employee;
  long user, system, role, menu, button, resource;

  @BeforeEach
  void fixture() throws Exception {
    TestDatabase.clear(db);
    bootstrap.initialize("admin", PASSWORD);
    admin = login("admin", PASSWORD);
    user =
        create(
            USERS_URL, Map.of("username", "worker", "displayName", "员工", "password", PASSWORD));
    employee = login("worker", PASSWORD);
    system = create(SYSTEMS_URL, Map.of("code", "course", "name", "课程管理系统"));
    role = create(ROLES_URL, Map.of("code", "teacher", "name", "教师"));
    menu =
        create(
            PERMISSIONS_URL,
            Map.of(
                "systemId",
                system,
                "code",
                "course:menu",
                "name",
                "课程管理",
                "type",
                "MENU",
                "menuPath",
                "/courses"));
    button =
        create(
            PERMISSIONS_URL,
            Map.of(
                "systemId",
                system,
                "code",
                "course:list",
                "name",
                "查看课程",
                "type",
                "BUTTON",
                "parentId",
                menu));
    resource =
        create(
            RESOURCES_URL,
            Map.of(
                "systemId", system, "name", "课程列表", "method", "GET", "path", "/api/demo/courses"));
  }

  JsonNode result(MvcResult result) {
    return json.readTree(
        new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8));
  }

  MockHttpServletRequestBuilder send(String method, String path, String token, Object body) {
    MockHttpServletRequestBuilder b =
        request(org.springframework.http.HttpMethod.valueOf(method), path)
            .contentType(MediaType.APPLICATION_JSON);
    if (token != null) b.header("Authorization", "Bearer " + token);
    if (body != null) b.content(json.writeValueAsString(body));
    return b;
  }

  MvcResult call(String method, String path, String token, Object body, int status)
      throws Exception {
    return mvc.perform(send(method, path, token, body)).andExpect(status().is(status)).andReturn();
  }

  long create(String path, Object input) throws Exception {
    return result(call("POST", path, admin, input, 201)).get("id").asLong();
  }

  String login(String name, String password) throws Exception {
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

  /** FR-17：继承关系支持多级传递，并在相同令牌的下一次请求生效。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-17 多级继承与撤回在同一Token下生效")
  void FR17_transitiveInheritanceAndRevocation() throws Exception {
    long manager = role("manager"), lead = role("lead");
    call("PUT", url(USER_ROLE_URL, user, lead), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    call("GET", DEMO_COURSES_URL, employee, null, 403);
    edge(manager, role, "PUT", 204);
    edge(lead, manager, "PUT", 204);
    call("GET", DEMO_COURSES_URL, employee, null, 200);
    JsonNode origins = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200));
    assertEquals(1, origins.size());
    assertEquals(button, origins.get(0).get("permission").get("id").asLong());
    JsonNode source = origins.get(0).get("sources").get(0);
    assertTrue(source.get("inherited").asBoolean());
    assertEquals(
        List.of(lead, manager, role),
        json.readValue(
            source.get("path").toString(),
            json.getTypeFactory().constructCollectionType(List.class, Long.class)));
    edge(manager, role, "DELETE", 204);
    call("GET", DEMO_COURSES_URL, employee, null, 403);
  }

  /** FR-18：拒绝自继承和多级闭环，失败不污染原关系。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-18 自继承、环路、重复边及缺失对象")
  void FR18_rejectCyclesAndKeepIdempotency() throws Exception {
    long second = role("second"), third = role("third");
    edge(role, role, "PUT", 400);
    edge(role, second, "PUT", 204);
    edge(role, second, "PUT", 204);
    edge(second, third, "PUT", 204);
    edge(third, role, "PUT", 400);
    edge(second, role, "PUT", 400);
    assertEquals(2, result(call("GET", ROLE_HIERARCHY_URL, admin, null, 200)).size());
    edge(role, 999999, "PUT", 404);
    edge(999999, role, "PUT", 404);
    edge(role, second, "DELETE", 204);
    edge(role, second, "DELETE", 204);
    call("DELETE", url(ROLE_URL, third), admin, null, 409);
    edge(second, third, "DELETE", 204);
    call("DELETE", url(ROLE_URL, third), admin, null, 204);
  }

  /** FR-19：多路径权限去重，停用阻断继承但保留其他来源。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-19 菱形继承去重、停用隔离和直接授权")
  void FR19_diamondAndDisabledBranches() throws Exception {
    long left = role("left"), right = role("right"), top = role("top");
    edge(top, left, "PUT", 204);
    edge(top, right, "PUT", 204);
    edge(left, role, "PUT", 204);
    edge(right, role, "PUT", 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, top), admin, null, 204);
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("PUT", url(ROLE_STATUS_URL, left), admin, Map.of("enabled", false), 200);
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("PUT", url(ROLE_STATUS_URL, right), admin, Map.of("enabled", false), 200);
    assertEquals(0, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    JsonNode sources = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200));
    assertEquals(1, sources.size());
    assertFalse(sources.get(0).get("sources").get(0).get("inherited").asBoolean());
    call("PUT", url(ROLE_STATUS_URL, role), admin, Map.of("enabled", false), 200);
    assertEquals(0, result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200)).size());
  }

  /** FR-20：普通用户仅能读取自身来源，不能修改继承或查看他人。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-20 普通用户不能维护或预览管理员角色")
  void FR20_authorizationBoundaryAndPreview() throws Exception {
    long manager = role("manager");
    edge(manager, role, "PUT", 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    assertEquals(
        1,
        result(call("GET", url(ROLE_EFFECTIVE_PERMISSIONS_URL, manager), admin, null, 200))
            .size());
    call("GET", ROLE_HIERARCHY_URL, employee, null, 403);
    call("PUT", url(ROLE_INHERIT_URL, role, manager), employee, null, 403);
    call("DELETE", url(ROLE_INHERIT_URL, manager, role), employee, null, 403);
    call("GET", url(USER_PERMISSION_ORIGINS_URL, user), employee, null, 403);
    call("GET", url(ROLE_EFFECTIVE_PERMISSIONS_URL, manager), employee, null, 403);
    call("GET", MY_PERMISSION_ORIGINS_URL, null, null, 401);
    call("GET", url(USER_PERMISSION_ORIGINS_URL, 999999), admin, null, 404);
  }

  /** FR-19：撤回一条来源不能删除另一条仍有效的授权。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-19 多来源去重且撤回直接授权后继承授权仍有效")
  void FR19_independentSourcesSurviveDirectRevocation() throws Exception {
    long manager = role("manager");
    edge(manager, role, "PUT", 204);
    call("PUT", url(USER_ROLE_URL, user, manager), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    JsonNode before = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200));
    assertEquals(1, before.size());
    assertEquals(2, before.get(0).get("sources").size());
    call("DELETE", url(USER_ROLE_URL, user, role), admin, null, 204);
    JsonNode after = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200));
    assertEquals(1, after.size());
    assertEquals(1, after.get(0).get("sources").size());
    assertTrue(after.get(0).get("sources").get(0).get("inherited").asBoolean());
  }

  /** FR-18：停用不能掩盖潜在环路；关系两端停用时拒绝新增。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-18 停用节点仍参与防环检查")
  void FR18_disabledIntermediateStillParticipatesInCycleCheck() throws Exception {
    long middle = role("middle"), bottom = role("bottom");
    edge(role, middle, "PUT", 204);
    edge(middle, bottom, "PUT", 204);
    call("PUT", url(ROLE_STATUS_URL, middle), admin, Map.of("enabled", false), 200);
    edge(bottom, role, "PUT", 400);
    edge(bottom, middle, "PUT", 400);
    assertEquals(2, result(call("GET", ROLE_HIERARCHY_URL, admin, null, 200)).size());
  }

  /** FR-18：并发反向加边最多成功一次，由 MySQL 行锁串行化继承图写入。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-18 并发反向继承不会形成环路")
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void FR18_concurrentOppositeEdgesCannotFormCycle() throws Exception {
    try {
      opposingEdgesRace();
    } finally {
      TestDatabase.clear(db);
    }
  }

  /**
   * 两个线程同时写入方向相反的继承边。并发请求运行在各自的连接上，只能看到已提交的数据，所以这个测试不在回滚事务里运行，
   * 结束后自行清空提交的数据。
   */
  private void opposingEdgesRace() throws Exception {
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

  /** 创建独立测试角色。 */
  long role(String code) throws Exception {
    return create(ROLES_URL, Map.of("code", code, "name", code));
  }

  /** 调用继承端点；第一个角色获得第二个角色的权限。 */
  void edge(long senior, long inherited, String method, int status) throws Exception {
    call(method, url(ROLE_INHERIT_URL, senior, inherited), admin, null, status);
  }

  private static final String RULES = "/api/constraints";
  private static final String ALERTS = "/api/integrity";

  long rule(String kind, String scope, long... ids) throws Exception {
    return create(RULES, Map.of("kind", kind, "scope", scope, "members", ids, "maximum", 1));
  }

  void grant(String path, String failure) throws Exception {
    MvcResult response = call("PUT", path, admin, null, failure == null ? 204 : 409);
    if (failure != null) assertTrue(result(response).toString().contains(failure));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-40 管理员创建、查询并删除职责约束")
  void FR40_manageAndValidateRules() throws Exception {
    call("GET", RULES, employee, null, 403);
    call("POST", RULES, admin, Map.of("kind", "SSD", "scope", "ROLE", "members", List.of(role, role)), 400);
    long id = rule("LIMIT", "USERS", role);
    assertEquals(1, result(call("GET", RULES, admin, null, 200)).size());
    for (boolean enabled : List.of(false, true)) {
      call("PUT", RULES + "/" + id + "/status", admin, Map.of("enabled", enabled), 204);
      assertEquals(enabled, result(call("GET", RULES, admin, null, 200)).get(0).get("enabled").asBoolean());
    }
    call("DELETE", RULES + "/" + id, admin, null, 204);
    assertEquals(0, result(call("GET", RULES, admin, null, 200)).size());
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-41 三类直接基数超过上限均被拒绝")
  void FR41_directLimitsAndIdempotence() throws Exception {
    String code = "RBAC_CARDINALITY_EXCEEDED";
    long other = create(USERS_URL, Map.of("username", "other", "displayName", "员工", "password", PASSWORD));
    rule("LIMIT", "USERS", role);
    rule("LIMIT", "ROLE");
    rule("LIMIT", "PERMISSION", role);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, other, role), code);
    grant(url(USER_ROLE_URL, user, role("other")), code);
    grant(url(ROLE_PERMISSION_URL, role, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, button), code);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-42 只命中集合一个成员可以授权，继承引入第二个即拒绝")
  void FR42_inheritedSeparationAndNewEdges() throws Exception {
    long a = role("a"), b = role("b");
    rule("SSD", "ROLE", a, b);
    rule("SSD", "PERMISSION", menu, button);
    edge(role, a, "PUT", 204);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, b), "RBAC_MUTUAL_EXCLUSION");
    grant(url(ROLE_INHERIT_URL, role, b), "RBAC_MUTUAL_EXCLUSION");
    grant(url(ROLE_PERMISSION_URL, a, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, button), "RBAC_MUTUAL_EXCLUSION");
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-43 间接获得一个先决角色或权限即可授予目标")
  void FR43_inheritedPrerequisites() throws Exception {
    long a = role("a"), b = role("b");
    rule("REQUIRES", "ROLE", a, b);
    rule("REQUIRES", "PERMISSION", menu, button);
    grant(url(USER_ROLE_URL, user, b), "RBAC_PREREQUISITE_MISSING");
    grant(url(ROLE_PERMISSION_URL, role, button), "RBAC_PREREQUISITE_MISSING");
    edge(role, a, "PUT", 204);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, b), null);
    grant(url(ROLE_PERMISSION_URL, a, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
  }


  @Test
  @Tag("异常")
  @DisplayName("FR-42 重新启用权限造成职责冲突时拒绝并保留原状态")
  void FR42_reactivatingPermissionMustRespectSeparation() throws Exception {
    grant(url(ROLE_PERMISSION_URL, role, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
    String status = PERMISSIONS_URL + "/" + button + "/status";
    call("PUT", status, admin, Map.of("active", false), 200);
    rule("SSD", "PERMISSION", menu, button);
    MvcResult denied = call("PUT", status, admin, Map.of("active", true), 409);
    assertTrue(result(denied).toString().contains("RBAC_MUTUAL_EXCLUSION"));
    assertFalse(db.queryForObject("select active from sys_permission where id=?", Boolean.class, button));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-43 系统停用会移除跨系统先决条件时必须拒绝")
  void FR43_disablingSystemMustPreserveCrossSystemPrerequisite() throws Exception {
    long other = create(SYSTEMS_URL, Map.of("code", "office", "name", "办公系统"));
    long target = create(PERMISSIONS_URL, Map.of("systemId", other, "code", "office:menu",
        "name", "办公", "type", "MENU", "menuPath", "/office"));
    rule("REQUIRES", "PERMISSION", menu, target);
    grant(url(ROLE_PERMISSION_URL, role, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, target), null);
    MvcResult denied = call("PUT", SYSTEMS_URL + "/" + system + "/status", admin,
        Map.of("enabled", false), 409);
    assertTrue(result(denied).toString().contains("RBAC_PREREQUISITE_MISSING"));
    assertTrue(db.queryForObject("select enabled from biz_system where id=?", Boolean.class, system));
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-44 相同姓名密文不同，同时可以返回明文")
  void FR44_encryptedStorageAndPlainResponse() throws Exception {
    long twin = create(USERS_URL, Map.of("username", "twin", "displayName", "员工", "password", PASSWORD));
    String query = "select display_name from sys_user where id=?";
    String stored = db.queryForObject(query, String.class, user);
    assertNotEquals("员工", stored);
    assertNotEquals(stored, db.queryForObject(query, String.class, twin));
    assertTrue(result(call("GET", USERS_URL + "?keyword=worker", admin, null, 200)).toString().contains("员工"));
    assertTrue(db.queryForObject("select password_hash from sys_account where user_id=?", String.class, user).startsWith("$2"));
    call("POST", LOGIN_URL, null, Map.of("username", "worker", "password", "bad-password"), 401);
    db.update("update sys_user set display_name='invalid' where id=?", user);
    call("GET", MY_PERMISSIONS_URL, employee, null, 401);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-45 只允许离线迁移无签名的历史明文数据")
  void FR45_explicitLegacyUpgradeRequiresUnsignedPlaintext() throws Exception {
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
    Protection crypto = context.getBean(Protection.class);
    Runnable upgrade = () -> com.cdwy.permission.infrastructure.integrity.LegacyUpgrade.apply(db, crypto);
    assertThrows(IllegalStateException.class, upgrade::run);
    db.update("update sys_user set signature=null, display_name='旧员工', phone='13800000011'");
    db.update("update sys_user_role set signature=null");
    db.update("update sys_role_permission set signature=null");
    upgrade.run();
    assertTrue(db.queryForObject("select display_name from sys_user where id=?", String.class, user).startsWith("v1:"));
    assertEquals("13800000011", crypto.decrypt(db.queryForObject("select phone from sys_user where id=?", String.class, user)));
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    assertEquals(0, result(call("GET", ALERTS, admin, null, 200)).size());
    assertThrows(IllegalStateException.class, upgrade::run);
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @Tag("等价类")
  @DisplayName("FR-45 提交后的签名绑定可正常授权")
  void FR45_committedAssignmentsRemainTrusted() throws Exception {
    try {
      grant(url(USER_ROLE_URL, user, role), null);
      grant(url(ROLE_PERMISSION_URL, role, button), null);
      assertEquals(0, result(call("GET", ALERTS, admin, null, 200)).size());
      assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    } finally {
      TestDatabase.clear(db);
    }
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-45 篡改失效并列出异常，只有管理员能逐项重签")
  void FR45_liveIntegrityAndControlledRepair() throws Exception {
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    for (String table : List.of("sys_user_role", "sys_role_permission", "sys_user")) {
      long id = table.equals("sys_user") ? user : db.queryForObject("select id from " + table + " where role_id=?", Long.class, role);
      if (id == user && table.equals("sys_user")) db.update("update sys_user set job_title='changed' where id=?", id);
      else db.update("update " + table + " set signature='invalid' where id=?", id);
      if (table.equals("sys_user")) call("GET", MY_PERMISSIONS_URL, employee, null, 401);
      else assertEquals(0, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
      assertTrue(result(call("GET", ALERTS, admin, null, 200)).toString().contains(table));
      String repair = ALERTS + "/" + table + "/" + id + "/resign";
      if (!table.equals("sys_user")) call("POST", repair, employee, null, 403);
      call("POST", repair, admin, null, 204);
      assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    }
  }

  /** 本人允许读取自己的直接授权来源。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-20 本人允许读取自己的直接授权来源")
  void FR20_memberReadsOwnOrigins() throws Exception {
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
    assertEquals(1, result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200)).size());
  }

  /** 职责规则停用后解除限制；现有授权不满足时不能重新启用，满足后启用即恢复约束。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-40 职责规则停用后解除限制，现有授权超限时重新启用返回冲突且规则保持停用，满足后启用即恢复约束")
  void FR40_disabledRuleDoesNotCount() throws Exception {
    long id = rule("LIMIT", "ROLE");
    long extra = role("extra");
    grant(url(USER_ROLE_URL, user, role), null);
    call("PUT", RULES + "/" + id + "/status", admin, Map.of("enabled", false), 204);
    grant(url(USER_ROLE_URL, user, extra), null);
    MvcResult blocked = call("PUT", RULES + "/" + id + "/status", admin, Map.of("enabled", true), 409);
    assertEquals("RBAC_CARDINALITY_EXCEEDED", result(blocked).get("code").asString());
    assertFalse(result(call("GET", RULES, admin, null, 200)).get(0).get("enabled").asBoolean());
    call("DELETE", url(USER_ROLE_URL, user, extra), admin, null, 204);
    call("PUT", RULES + "/" + id + "/status", admin, Map.of("enabled", true), 204);
    grant(url(USER_ROLE_URL, user, extra), "RBAC_CARDINALITY_EXCEEDED");
  }

  /** 无管理权限的用户不能创建规则。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-40 无管理权限的用户不能创建规则")
  void FR40_ordinaryUserCannotCreateConstraint() throws Exception {
    call("POST", RULES, employee, Map.of("kind", "LIMIT", "scope", "ROLE", "members", List.of(), "maximum", 1), 403);
    assertTrue(result(call("GET", RULES, admin, null, 200)).isEmpty());
  }

  /** 用户上限按配置角色分别计算。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-41 用户上限按配置角色分别计算")
  void FR41_countsSeparateMemberAssignments() throws Exception {
    long extra = role("extra");
    rule("LIMIT", "USERS", role);
    rule("LIMIT", "USERS", extra);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, extra), null);
    assertEquals(2, result(call("GET", USERS_URL + "/" + user + "/roles", admin, null, 200)).size());
  }

  /** 恰好达到上限时重复赋角色仍仅有一条直接关系。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-41 恰好达到上限时重复赋角色仍仅有一条直接关系")
  void FR41_duplicateAtLimitRemainsOneAssignment() throws Exception {
    rule("LIMIT", "ROLE");
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, role), null);
    assertEquals(1, db.queryForObject("select count(*) from sys_user_role where user_id=?", Integer.class, user));
  }

  /** 互斥规则不限制集合之外的角色。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-42 互斥规则不限制集合之外的角色")
  void FR42_unrelatedRolesMayCoexist() throws Exception {
    long alternative = role("alternative");
    long unrelated = role("unrelated");
    rule("SSD", "ROLE", role, alternative);
    grant(url(USER_ROLE_URL, user, unrelated), null);
    grant(url(USER_ROLE_URL, user, role), null);
    assertEquals(2, result(call("GET", USERS_URL + "/" + user + "/roles", admin, null, 200)).size());
  }

  /** 新建规则的请求体；上限可以不填。 */
  Map<String, Object> ruleBody(String kind, String scope, Integer maximum, long... ids) {
    Map<String, Object> body = new HashMap<>();
    body.put("kind", kind);
    body.put("scope", scope);
    body.put("maximum", maximum);
    body.put("members", ids);
    return body;
  }

  /** 某用户当前的直接角色数。 */
  int roleCount(long id) throws Exception {
    return result(call("GET", USERS_URL + "/" + id + "/roles", admin, null, 200)).size();
  }

  /** 互斥权限按用户合并：分属两个角色、经继承获得都算同时持有。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-42 互斥权限按用户全部角色合并检查，分属两个角色或经继承获得都拒绝")
  void FR42_permissionSeparationMergesRolesOfOneUser() throws Exception {
    long a = role("a"), b = role("b");
    long other =
        create(USERS_URL, Map.of("username", "other", "displayName", "员工", "password", PASSWORD));
    rule("SSD", "PERMISSION", menu, button);
    grant(url(ROLE_PERMISSION_URL, a, menu), null);
    grant(url(ROLE_PERMISSION_URL, b, button), null);
    grant(url(USER_ROLE_URL, user, a), null);
    grant(url(USER_ROLE_URL, other, b), null);
    grant(url(USER_ROLE_URL, user, b), "RBAC_MUTUAL_EXCLUSION");
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(ROLE_INHERIT_URL, role, b), "RBAC_MUTUAL_EXCLUSION");
    grant(url(ROLE_PERMISSION_URL, role, button), "RBAC_MUTUAL_EXCLUSION");
    assertEquals(2, roleCount(user));
    assertEquals(0, result(call("GET", url(ROLE_EFFECTIVE_PERMISSIONS_URL, role), admin, null, 200)).size());
  }

  /** 上限 t：恰好持有 t 个成员允许，第 t+1 个无论直接分配还是经继承获得都拒绝。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-42 互斥集合上限 2：持有 2 个允许，第 3 个无论直接分配还是经继承获得都拒绝")
  void FR42_thresholdAllowsUpToLimit() throws Exception {
    long a = role("a"), b = role("b"), c = role("c"), lead = role("lead");
    long other =
        create(USERS_URL, Map.of("username", "other", "displayName", "员工", "password", PASSWORD));
    create(RULES, ruleBody("SSD", "ROLE", 2, a, b, c));
    grant(url(USER_ROLE_URL, user, a), null);
    grant(url(USER_ROLE_URL, user, b), null);
    grant(url(USER_ROLE_URL, user, c), "RBAC_MUTUAL_EXCLUSION");
    edge(lead, a, "PUT", 204);
    edge(lead, b, "PUT", 204);
    grant(url(USER_ROLE_URL, other, lead), null);
    grant(url(ROLE_INHERIT_URL, lead, c), "RBAC_MUTUAL_EXCLUSION");
    assertEquals(2, roleCount(user));
  }

  /** 上限须在 1 到成员数减一之间，否则规则不起作用或无法满足。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-42 互斥上限取 1 到成员数减一；0、等于成员数、按角色的用户计都返回 INVALID_RULE")
  void FR42_thresholdMustLeaveRoomForConflict() throws Exception {
    long a = role("a"), b = role("b"), c = role("c");
    for (Map<String, Object> body :
        List.of(
            ruleBody("SSD", "ROLE", 0, a, b, c),
            ruleBody("SSD", "ROLE", 3, a, b, c),
            ruleBody("SSD", "ROLE", 2, a, b),
            ruleBody("SSD", "USERS", 1, a, b)))
      assertEquals("INVALID_RULE", result(call("POST", RULES, admin, body, 400)).get("code").asString());
    assertTrue(result(call("GET", RULES, admin, null, 200)).isEmpty());
    create(RULES, ruleBody("SSD", "ROLE", 2, a, b, c));
    create(RULES, ruleBody("SSD", "ROLE", 1, a, b));
    assertEquals(2, result(call("GET", RULES, admin, null, 200)).size());
  }

  /** 未填写上限时按两两互斥处理。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-42 互斥规则未填写上限时同一用户只能持有其中一个成员")
  void FR42_missingThresholdMeansMutualExclusion() throws Exception {
    long a = role("a"), b = role("b"), c = role("c");
    create(RULES, ruleBody("SSD", "ROLE", null, a, b, c));
    grant(url(USER_ROLE_URL, user, a), null);
    grant(url(USER_ROLE_URL, user, c), "RBAC_MUTUAL_EXCLUSION");
    assertTrue(result(call("GET", RULES, admin, null, 200)).get(0).get("maximum").isNull());
  }

  /** 新规则按现有授权检查：超过上限不保存，未超过正常创建。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-42 现有授权超过新规则的上限时创建失败且规则不保存，未超过时正常创建")
  void FR42_newRuleIsCheckedAgainstExistingAssignments() throws Exception {
    long a = role("a"), b = role("b"), c = role("c");
    grant(url(USER_ROLE_URL, user, a), null);
    grant(url(USER_ROLE_URL, user, b), null);
    MvcResult denied = call("POST", RULES, admin, ruleBody("SSD", "ROLE", 1, a, b, c), 409);
    assertEquals("RBAC_MUTUAL_EXCLUSION", result(denied).get("code").asString());
    assertTrue(result(call("GET", RULES, admin, null, 200)).isEmpty());
    create(RULES, ruleBody("SSD", "ROLE", 2, a, b, c));
    assertEquals(1, result(call("GET", RULES, admin, null, 200)).size());
  }

  /** 先授予先决角色后直接授予目标角色。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-43 先授予先决角色后直接授予目标角色")
  void FR43_directPrerequisiteAllowsRole() throws Exception {
    long next = role("next");
    rule("REQUIRES", "ROLE", role, next);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, next), null);
    assertEquals(2, result(call("GET", USERS_URL + "/" + user + "/roles", admin, null, 200)).size());
  }

  /** 姓名在库内加密并对授权管理员正确回显。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-44 姓名在库内加密并对授权管理员正确回显")
  void FR44_protectsNameAndReadsItBack() throws Exception {
    String clearName = "普通测试员工";
    long id = create(USERS_URL, Map.of("username", "new-worker", "displayName", clearName, "password", PASSWORD));
    assertTrue(db.queryForObject("select display_name from sys_user where id=?", String.class, id).startsWith("v1:"));
    assertEquals(clearName, result(call("GET", USERS_URL + "/" + id, admin, null, 200)).get("displayName").asString());
  }

  /** 即使签名匹配，无法解密的人员密文也不能登录。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-44 即使签名匹配，无法解密的人员密文也不能登录")
  void FR44_corruptCiphertextRejectedWithValidSignature() throws Exception {
    com.cdwy.permission.entity.user.UserAccount row = users.findById(user).orElseThrow();
    Object[] fields = row.signedFields();
    fields[4] = com.cdwy.permission.infrastructure.integrity.EncryptedText.BROKEN;
    com.cdwy.permission.infrastructure.integrity.Protection protection = context.getBean(com.cdwy.permission.infrastructure.integrity.Protection.class);
    db.update("update sys_user set display_name=?, signature=? where id=?", "v1:broken", protection.sign(fields), user);
    context.getBean(jakarta.persistence.EntityManager.class).clear();
    call("POST", LOGIN_URL, null, Map.of("username", "worker", "password", PASSWORD), 401);
  }

}
