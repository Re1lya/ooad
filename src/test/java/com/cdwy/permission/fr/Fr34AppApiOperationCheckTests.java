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

/** FR-34 接口调用权限校验 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr34AppApiOperationCheckTests extends IdentityTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-34 operationId 最长 128 个字符：登记过的按授权返回，没登记过的返回 404")
  protected void FR34_longestOperationId() throws Exception {
    String longest = "o".repeat(128);
    bind(button, resource("最长操作", "GET", "/longest", null, longest));
    JsonNode answer = result(call("GET", url(CPM_API_PERMISSION_URL, longest), teacher, null, 200));
    assertEquals(longest, answer.get("operationId").asString());
    assertTrue(answer.get("allowed").asBoolean());
    call("GET", url(CPM_API_PERMISSION_URL, "p".repeat(128)), teacher, null, 404);
  }

  @Test
  @Tag("等价类")
  @Tag("异常")
  @DisplayName("FR-34 按 operationId 判断能否调用接口：只返回 operationId 与 allowed；未登记 404 API_OPERATION_NOT_FOUND")
  protected void FR34_apiPermissionByOperationId() throws Exception {
    JsonNode check =
        result(call("GET", url(CPM_API_PERMISSION_URL, "listAdminCourses"), teacher, null, 200));
    assertEquals(Set.of("operationId", "allowed"), fields(check));
    assertEquals("listAdminCourses", check.get("operationId").asString());
    assertTrue(check.get("allowed").asBoolean());
    assertTrue(allowed(url(CPM_API_PERMISSION_URL, "reviewCourse"), teacher));
    assertFalse(allowed(url(CPM_API_PERMISSION_URL, "reviewCourse"), outsider));
    call("PUT", url(RESOURCE_STATUS_URL, resourceId("CR")), admin, Map.of("active", false), 200);
    assertFalse(allowed(url(CPM_API_PERMISSION_URL, "reviewCourse"), teacher), "停用的资源不可调用");
    JsonNode missing =
        result(call("GET", url(CPM_API_PERMISSION_URL, "noSuchOperation"), teacher, null, 404));
    assertEquals("API_OPERATION_NOT_FOUND", missing.get("code").asString());
    call("PUT", url(SYSTEM_STATUS_URL, cpm), admin, Map.of("enabled", false), 200);
    assertFalse(allowed(url(CPM_API_PERMISSION_URL, "listAdminCourses"), teacher));
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-34 同一后端权限码覆盖多个操作，停用的接口不提供授权")
  protected void FR34_sharedAuthorityCodeResolvesEveryActiveResource() throws Exception {
    long first = resource("维护课程组长", "PUT", "/courses/{id}/leaders", "CTM", "CTM");
    long second = resource("维护任课教师", "PUT", "/classes/{id}/teachers", "CTM", "setClassTeachers");
    bind(menu, second);
    assertTrue(allowed(url(CPM_API_PERMISSION_URL, "CTM"), teacher));
    assertTrue(allowed(url(CPM_API_PERMISSION_URL, "setClassTeachers"), teacher));
    assertFalse(allowed(url(CPM_API_PERMISSION_URL, "CTM"), outsider));
    bind(menu, first);
    call("PUT", url(RESOURCE_STATUS_URL, second), admin, Map.of("active", false), 200);
    assertTrue(allowed(url(CPM_API_PERMISSION_URL, "CTM"), teacher));
    assertFalse(allowed(url(CPM_API_PERMISSION_URL, "setClassTeachers"), teacher));
    call("PUT", url(RESOURCE_STATUS_URL, first), admin, Map.of("active", false), 200);
    assertFalse(allowed(url(CPM_API_PERMISSION_URL, "CTM"), teacher));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-34 operationId 在同一应用内唯一，格式不合法时拒绝")
  protected void FR34_operationIdIsUniquePerApplication() throws Exception {
    Map<String, Object> duplicate = new HashMap<>();
    duplicate.put("systemId", cpm);
    duplicate.put("name", "重复");
    duplicate.put("method", "GET");
    duplicate.put("path", "/admin/courses/again");
    duplicate.put("operationId", "listAdminCourses");
    call("POST", RESOURCES_URL, admin, duplicate, 409);
    duplicate.put("operationId", "1bad id");
    call("POST", RESOURCES_URL, admin, duplicate, 400);
    duplicate.put("systemId", other);
    duplicate.put("operationId", "listAdminCourses");
    JsonNode created = result(call("POST", RESOURCES_URL, admin, duplicate, 201));
    assertEquals("listAdminCourses", created.get("operationId").asString());
  }

}
