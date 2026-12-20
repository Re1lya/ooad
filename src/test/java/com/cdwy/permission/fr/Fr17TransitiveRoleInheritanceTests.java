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

/** FR-17 多级角色继承 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr17TransitiveRoleInheritanceTests extends ConsoleTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-17 三层继承链末端的权限传到链首；断开中间一条边后下一次请求立即拒绝")
  protected void FR17_longestChainAndMiddleCut() throws Exception {
    long head = role("head"), middle = role("middle");
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    edge(head, middle, 204);
    edge(middle, role, 204);
    call("PUT", url(USER_ROLE_URL, user, head), admin, null, 204);
    call("GET", DEMO_COURSES_URL, employee, null, 200);
    call("DELETE", url(ROLE_INHERIT_URL, middle, role), admin, null, 204);
    call("GET", DEMO_COURSES_URL, employee, null, 403);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-17 继承不存在的角色返回 404；普通用户不能建立继承，返回 403")
  protected void FR17_invalidInheritanceRequests() throws Exception {
    call("PUT", url(ROLE_INHERIT_URL, role, 999_999L), admin, null, 404);
    call("PUT", url(ROLE_INHERIT_URL, 999_999L, role), admin, null, 404);
    long other = role("other");
    call("PUT", url(ROLE_INHERIT_URL, other, role), employee, null, 403);
  }

  /** FR-17：继承关系支持多级传递，并在相同令牌的下一次请求生效。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-17 多级继承与撤回在同一Token下生效")
  protected void FR17_transitiveInheritanceAndRevocation() throws Exception {
    long manager = role("manager"), lead = role("lead");
    call("PUT", url(USER_ROLE_URL, user, lead), admin, null, 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    call("GET", DEMO_COURSES_URL, employee, null, 403);
    edge(manager, role, "PUT", 204);
    edge(lead, manager, "PUT", 204);
    call("GET", DEMO_COURSES_URL, employee, null, 200);
    JsonNode origins = result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200));
    assertEquals(1, origins.size());
    assertEquals(button, origins.get(0).get("permission").get("id").asLong());
    JsonNode source = origins.get(0).get("sources").get(0);
    assertTrue(source.get("inherited").asBoolean());
    assertEquals(
        List.of(lead, manager, role),
        json.readValue(
            source.get("path").toString(),
            json.getTypeFactory().constructCollectionType(List.class, Long.class)));
    edge(manager, role, "DELETE", 204);
    call("GET", DEMO_COURSES_URL, employee, null, 403);
  }

}
