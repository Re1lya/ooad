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

/** FR-06 应用维护 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr06SystemMaintenanceTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-06 停用应用后其下菜单不再计入本人权限，重新启用后恢复")
  protected void FR06_systemStatusControlsItsPermissions() throws Exception {
    grantDemo();
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("PUT", url(SYSTEM_STATUS_URL, system), admin, Map.of("enabled", false), 200);
    assertEquals(0, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("GET", DEMO_COURSES_URL, employee, null, 403);
    call("PUT", url(SYSTEM_STATUS_URL, system), admin, Map.of("enabled", true), 200);
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("GET", DEMO_COURSES_URL, employee, null, 200);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-06 应用编码 1 位与 64 位可以、65 位拒绝；名称 128 个字符可以、129 个拒绝")
  protected void FR06_systemFieldBoundaries() throws Exception {
    create(SYSTEMS_URL, Map.of("code", "a", "name", "单字母编码"));
    create(SYSTEMS_URL, Map.of("code", "s".repeat(64), "name", "六十四位编码"));
    call("POST", SYSTEMS_URL, admin, Map.of("code", "t".repeat(65), "name", "超长编码"), 400);
    create(SYSTEMS_URL, Map.of("code", "max-name", "name", "应".repeat(128)));
    call("POST", SYSTEMS_URL, admin, Map.of("code", "over-name", "name", "应".repeat(129)), 400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-06 修改应用名称与访问地址，编码不变；删除没有菜单和接口的应用")
  protected void FR06_updateAndDeleteSystem() throws Exception {
    JsonNode updated =
        result(call("PUT", url(SYSTEM_URL, system), admin, Map.of("name", "课程项目管理", "baseUrl", "http://course.example"), 200));
    assertEquals("课程项目管理", updated.get("name").asString());
    assertEquals("course", updated.get("code").asString());
    long empty = create(SYSTEMS_URL, Map.of("code", "empty", "name", "空应用"));
    call("DELETE", url(SYSTEM_URL, empty), admin, null, 204);
    assertNull(find(result(call("GET", SYSTEMS_URL, admin, null, 200)), empty));
  }

  /** FR-06：应用编码唯一；有权限或资源时不能删除；引用不存在的应用返回 SYSTEM_NOT_FOUND。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-06 应用：编码重复 SYSTEM_CODE_EXISTS，仍被引用 SYSTEM_IN_USE，引用不存在的应用 SYSTEM_NOT_FOUND")
  protected void FR06_systemCodes() throws Exception {
    expectError(
        HttpMethod.POST, SYSTEMS_URL, admin, Map.of("code", "course", "name", "重复"), 409, "SYSTEM_CODE_EXISTS");
    expectError(HttpMethod.DELETE, SYSTEM_URL, admin, null, 409, "SYSTEM_IN_USE", system);
    Map<String, Object> orphanMenu = menuBody("orphan", "/orphan", null);
    orphanMenu.put("systemId", MISSING);
    expectError(HttpMethod.POST, PERMISSIONS_URL, admin, orphanMenu, 404, "SYSTEM_NOT_FOUND");
    expectError(
        HttpMethod.POST,
        RESOURCES_URL,
        admin,
        Map.of("systemId", MISSING, "name", "孤立接口", "method", "GET", "path", "/api/orphan"),
        404,
        "SYSTEM_NOT_FOUND");
    expectErrorResponse(
        mvc.perform(authorized(request(HttpMethod.GET, MENU_URL)).param("system", "nowhere"))
            .andReturn()
            .getResponse(),
        404,
        "SYSTEM_NOT_FOUND");
  }

}
