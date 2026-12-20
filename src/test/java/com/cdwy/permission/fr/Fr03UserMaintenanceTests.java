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

/** FR-03 用户维护 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr03UserMaintenanceTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-03 停用账号使已签发令牌失效，重新启用也不恢复旧令牌")
  protected void FR03_disabledAccountInvalidatesTokenAndReenableDoesNotReviveIt() throws Exception {
    call("PUT", url(USER_STATUS_URL, user), admin, Map.of("enabled", false), 200);
    call("GET", ME_URL, employee, null, 401);
    call("POST", LOGIN_URL, null, Map.of("username", "worker", "password", PASSWORD), 401);
    call("PUT", url(USER_STATUS_URL, user), admin, Map.of("enabled", true), 200);
    call("GET", ME_URL, employee, null, 401);
    call("GET", ME_URL, login("worker", PASSWORD), null, 200);
  }

  /** 批量启停跨全量普通账号生效，同时跳过首次管理员与当前发起操作的人员。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-03 FR-15 批量启停人员全量生效并使旧令牌失效，同时保护管理员与当前操作人")
  protected void FR03_bulkStatusTogglesOrdinaryUsersAndProtectsAdminAndActor() throws Exception {
    long colleague =
        create(
            USERS_URL,
            Map.of("username", "worker-two", "displayName", "员工乙", "password", PASSWORD));
    String colleagueToken = login("worker-two", PASSWORD);
    long operator =
        create(
            USERS_URL,
            Map.of("username", "user-operator", "displayName", "用户管理员", "password", PASSWORD));
    long operatorRole =
        create(ROLES_URL, Map.of("code", "user-operator-role", "name", "用户维护员"));
    Long usersMenu =
        db.queryForObject("select id from sys_permission where code = 'rbac.users'", Long.class);
    Long usersWrite =
        db.queryForObject(
            "select id from sys_permission where code = 'rbac.users.write'", Long.class);
    call("PUT", url(ROLE_PERMISSION_URL, operatorRole, usersMenu), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, operatorRole, usersWrite), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, operator, operatorRole), admin, null, 204);
    String operatorToken = login("user-operator", PASSWORD);

    JsonNode disabled =
        result(call("PUT", USERS_STATUS_URL, operatorToken, Map.of("enabled", false), 200));
    assertEquals(2, disabled.get("changed").asInt());
    call("GET", ME_URL, employee, null, 401);
    call("GET", ME_URL, colleagueToken, null, 401);
    call("GET", ME_URL, admin, null, 200);
    call("GET", ME_URL, operatorToken, null, 200);
    assertFalse(result(call("GET", url(USER_URL, colleague), admin, null, 200)).get("enabled").asBoolean());

    JsonNode enabled =
        result(call("PUT", USERS_STATUS_URL, operatorToken, Map.of("enabled", true), 200));
    assertEquals(2, enabled.get("changed").asInt());
    call("GET", ME_URL, employee, null, 401);
    call("GET", ME_URL, login("worker", PASSWORD), null, 200);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-03 删除前检查引用，管理员账号受保护")
  protected void FR03_deletionsRespectReferencesAndProtectAdministrator() throws Exception {
    grant();
    call("DELETE", url(ROLE_URL, role), admin, null, 409);
    call("DELETE", url(PERMISSION_URL, button), admin, null, 409);
    call("DELETE", url(RESOURCE_URL, resource), admin, null, 409);
    call("DELETE", url(SYSTEM_URL, system), admin, null, 409);
    long adminId = result(call("GET", ME_URL, admin, null, 200)).get("id").asLong();
    call("PUT", url(USER_STATUS_URL, adminId), admin, Map.of("enabled", false), 403);
    call("DELETE", url(USER_URL, adminId), admin, null, 403);
    call("DELETE", url(USER_URL, user), admin, null, 204);
    call("GET", ME_URL, employee, null, 401);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-03 登录名 1～64 个字符可以、65 个拒绝；姓名 128 个字符可以、129 个拒绝；分页 pageSize 1 与 100 可以，0、101 与 page 0 拒绝")
  protected void FR03_userFieldAndPagingBoundaries() throws Exception {
    createUser("a", "单字", 201);
    createUser("b".repeat(64), "六十四", 201);
    createUser("c".repeat(65), "六十五", 400);
    createUser("max-name", "名".repeat(128), 201);
    createUser("over-name", "名".repeat(129), 400);
    JsonNode one = result(call("GET", url(USERS_PAGE_URL, 1, 1), admin, null, 200));
    assertEquals(1, one.get("items").size());
    assertTrue(one.get("total").asLong() > 1);
    assertEquals(100, result(call("GET", url(USERS_PAGE_URL, 1, 100), admin, null, 200)).get("pageSize").asInt());
    call("GET", url(USERS_PAGE_URL, 1, 0), admin, null, 400);
    call("GET", url(USERS_PAGE_URL, 1, 101), admin, null, 400);
    call("GET", url(USERS_PAGE_URL, 0, 20), admin, null, 400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-03 修改用户姓名后列表随之变化；管理员不能被改成有期限的外部人员（403）")
  protected void FR03_updateUserAndProtectAdministrator() throws Exception {
    JsonNode updated =
        result(call("PUT", url(USER_URL, user), admin, Map.of("displayName", "新名字", "personType", "EMPLOYEE"), 200));
    assertEquals("新名字", updated.get("displayName").asString());
    long adminId = result(call("GET", url(USERS_BY_KEYWORD_URL, "admin"), admin, null, 200)).get("items").get(0).get("id").asLong();
    call(
        "PUT",
        url(USER_URL, adminId),
        admin,
        Map.of("displayName", "管理员", "personType", "EXTERNAL", "expiresOn", java.time.LocalDate.now().plusDays(1).toString()),
        403);
    call(
        "PUT",
        url(USER_URL, adminId),
        admin,
        Map.of("displayName", "管理员", "personType", "EMPLOYEE", "expiresOn", java.time.LocalDate.now().plusDays(1).toString()),
        403);
  }

  /** FR-03：新建用户时登录名唯一、密码满足策略、所选部门存在。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-03 新建用户：登录名重复 USERNAME_EXISTS，弱密码 PASSWORD_POLICY_VIOLATION，部门不存在 DEPARTMENT_NOT_FOUND")
  protected void FR03_userCreationCodes() throws Exception {
    expectError(HttpMethod.POST, USERS_URL, admin, user("worker"), 409, "USERNAME_EXISTS");
    Map<String, Object> weak = user("weak");
    weak.put("password", "abcdefgh");
    expectError(HttpMethod.POST, USERS_URL, admin, weak, 400, "PASSWORD_POLICY_VIOLATION");
    Map<String, Object> lost = user("lost");
    lost.put("departmentId", MISSING);
    expectError(HttpMethod.POST, USERS_URL, admin, lost, 404, "DEPARTMENT_NOT_FOUND");
  }

  /** FR-03 / FR-15：批量启停人员校验请求体必填与未知字段，并拒绝未登录或无维护权限的调用方。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-03 FR-15 批量启停人员：未登录返回 UNAUTHORIZED，无权限返回 FORBIDDEN，缺少状态或未知字段返回 BAD_REQUEST")
  protected void FR03_bulkStatusValidationAndPermissionCodes() throws Exception {
    expectError(
        HttpMethod.PUT, USERS_STATUS_URL, null, Map.of("enabled", false), 401, "UNAUTHORIZED");
    expectError(
        HttpMethod.PUT, USERS_STATUS_URL, workerToken, Map.of("enabled", false), 403, "FORBIDDEN");
    expectError(HttpMethod.PUT, USERS_STATUS_URL, admin, Map.of(), 400, "BAD_REQUEST");
    expectError(
        HttpMethod.PUT,
        USERS_STATUS_URL,
        admin,
        Map.of("enabled", false, "extra", true),
        400,
        "BAD_REQUEST");
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-03 用户列表按工号在数据库层检索并分页；新建用户的所属部门随结果返回")
  protected void FR03_userSearchIsPagedInDatabaseAndKeepsDepartment() throws Exception {
    setupDepartmentSearchFixture();
    assertEquals(0, result(call("GET", url(USERS_SEARCH_URL, 1, 10, "雨桐"), admin, null, 200)).get("total").asLong());
    JsonNode found = result(call("GET", url(USERS_SEARCH_URL, 1, 10, "0191"), admin, null, 200));
    assertEquals(1, found.get("total").asLong());
    JsonNode user = found.get("items").get(0);
    assertEquals("SG000191", user.get("username").asString());
    long roadOffice =
        db.queryForObject("select id from sys_department where code = 'RD-OFF'", Long.class);
    assertEquals(roadOffice, user.get("departmentId").asLong());
    assertEquals(
        2,
        result(call("GET", url(USERS_SEARCH_URL, 1, 10, "sg000"), admin, null, 200))
            .get("total")
            .asLong());
    JsonNode second =
        result(call("GET", url(USERS_SEARCH_URL, 2, 1, "sg000"), admin, null, 200));
    assertEquals(1, second.get("items").size());
    assertEquals(
        3, result(call("GET", url(USERS_PAGE_URL, 1, 10), admin, null, 200)).get("total").asLong());
    call("GET", url(USERS_BY_KEYWORD_URL, "很".repeat(101)), admin, null, 400);
    JsonNode created =
        result(
            call(
                "POST",
                USERS_URL,
                admin,
                Map.of(
                    "username", "SG000192", "displayName", "吴承泽", "password", PASSWORD,
                    "departmentId", roadOffice),
                201));
    assertEquals(roadOffice, created.get("departmentId").asLong());
  }

}
