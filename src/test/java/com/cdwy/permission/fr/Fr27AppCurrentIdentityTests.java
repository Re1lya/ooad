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

/** FR-27 接入应用身份查询 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr27AppCurrentIdentityTests extends IdentityTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-27 在应用内没有任何角色的用户也能查询身份：角色和权限都为空")
  protected void FR27_userWithoutRolesGetsEmptyIdentity() throws Exception {
    JsonNode me = result(call("GET", CPM_ME_URL, outsider, null, 200));
    assertEquals("SG000191", me.get("subject").asString());
    assertEquals(0, me.get("roles").size());
    assertEquals(0, me.get("permissions").size());
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-27 /auth/me 返回 subject、继承得到的角色、菜单按钮码与绑定的 API 权限码、姓名和工号")
  protected void FR27_currentIdentityIncludesInheritedRolesAndCodes() throws Exception {
    JsonNode me = result(call("GET", CPM_ME_URL, teacher, null, 200));
    assertEquals(Set.of("subject", "roles", "permissions", "name", "no"), fields(me));
    assertEquals("SG000001", me.get("subject").asString());
    assertEquals("SG000001", me.get("no").asString());
    assertEquals("林思远", me.get("name").asString());
    assertEquals(Set.of("course-admin", "teacher"), texts(me.get("roles")));
    assertEquals(Set.of("MCO", "MCOR", "MTEC", "CV", "CR", "UL"), texts(me.get("permissions")));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-27 外部应用身份不包含权限控制台内置管理员角色")
  protected void FR27_doesNotSendConsoleRoleToCourseApplication() throws Exception {
    long consoleAdminRole = db.queryForObject(
        "select id from sys_role where code = 'rbac-admin'", Long.class);
    call("PUT", url(USER_ROLE_URL, lin, consoleAdminRole), admin, null, 204);
    JsonNode me = result(call("GET", CPM_ME_URL, teacher, null, 200));
    assertEquals(Set.of("course-admin", "teacher"), texts(me.get("roles")));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-27 解除继承后同一令牌的下一次 /auth/me 立即失去继承权限")
  protected void FR27_inheritanceChangeIsVisibleOnNextCall() throws Exception {
    call("DELETE", url(ROLE_INHERIT_URL, adminRole, teacherRole), admin, null, 204);
    JsonNode me = result(call("GET", CPM_ME_URL, teacher, null, 200));
    assertEquals(Set.of("course-admin"), texts(me.get("roles")));
    assertEquals(Set.of("MCOR", "MTEC", "CR", "UL"), texts(me.get("permissions")));
    call("PUT", url(ROLE_INHERIT_URL, adminRole, teacherRole), admin, null, 204);
    me = result(call("GET", CPM_ME_URL, teacher, null, 200));
    assertEquals(Set.of("MCO", "MCOR", "MTEC", "CV", "CR", "UL"), texts(me.get("permissions")));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-27 停用被继承角色阻断路径；停用 API 资源只撤回对应后端权限码")
  protected void FR27_disabledRoleAndResourceAreExcluded() throws Exception {
    call("PUT", url(ROLE_STATUS_URL, teacherRole), admin, Map.of("enabled", false), 200);
    JsonNode me = result(call("GET", CPM_ME_URL, teacher, null, 200));
    assertEquals(Set.of("course-admin"), texts(me.get("roles")));
    assertEquals(Set.of("MCOR", "MTEC", "CR", "UL"), texts(me.get("permissions")));
    call("PUT", url(ROLE_STATUS_URL, teacherRole), admin, Map.of("enabled", true), 200);
    call("PUT", url(RESOURCE_STATUS_URL, resourceId("CR")), admin, Map.of("active", false), 200);
    me = result(call("GET", CPM_ME_URL, teacher, null, 200));
    assertEquals(Set.of("MCO", "MCOR", "MTEC", "CV", "UL"), texts(me.get("permissions")));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-27 应用停用时不返回角色和权限；未知应用的令牌无法签发，无令牌 401")
  protected void FR27_disabledApplicationAndMissingToken() throws Exception {
    call("PUT", url(SYSTEM_STATUS_URL, cpm), admin, Map.of("enabled", false), 200);
    JsonNode me = result(call("GET", CPM_ME_URL, teacher, null, 200));
    assertEquals(Set.of(), texts(me.get("permissions")));
    assertEquals(Set.of(), texts(me.get("roles")));
    JsonNode unauthorized = result(call("GET", CPM_ME_URL, null, null, 401));
    assertEquals("UNAUTHORIZED", unauthorized.get("code").asString());
    call(
        "POST",
        url(APP_LOGIN_URL, "unknown"),
        null,
        Map.of("username", "SG000001", "password", PASSWORD, "systems", List.of("unknown")),
        400);
  }

}
