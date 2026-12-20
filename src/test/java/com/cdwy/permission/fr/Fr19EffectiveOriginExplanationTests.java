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

/** FR-19 有效来源解释 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr19EffectiveOriginExplanationTests extends ConsoleTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-19 直接授权的来源路径只有角色自身；经两层继承得到的来源给出完整路径")
  protected void FR19_sourcePathLengths() throws Exception {
    long head = role("head"), middle = role("middle");
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    edge(head, middle, 204);
    edge(middle, role, 204);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    JsonNode direct = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200)).get(0).get("sources").get(0);
    assertFalse(direct.get("inherited").asBoolean());
    assertEquals(List.of(role), ids(direct.get("path")));
    call("DELETE", url(USER_ROLE_URL, user, role), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, head), admin, null, 204);
    JsonNode inherited = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200)).get(0).get("sources").get(0);
    assertTrue(inherited.get("inherited").asBoolean());
    assertEquals(List.of(head, middle, role), ids(inherited.get("path")));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-19 预览不存在的角色返回 404；没有令牌不能查看本人权限来源")
  protected void FR19_invalidOriginRequests() throws Exception {
    call("GET", url(ROLE_EFFECTIVE_URL, 999_999L), admin, null, 404);
    call("GET", MY_PERMISSION_ORIGINS_URL, null, null, 401);
  }

  /** FR-19：多路径权限去重，停用阻断继承但保留其他来源。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-19 菱形继承去重、停用隔离和直接授权")
  protected void FR19_diamondAndDisabledBranches() throws Exception {
    long left = role("left"), right = role("right"), top = role("top");
    edge(top, left, "PUT", 204);
    edge(top, right, "PUT", 204);
    edge(left, role, "PUT", 204);
    edge(right, role, "PUT", 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, top), admin, null, 204);
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("PUT", url(ROLE_STATUS_URL, left), admin, Map.of("enabled", false), 200);
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("PUT", url(ROLE_STATUS_URL, right), admin, Map.of("enabled", false), 200);
    assertEquals(0, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    JsonNode sources = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200));
    assertEquals(1, sources.size());
    assertFalse(sources.get(0).get("sources").get(0).get("inherited").asBoolean());
    call("PUT", url(ROLE_STATUS_URL, role), admin, Map.of("enabled", false), 200);
    assertEquals(0, result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200)).size());
  }

  /** FR-19：撤回一条来源不能删除另一条仍有效的授权。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-19 多来源去重且撤回直接授权后继承授权仍有效")
  protected void FR19_independentSourcesSurviveDirectRevocation() throws Exception {
    long manager = role("manager");
    edge(manager, role, "PUT", 204);
    call("PUT", url(USER_ROLE_URL, user, manager), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    JsonNode before = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200));
    assertEquals(1, before.size());
    assertEquals(2, before.get(0).get("sources").size());
    call("DELETE", url(USER_ROLE_URL, user, role), admin, null, 204);
    JsonNode after = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200));
    assertEquals(1, after.size());
    assertEquals(1, after.get(0).get("sources").size());
    assertTrue(after.get(0).get("sources").get(0).get("inherited").asBoolean());
  }

}
