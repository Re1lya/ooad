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

/** FR-12 前端权限绑定 API 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr12PermissionApiBindingTests extends ConsoleTestSupport {
  /** 同应用中一个按钮可以绑定两个 API 资源。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-12 同应用中一个按钮可以绑定两个 API 资源")
  protected void FR12_listsBothBindingsOfOnePermission() throws Exception {
    grant();
    long second = create(RESOURCES_URL, Map.of("systemId", system, "code", "course:second", "name", "第二接口", "method", "GET", "path", "/api/demo/other"));
    call("PUT", url(PERMISSION_RESOURCE_URL, button, second), admin, null, 204);
    assertEquals(2, result(call("GET", "/api/permissions/" + button + "/resources", admin, null, 200)).size());
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-12 按钮未绑定任何接口时不能调用；绑定一个接口即可调用，重复绑定只保留一条")
  protected void FR12_bindingCountBoundaries() throws Exception {
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    assertEquals(0, result(call("GET", url(PERMISSION_RESOURCES_URL, button), admin, null, 200)).size());
    call("GET", DEMO_COURSES_URL, employee, null, 403);
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    assertEquals(1, result(call("GET", url(PERMISSION_RESOURCES_URL, button), admin, null, 200)).size());
    call("GET", DEMO_COURSES_URL, employee, null, 200);
  }

  /** FR-12：前端权限只能绑定同一应用的 API 资源。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-12 前端权限绑定其他应用的 API 资源返回 BINDING_SYSTEM_MISMATCH")
  protected void FR12_bindingAcrossSystems() throws Exception {
    long office = create(SYSTEMS_URL, Map.of("code", "oa", "name", "办公系统"));
    long foreign =
        create(
            RESOURCES_URL,
            Map.of("systemId", office, "name", "公告", "method", "GET", "path", "/api/oa/notices"));
    expectError(
        HttpMethod.PUT, PERMISSION_RESOURCE_URL, admin, null, 400, "BINDING_SYSTEM_MISMATCH", menu, foreign);
  }

}
