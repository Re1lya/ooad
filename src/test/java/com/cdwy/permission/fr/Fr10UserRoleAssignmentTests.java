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

/** FR-10 用户角色分配 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr10UserRoleAssignmentTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-10 重复分配幂等，撤回一个角色后其他角色提供的权限仍然有效")
  protected void FR10_duplicateAssignmentsAreIdempotentAndGrantUnionSurvivesOneRoleRevocation() throws Exception {
    grant();
    grant();
    assertEquals(
        1,
        db.queryForObject(
            "select count(*) from sys_user_role where user_id = ?", Integer.class, user));
    assertEquals(
        1,
        db.queryForObject(
            "select count(*) from permission_api where resource_id = ?", Integer.class, resource));
    long second = create(ROLES_URL, Map.of("code", "assistant", "name", "助教"));
    call("PUT", url(USER_ROLE_URL, user, second), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, second, button), admin, null, 204);
    call("DELETE", url(USER_ROLE_URL, user, role), admin, null, 204);
    demo(200);
    call("DELETE", url(USER_ROLE_URL, user, second), admin, null, 204);
    demo(403);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-10 用户只有一个角色时撤回它，权限立即清空；没有任何角色的用户权限为空")
  protected void FR10_lastRoleRevocation() throws Exception {
    assertEquals(0, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    grantDemo();
    call("GET", DEMO_COURSES_URL, employee, null, 200);
    call("DELETE", url(USER_ROLE_URL, user, role), admin, null, 204);
    assertEquals(0, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("GET", DEMO_COURSES_URL, employee, null, 403);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-10 查询用户直接分配的角色：含已停用的角色，不含继承得到的角色")
  protected void FR10_listDirectRolesOfUser() throws Exception {
    long observer = role("observer"), base = role("base");
    edge(observer, base, 204);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, observer), admin, null, 204);
    call("PUT", url(ROLE_STATUS_URL, role), admin, Map.of("enabled", false), 200);
    Set<Long> direct = new HashSet<>();
    result(call("GET", url(USER_ROLES_URL, user), admin, null, 200)).forEach(r -> direct.add(r.get("id").asLong()));
    assertEquals(Set.of(role, observer), direct);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-10 还没有分配任何角色的用户，角色列表为空")
  protected void FR10_userWithoutRolesHasEmptyList() throws Exception {
    assertEquals(0, result(call("GET", url(USER_ROLES_URL, user), admin, null, 200)).size());
  }

  /** FR-10、FR-11：停用的角色或前端权限不能再新增授权。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-10 FR-11 给用户授予停用角色、给角色授予停用权限都返回 GRANT_TARGET_INACTIVE")
  protected void FR10_inactiveGrantTargets() throws Exception {
    call(HttpMethod.PUT, ROLE_STATUS_URL, admin, Map.of("enabled", false), 200, role);
    expectError(HttpMethod.PUT, USER_ROLE_URL, admin, null, 400, "GRANT_TARGET_INACTIVE", worker, role);
    call(HttpMethod.PUT, PERMISSION_STATUS_URL, admin, Map.of("active", false), 200, menu);
    long active = create(ROLES_URL, Map.of("code", "active-role", "name", "在用角色"));
    expectError(
        HttpMethod.PUT, ROLE_PERMISSION_URL, admin, null, 400, "GRANT_TARGET_INACTIVE", active, menu);
  }

}
