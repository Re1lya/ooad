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

/** FR-07 角色维护 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr07RoleMaintenanceTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-07 一人多角色取并集；停用其中一个角色只去掉它提供的权限")
  protected void FR07_multipleRolesUnion() throws Exception {
    long other = create(ROLES_URL, Map.of("code", "observer", "name", "督导"));
    call("PUT", url(ROLE_PERMISSION_URL, role, menu), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, other, button), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, other), admin, null, 204);
    assertEquals(Set.of("course:menu", "course:list"), codes(call("GET", MY_PERMISSIONS_URL, employee, null, 200)));
    call("PUT", url(ROLE_STATUS_URL, other), admin, Map.of("enabled", false), 200);
    assertEquals(Set.of("course:menu"), codes(call("GET", MY_PERMISSIONS_URL, employee, null, 200)));
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-07 角色编码 64 位可以、65 位拒绝；名称 128 个字符、描述 255 个字符可以，各超出一位拒绝")
  protected void FR07_roleFieldBoundaries() throws Exception {
    create(ROLES_URL, Map.of("code", "r".repeat(64), "name", "编码上限"));
    call("POST", ROLES_URL, admin, Map.of("code", "q".repeat(65), "name", "编码超长"), 400);
    create(ROLES_URL, Map.of("code", "max-name", "name", "角".repeat(128), "description", "述".repeat(255)));
    call("POST", ROLES_URL, admin, Map.of("code", "over-name", "name", "角".repeat(129)), 400);
    call("POST", ROLES_URL, admin, Map.of("code", "over-desc", "name", "描述超长", "description", "述".repeat(256)), 400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-07 修改角色名称与描述，编码不变；删除没有授权和继承的角色")
  protected void FR07_updateAndDeleteRole() throws Exception {
    JsonNode updated =
        result(call("PUT", url(ROLE_URL, role), admin, Map.of("name", "任课教师", "description", "负责授课"), 200));
    assertEquals("任课教师", updated.get("name").asString());
    assertEquals("teacher", updated.get("code").asString());
    long spare = role("spare");
    call("DELETE", url(ROLE_URL, spare), admin, null, 204);
    assertNull(find(result(call("GET", ROLES_URL, admin, null, 200)), spare));
  }

  /** FR-07：角色编码唯一；仍有授权或继承关系时不能删除。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-07 角色：编码重复 ROLE_CODE_EXISTS，仍有授权 ROLE_IN_USE，仍有继承关系 ROLE_HAS_INHERITANCE")
  protected void FR07_roleCodes() throws Exception {
    expectError(HttpMethod.POST, ROLES_URL, admin, Map.of("code", "teacher", "name", "重复"), 409, "ROLE_CODE_EXISTS");
    call(HttpMethod.PUT, USER_ROLE_URL, admin, null, 204, worker, role);
    expectError(HttpMethod.DELETE, ROLE_URL, admin, null, 409, "ROLE_IN_USE", role);
    long senior = create(ROLES_URL, Map.of("code", "senior", "name", "高级"));
    long junior = create(ROLES_URL, Map.of("code", "junior", "name", "初级"));
    call(HttpMethod.PUT, ROLE_INHERIT_URL, admin, null, 204, senior, junior);
    expectError(HttpMethod.DELETE, ROLE_URL, admin, null, 409, "ROLE_HAS_INHERITANCE", junior);
  }

}
