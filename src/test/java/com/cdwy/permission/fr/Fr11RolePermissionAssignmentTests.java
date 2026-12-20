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

/** FR-11 角色权限分配 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr11RolePermissionAssignmentTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-11 FR-12 撤回角色权限或解除接口绑定后，已签发的令牌立即被拒绝")
  protected void FR11_permissionRevocationAndApiUnbindingImmediatelyRejectExistingToken() throws Exception {
    grant();
    demo(200);
    call("DELETE", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    demo(403);
    grant();
    demo(200);
    call("DELETE", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    demo(403);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-11 同一权限重复授予只保留一条；角色唯一的权限撤回后该角色不再提供任何权限")
  protected void FR11_singlePermissionOfRole() throws Exception {
    grantDemo();
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    assertEquals(1, result(call("GET", url(ROLE_PERMISSIONS_URL, role), admin, null, 200)).size());
    call("DELETE", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    assertEquals(0, result(call("GET", url(ROLE_PERMISSIONS_URL, role), admin, null, 200)).size());
    call("GET", DEMO_COURSES_URL, employee, null, 403);
  }

  /** 角色不能授予停用的权限。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-11 角色不能授予停用的权限")
  protected void FR11_inactivePermissionCannotBeAssigned() throws Exception {
    call(HttpMethod.PUT, PERMISSION_STATUS_URL, admin, Map.of("active", false), 200, menu);
    expectError(HttpMethod.PUT, ROLE_PERMISSION_URL, admin, null, 400, "GRANT_TARGET_INACTIVE", role, menu);
  }

}
