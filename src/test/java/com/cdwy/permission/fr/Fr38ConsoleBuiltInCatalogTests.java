package com.cdwy.permission.fr;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.config.*;
import com.cdwy.permission.controller.common.ApiExceptionHandler;
import com.cdwy.permission.entity.role.Role;
import com.cdwy.permission.infrastructure.integrity.Protection;
import com.cdwy.permission.repository.rbac.*;
import com.cdwy.permission.service.auth.ConsoleCatalog;
import com.cdwy.permission.service.port.data.DirectoryData;
import com.cdwy.permission.support.*;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import tools.jackson.databind.JsonNode;

/** FR-38 控制台内置目录 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr38ConsoleBuiltInCatalogTests extends ConsoleTestSupport {
  /** FR-38：权限系统自身的内置应用、管理员角色、内置菜单按钮与管理接口不能停用或删除，否则所有人（包括管理员）都会进不了控制台。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-38 停用或删除内置应用、内置管理员角色、内置菜单按钮与管理接口都返回 CONSOLE_BUILT_IN，重新启用仍然允许")
  protected void FR38_builtInConsoleObjectsCannotBeDisabledOrDeleted() throws Exception {
    long console = id("select id from biz_system where code = 'rbac'");
    long adminRole = id("select id from sys_role where code = 'rbac-admin'");
    long usersMenu = id("select id from sys_permission where code = 'rbac.users'");
    long usersApi =
        id("select id from api_resource where system_id = " + console + " and method = 'GET' and path = '/api/users'");
    expectError(HttpMethod.PUT, SYSTEM_STATUS_URL, admin, Map.of("enabled", false), 409, "CONSOLE_BUILT_IN", console);
    expectError(HttpMethod.DELETE, SYSTEM_URL, admin, null, 409, "CONSOLE_BUILT_IN", console);
    expectError(HttpMethod.PUT, ROLE_STATUS_URL, admin, Map.of("enabled", false), 409, "CONSOLE_BUILT_IN", adminRole);
    expectError(HttpMethod.DELETE, ROLE_URL, admin, null, 409, "CONSOLE_BUILT_IN", adminRole);
    expectError(
        HttpMethod.PUT, PERMISSION_STATUS_URL, admin, Map.of("active", false), 409, "CONSOLE_BUILT_IN", usersMenu);
    expectError(HttpMethod.DELETE, PERMISSION_URL, admin, null, 409, "CONSOLE_BUILT_IN", usersMenu);
    expectError(
        HttpMethod.PUT, RESOURCE_STATUS_URL, admin, Map.of("active", false), 409, "CONSOLE_BUILT_IN", usersApi);
    expectError(HttpMethod.DELETE, RESOURCE_URL, admin, null, 409, "CONSOLE_BUILT_IN", usersApi);
    call(HttpMethod.PUT, ROLE_STATUS_URL, admin, Map.of("enabled", true), 200, adminRole);
    call(HttpMethod.GET, USERS_URL, admin, null, 200);
    // 其他应用的同名接口不是内置接口，照常可以停用
    long sameRoute =
        create(RESOURCES_URL, Map.of("systemId", system, "name", "课程侧的用户列表", "method", "GET", "path", "/api/users"));
    call(HttpMethod.PUT, RESOURCE_STATUS_URL, admin, Map.of("active", false), 200, sameRoute);
  }

  /** FR-38：内置菜单与按钮只许改名，改类型、菜单路径或父级会让全体用户进不了控制台，必须拒绝。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-38 内置菜单改路径、改类型、改父级都返回 CONSOLE_BUILT_IN，只改名与非内置权限改路径仍然允许")
  protected void FR38_builtInPermissionStructureCannotChange() throws Exception {
    long usersMenu = id("select id from sys_permission where code = 'rbac.users'");
    // 改菜单路径
    expectError(
        HttpMethod.PUT,
        PERMISSION_URL,
        admin,
        Map.of("name", "用户管理", "type", "MENU", "menuPath", "/people"),
        409,
        "CONSOLE_BUILT_IN",
        usersMenu);
    // 改类型（菜单改按钮）
    expectError(
        HttpMethod.PUT,
        PERMISSION_URL,
        admin,
        Map.of("name", "用户管理", "type", "BUTTON", "parentId", usersMenu),
        409,
        "CONSOLE_BUILT_IN",
        usersMenu);
    // 改父级
    expectError(
        HttpMethod.PUT,
        PERMISSION_URL,
        admin,
        Map.of("name", "用户管理", "type", "MENU", "menuPath", "/users", "parentId", menu),
        409,
        "CONSOLE_BUILT_IN",
        usersMenu);
    // 只改名（结构与原值相同）照常放行
    call(
        HttpMethod.PUT,
        PERMISSION_URL,
        admin,
        Map.of("name", "用户管理（改名）", "type", "MENU", "menuPath", "/users"),
        200,
        usersMenu);
    // 非内置权限改路径不受影响
    call(
        HttpMethod.PUT,
        PERMISSION_URL,
        admin,
        Map.of("name", "课程", "type", "MENU", "menuPath", "/courses-new"),
        200,
        menu);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-38 员工信息同步须拥有“同步员工信息”按钮的授权")
  protected void FR38_syncRequiresDirectorySyncGrant() throws Exception {
    long operator =
        result(
                syncCall(post(USERS_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            json.writeValueAsString(
                                Map.of(
                                    "username", "operator", "displayName", "同步员",
                                    "password", PASSWORD))),
                    201))
            .get("id")
            .asLong();
    String token = login("operator", PASSWORD);
    mvc.perform(multipart("/api/directory/sync/preview").file(com.cdwy.permission.support.DirectorySyncTestSupport.file(com.cdwy.permission.support.DirectorySyncTestSupport.workbook(com.cdwy.permission.support.DirectorySyncTestSupport.ROWS))).header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    long role = role("hr", "人事专员");
    long sync = db.queryForObject("select id from sys_permission where code = 'rbac.directory.sync'", Long.class);
    syncCall(put(url(ROLE_PERMISSION_URL, role, sync)), 204);
    syncCall(put(url(USER_ROLE_URL, operator, role)), 204);
    mvc.perform(multipart("/api/directory/sync/preview").file(com.cdwy.permission.support.DirectorySyncTestSupport.file(com.cdwy.permission.support.DirectorySyncTestSupport.workbook(com.cdwy.permission.support.DirectorySyncTestSupport.ROWS))).header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-38 每个标注为 rbac 的管理接口（个人接口除外）都在内置目录中登记，且目录中没有多余接口")
  protected void FR38_catalogCoversEveryConsoleEndpoint() throws Exception {
    setupAuditorFixture();
    Set<String> endpoints = new TreeSet<>();
    mappings
        .getHandlerMethods()
        .forEach(
            (info, method) -> {
              BusinessAccess rule = method.getBeanType().getAnnotation(BusinessAccess.class);
              if (rule == null || !ConsoleCatalog.SYSTEM.equals(rule.value())) return;
              for (RequestMethod verb : info.getMethodsCondition().getMethods())
                for (String path : info.getPatternValues())
                  if (!path.startsWith("/api/me")) endpoints.add(verb.name() + " " + path);
            });
    // Mongo 日志接口按配置装配；内置权限目录始终预登记，启用后无需另行授权初始化。
    if (!endpoints.contains("GET /api/observability/logs")) {
      assertFalse(mappings.getApplicationContext().containsBean("operationalLogController"));
      endpoints.add("GET /api/observability/logs");
    }
    Set<String> catalog = new TreeSet<>();
    ConsoleCatalog.APIS.forEach(api -> catalog.add(api.method() + " " + api.path()));
    assertEquals(endpoints, catalog);
    Set<String> codes = new HashSet<>();
    ConsoleCatalog.ENTRIES.forEach(e -> codes.add(e.code()));
    ConsoleCatalog.APIS.forEach(api -> assertTrue(codes.containsAll(api.grantedBy()), api.path()));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-38 启动登记幂等：重复初始化不产生重复数据；被删掉的内置授权在下次启动时补齐")
  protected void FR38_registrationIsIdempotentAndRestoresBuiltInGrants() throws Exception {
    setupAuditorFixture();
    bootstrap.initialize("admin", PASSWORD);
    bootstrap.initialize("admin", PASSWORD);
    assertEquals(ConsoleCatalog.ENTRIES.size(), count("select count(*) from sys_permission p join biz_system s on s.id = p.system_id where s.code = 'rbac'"));
    assertEquals(ConsoleCatalog.APIS.size(), count("select count(*) from api_resource r join biz_system s on s.id = r.system_id where s.code = 'rbac'"));
    long bindings = ConsoleCatalog.APIS.stream().mapToLong(api -> api.grantedBy().size()).sum();
    assertEquals(bindings, count("select count(*) from permission_api"));
    long role = db.queryForObject("select id from sys_role where code = 'rbac-admin'", Long.class);
    assertEquals(ConsoleCatalog.ENTRIES.size(), count("select count(*) from sys_role_permission where role_id = " + role));
    long adminId = db.queryForObject("select user_id from sys_account where username = 'admin'", Long.class);

    long audit = db.queryForObject("select id from sys_permission where code = 'rbac.audit'", Long.class);
    call("DELETE", url(ROLE_PERMISSION_URL, role, audit), admin, null, 204);
    call("GET", AUDIT_LOGS_URL, admin, null, 403);
    bootstrap.initialize("admin", PASSWORD);
    call("GET", AUDIT_LOGS_URL, admin, null, 200);

    db.update("delete from sys_user_role where user_id = ?", adminId);
    call("GET", USERS_URL, admin, null, 403);
    bootstrap.initialize("admin", PASSWORD);
    call("GET", USERS_URL, admin, null, 200);
  }

  /**
   * FR-38：接口已拒绝停用内置对象，但早先的数据或直接改库仍可能留下停用状态；启动登记要把它们恢复启用，管理员不会被永久锁在外面。
   */
  @Test
  @Tag("异常")
  @DisplayName("FR-38 内置应用、管理员角色、内置菜单与管理接口被停用时管理员进不了控制台，下次启动登记恢复启用")
  protected void FR38_startupRestoresDisabledBuiltIns() throws Exception {
    setupAuditorFixture();
    db.update("update biz_system set enabled = 0 where code = 'rbac'");
    db.update("update sys_role set enabled = 0 where code = 'rbac-admin'");
    db.update("update sys_permission set active = 0 where code = 'rbac.users'");
    db.update(
        "update api_resource set active = 0 where method = 'GET' and path = '/api/users'"
            + " and system_id = (select id from biz_system where code = 'rbac')");
    call("GET", USERS_URL, admin, null, 403);
    bootstrap.initialize("admin", PASSWORD);
    call("GET", USERS_URL, admin, null, 200);
    assertEquals(1, count("select count(*) from biz_system where code = 'rbac' and enabled = 1"));
    assertEquals(1, count("select count(*) from sys_role where code = 'rbac-admin' and enabled = 1"));
    assertEquals(0, count("select count(*) from sys_permission where code like 'rbac.%' and active = 0"));
    assertEquals(
        0,
        count(
            "select count(*) from api_resource r join biz_system s on s.id = r.system_id"
                + " where s.code = 'rbac' and r.active = 0"));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-38 管理员的导航包含全部 11 个控制台菜单，按钮挂在所属菜单下")
  protected void FR38_administratorSeesEveryConsoleMenu() throws Exception {
    setupAuditorFixture();
    JsonNode menu = result(call("GET", url(MY_MENU_OF_SYSTEM_URL, "rbac"), admin, null, 200));
    List<String> codes = new ArrayList<>();
    menu.forEach(node -> codes.add(node.get("permission").get("code").asString()));
    assertEquals(
        ConsoleCatalog.ENTRIES.stream()
            .filter(e -> e.parent() == null)
            .map(ConsoleCatalog.Entry::code)
            .toList(),
        codes);
    JsonNode users = menu.get(codes.indexOf("rbac.users"));
    assertEquals("/users", users.get("permission").get("menuPath").asString());
    Set<String> buttons = new TreeSet<>();
    users.get("children").forEach(c -> buttons.add(c.get("permission").get("code").asString()));
    assertEquals(Set.of("rbac.users.write", "rbac.directory.sync"), buttons);
    call("GET", url(MY_MENU_OF_SYSTEM_URL, "nowhere"), admin, null, 404);
  }

  @Test
  @Tag("等价类")
  @Tag("异常")
  @DisplayName("FR-38 菜单根据后端授权动态显示：授予后出现、页面接口放行，撤销后下一次请求立即消失并返回 403")
  protected void FR38_menuAndApisFollowGrants() throws Exception {
    setupAuditorFixture();
    assertEquals(0, result(call("GET", url(MY_MENU_OF_SYSTEM_URL, "rbac"), auditor, null, 200)).size());
    call("GET", AUDIT_LOGS_URL, auditor, null, 403);

    long role = result(call("POST", ROLES_URL, admin, Map.of("code", "rbac-auditor", "name", "审计员"), 201)).get("id").asLong();
    long audit = db.queryForObject("select id from sys_permission where code = 'rbac.audit'", Long.class);
    long hierarchy = db.queryForObject("select id from sys_permission where code = 'rbac.hierarchy'", Long.class);
    call("PUT", url(ROLE_PERMISSION_URL, role, audit), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, auditorId, role), admin, null, 204);

    JsonNode menu = result(call("GET", url(MY_MENU_OF_SYSTEM_URL, "rbac"), auditor, null, 200));
    assertEquals(1, menu.size());
    assertEquals("rbac.audit", menu.get(0).get("permission").get("code").asString());
    call("GET", AUDIT_LOGS_URL, auditor, null, 200);
    call("GET", SYSTEMS_URL, auditor, null, 200);
    call("GET", USERS_URL, auditor, null, 403);
    call("PUT", url(ROLE_INHERIT_URL, role, role), auditor, null, 403);

    call("PUT", url(ROLE_PERMISSION_URL, role, hierarchy), admin, null, 204);
    assertEquals(2, result(call("GET", url(MY_MENU_OF_SYSTEM_URL, "rbac"), auditor, null, 200)).size());
    call("GET", ROLE_HIERARCHY_URL, auditor, null, 200);
    call("PUT", url(ROLE_INHERIT_URL, role, role), auditor, null, 403);

    call("DELETE", url(ROLE_PERMISSION_URL, role, audit), admin, null, 204);
    menu = result(call("GET", url(MY_MENU_OF_SYSTEM_URL, "rbac"), auditor, null, 200));
    assertEquals(1, menu.size());
    assertEquals("rbac.hierarchy", menu.get(0).get("permission").get("code").asString());
    call("GET", AUDIT_LOGS_URL, auditor, null, 403);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-38 只有“用户管理”菜单时可以查看用户但不能新建；再授予“维护用户”按钮后才能新建")
  protected void FR38_readMenuWithoutWriteButton() throws Exception {
    setupAuditorFixture();
    long role = result(call("POST", ROLES_URL, admin, Map.of("code", "user-viewer", "name", "用户查看员"), 201)).get("id").asLong();
    long users = db.queryForObject("select id from sys_permission where code = 'rbac.users'", Long.class);
    long write = db.queryForObject("select id from sys_permission where code = 'rbac.users.write'", Long.class);
    call("PUT", url(ROLE_PERMISSION_URL, role, users), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, auditorId, role), admin, null, 204);
    Map<String, Object> person = Map.of("username", "new-person", "displayName", "新人员", "password", "Review-2026!");
    call("GET", USERS_URL, auditor, null, 200);
    call("POST", USERS_URL, auditor, person, 403);
    call("PUT", url(ROLE_PERMISSION_URL, role, write), admin, null, 204);
    call("POST", USERS_URL, auditor, person, 201);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-38 个人接口只要求登录；没有登记访问规则的接口一律拒绝；控制台管理员也不能绕过")
  protected void FR38_personalEndpointsAndFailClosed() throws Exception {
    setupAuditorFixture();
    call("GET", ME_URL, auditor, null, 200);
    call("GET", MY_PERMISSIONS_URL, auditor, null, 200);
    call("GET", MY_PERMISSION_ORIGINS_URL, auditor, null, 200);
    JsonNode denied = result(call("GET", UNREGISTERED_URL, admin, null, 403));
    assertEquals("FORBIDDEN", denied.get("code").asString());
  }

  /** 发送定制 MockMvc 请求并校验状态码（供 FR-38 同步权限校验复用）。 */
  protected MvcResult syncCall(MockHttpServletRequestBuilder requestBuilder, int status) throws Exception {
    return mvc.perform(requestBuilder.header("Authorization", "Bearer " + admin))
        .andExpect(status().is(status))
        .andReturn();
  }

}
