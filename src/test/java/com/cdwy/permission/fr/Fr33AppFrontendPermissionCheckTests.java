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

/** FR-33 前端权限码校验 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr33AppFrontendPermissionCheckTests extends IdentityTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-33 权限码按原样精确比较：MCO 为真，大小写不同的 mco 为假")
  protected void FR33_permissionCodesMatchExactly() throws Exception {
    assertEquals(Map.of("allowed", true), json.convertValue(result(call("GET", url(CPM_PERMISSION_URL, "MCO"), teacher, null, 200)), Map.class));
    assertEquals(Map.of("allowed", false), json.convertValue(result(call("GET", url(CPM_PERMISSION_URL, "mco"), teacher, null, 200)), Map.class));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-33 没有令牌或用控制台令牌校验前端权限码都返回 401")
  protected void FR33_permissionCheckRequiresApplicationToken() throws Exception {
    call("GET", url(CPM_PERMISSION_URL, "MCO"), null, null, 401);
    call("GET", url(CPM_PERMISSION_URL, "MCO"), admin, null, 401);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-33 校验前端菜单/按钮权限码：只返回 allowed；继承得到的菜单为真，后端 API 权限码与无关权限为假")
  protected void FR33_permissionCheckCoversMenusAndButtonsOnly() throws Exception {
    JsonNode inherited = result(call("GET", url(CPM_PERMISSION_URL, "MCO"), teacher, null, 200));
    assertEquals(Set.of("allowed"), fields(inherited));
    assertTrue(inherited.get("allowed").asBoolean());
    assertTrue(allowed(url(CPM_PERMISSION_URL, "MCOR"), teacher));
    assertFalse(allowed(url(CPM_PERMISSION_URL, "CV"), teacher), "后端 API 权限码不是前端权限");
    assertFalse(allowed(url(CPM_PERMISSION_URL, "OA-HOME"), teacher), "其他应用的菜单");
    assertFalse(allowed(url(CPM_PERMISSION_URL, "NOPE"), teacher));
    assertFalse(allowed(url(CPM_PERMISSION_URL, "MCO"), outsider));
    call("DELETE", url(ROLE_INHERIT_URL, adminRole, teacherRole), admin, null, 204);
    assertFalse(allowed(url(CPM_PERMISSION_URL, "MCO"), teacher), "撤销后下一次校验立即为假");
    call("PUT", url(SYSTEM_STATUS_URL, cpm), admin, Map.of("enabled", false), 200);
    assertFalse(allowed(url(CPM_PERMISSION_URL, "MCOR"), teacher));
  }

}
