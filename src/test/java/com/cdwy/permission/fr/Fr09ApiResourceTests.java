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

/** FR-09 API 资源维护 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr09ApiResourceTests extends ConsoleTestSupport {
  @Test
  @Tag("异常")
  @DisplayName("FR-09 API 资源拒绝重复路由和过宽的通配路径")
  protected void FR09_resourceValidationRejectsDuplicatesAndBroadWildcards() throws Exception {
    call(
        "POST",
        RESOURCES_URL,
        admin,
        Map.of("systemId", system, "name", "重复", "method", "GET", "path", "/api/demo/courses"),
        409);
    call(
        "POST",
        RESOURCES_URL,
        admin,
        Map.of("systemId", system, "name", "过宽", "method", "GET", "path", "/api/**"),
        400);
    call(
        "POST",
        RESOURCES_URL,
        admin,
        Map.of("systemId", system, "name", "无绝对路径", "method", "GET", "path", "api/demo"),
        400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-09 同一后端权限码可以登记在多个接口上；接口可以单独停用和启用")
  protected void FR09_backendCodeCoversSeveralResources() throws Exception {
    long create = createResource("新建学期", "POST", "/api/terms", "TC", null, 201);
    long update = createResource("修改学期", "PATCH", "/api/terms/{termId}", "TC", null, 201);
    call("PUT", url(RESOURCE_STATUS_URL, update), admin, Map.of("active", false), 200);
    JsonNode all = result(call("GET", RESOURCES_URL, admin, null, 200));
    assertEquals("TC", find(all, create).get("code").asString());
    assertEquals("TC", find(all, update).get("code").asString());
    assertFalse(find(all, update).get("active").asBoolean());
    call("PUT", url(RESOURCE_STATUS_URL, update), admin, Map.of("active", true), 200);
    assertTrue(find(result(call("GET", RESOURCES_URL, admin, null, 200)), update).get("active").asBoolean());
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-09 路径 255 个字符可以、256 个拒绝；名称 128 个字符可以、129 个拒绝；权限码 64 位、operationId 128 位可以，各超出一位拒绝")
  protected void FR09_resourceFieldBoundaries() throws Exception {
    createResource("路径上限", "GET", "/" + "p".repeat(254), null, null, 201);
    createResource("路径超长", "GET", "/" + "q".repeat(255), null, null, 400);
    createResource("名".repeat(128), "GET", "/name-max", null, null, 201);
    createResource("名".repeat(129), "GET", "/name-over", null, null, 400);
    createResource("权限码上限", "GET", "/code-max", "C".repeat(64), null, 201);
    createResource("权限码超长", "GET", "/code-over", "C".repeat(65), null, 400);
    createResource("操作上限", "GET", "/op-max", null, "o".repeat(128), 201);
    createResource("操作超长", "GET", "/op-over", null, "o".repeat(129), 400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-09 API 资源改名只改名称，方法、路径、权限码与 operationId 不变；没有绑定菜单或按钮的资源可以删除")
  protected void FR09_renameAndDeleteUnboundResource() throws Exception {
    long id = createResource("新建学期", "POST", "/api/terms", "TC", "TC", 201);
    JsonNode renamed = result(call("PUT", url(RESOURCE_URL, id), admin, Map.of("name", "创建学期"), 200));
    assertEquals("创建学期", renamed.get("name").asString());
    JsonNode listed = find(result(call("GET", RESOURCES_URL, admin, null, 200)), id);
    assertEquals("创建学期", listed.get("name").asString());
    assertEquals("POST", listed.get("method").asString());
    assertEquals("/api/terms", listed.get("path").asString());
    assertEquals("TC", listed.get("code").asString());
    assertEquals("TC", listed.get("operationId").asString());
    call("DELETE", url(RESOURCE_URL, id), admin, null, 204);
    assertNull(find(result(call("GET", RESOURCES_URL, admin, null, 200)), id));
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-09 改名时名称 128 个字符可以、129 个或空白拒绝；绑定一个按钮时不能删除，解绑这最后一个后可以删除")
  protected void FR09_renameBoundariesAndDeleteAfterLastUnbind() throws Exception {
    call("PUT", url(RESOURCE_URL, resource), admin, Map.of("name", "名".repeat(128)), 200);
    call("PUT", url(RESOURCE_URL, resource), admin, Map.of("name", "名".repeat(129)), 400);
    call("PUT", url(RESOURCE_URL, resource), admin, Map.of("name", " "), 400);
    assertEquals("名".repeat(128), find(result(call("GET", RESOURCES_URL, admin, null, 200)), resource).get("name").asString());
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    assertEquals("API_RESOURCE_IN_USE", result(call("DELETE", url(RESOURCE_URL, resource), admin, null, 409)).get("code").asString());
    call("DELETE", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    call("DELETE", url(RESOURCE_URL, resource), admin, null, 204);
    assertNull(find(result(call("GET", RESOURCES_URL, admin, null, 200)), resource));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-09 改名或删除不存在的资源返回 404；权限系统的内置管理接口不能删除，返回 409 且仍在列表中")
  protected void FR09_renameOrDeleteMissingAndBuiltInResource() throws Exception {
    assertEquals(
        "API_RESOURCE_NOT_FOUND",
        result(call("PUT", url(RESOURCE_URL, 999_999L), admin, Map.of("name", "不存在"), 404)).get("code").asString());
    assertEquals(
        "API_RESOURCE_NOT_FOUND", result(call("DELETE", url(RESOURCE_URL, 999_999L), admin, null, 404)).get("code").asString());
    long builtIn = 0;
    for (JsonNode r : result(call("GET", RESOURCES_URL, admin, null, 200)))
      if ("GET".equals(r.get("method").asString()) && RESOURCES_URL.equals(r.get("path").asString())) builtIn = r.get("id").asLong();
    assertNotEquals(0, builtIn);
    assertEquals("CONSOLE_BUILT_IN", result(call("DELETE", url(RESOURCE_URL, builtIn), admin, null, 409)).get("code").asString());
    assertNotNull(find(result(call("GET", RESOURCES_URL, admin, null, 200)), builtIn));
  }

  /** FR-09：同一应用内方法加路径唯一、operationId 唯一；仍绑定前端权限时不能删除。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-09 API 资源：路由重复 API_RESOURCE_EXISTS，operationId 重复 API_OPERATION_EXISTS，仍被绑定 API_RESOURCE_IN_USE")
  protected void FR09_resourceCodes() throws Exception {
    expectError(
        HttpMethod.POST,
        RESOURCES_URL,
        admin,
        Map.of("systemId", system, "name", "重复", "method", "GET", "path", "/api/demo/courses"),
        409,
        "API_RESOURCE_EXISTS");
    create(
        RESOURCES_URL,
        Map.of(
            "systemId",
            system,
            "name",
            "新增课程",
            "method",
            "POST",
            "path",
            "/api/demo/courses",
            "operationId",
            "createCourse"));
    expectError(
        HttpMethod.POST,
        RESOURCES_URL,
        admin,
        Map.of(
            "systemId",
            system,
            "name",
            "修改课程",
            "method",
            "PUT",
            "path",
            "/api/demo/courses/{id}",
            "operationId",
            "createCourse"),
        409,
        "API_OPERATION_EXISTS");
    call(HttpMethod.PUT, PERMISSION_RESOURCE_URL, admin, null, 204, menu, resource);
    expectError(HttpMethod.DELETE, RESOURCE_URL, admin, null, 409, "API_RESOURCE_IN_USE", resource);
  }

}
