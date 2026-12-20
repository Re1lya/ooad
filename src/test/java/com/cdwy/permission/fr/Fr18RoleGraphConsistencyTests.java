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

/** FR-18 继承图一致性 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr18RoleGraphConsistencyTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @Tag("边界值")
  @DisplayName("FR-18 合法的边可以建立且重复建立幂等；三个角色成链后，闭合成环的那条边被拒绝，指向链外的边可以建立")
  protected void FR18_validEdgesAndClosingEdge() throws Exception {
    long a = role("a"), b = role("b"), c = role("c"), d = role("d");
    edge(a, b, 204);
    edge(a, b, 204);
    edge(b, c, 204);
    assertEquals("ROLE_INHERITANCE_CYCLE", result(call("PUT", url(ROLE_INHERIT_URL, c, a), admin, null, 400)).get("code").asString());
    edge(c, d, 204);
  }

  /** FR-18：继承图拒绝自继承与环路，关系两端的角色必须启用。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-18 角色继承：自继承 ROLE_SELF_INHERITANCE，成环 ROLE_INHERITANCE_CYCLE，端点停用 ROLE_DISABLED")
  protected void FR18_hierarchyCodes() throws Exception {
    long senior = create(ROLES_URL, Map.of("code", "senior", "name", "高级"));
    long junior = create(ROLES_URL, Map.of("code", "junior", "name", "初级"));
    expectError(HttpMethod.PUT, ROLE_INHERIT_URL, admin, null, 400, "ROLE_SELF_INHERITANCE", senior, senior);
    call(HttpMethod.PUT, ROLE_INHERIT_URL, admin, null, 204, senior, junior);
    expectError(HttpMethod.PUT, ROLE_INHERIT_URL, admin, null, 400, "ROLE_INHERITANCE_CYCLE", junior, senior);
    call(HttpMethod.PUT, ROLE_STATUS_URL, admin, Map.of("enabled", false), 200, role);
    expectError(HttpMethod.PUT, ROLE_INHERIT_URL, admin, null, 400, "ROLE_DISABLED", senior, role);
  }

  /** FR-18：拒绝自继承和多级闭环，失败不污染原关系。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-18 自继承、环路、重复边及缺失对象")
  protected void FR18_rejectCyclesAndKeepIdempotency() throws Exception {
    long second = role("second"), third = role("third");
    edge(role, role, "PUT", 400);
    edge(role, second, "PUT", 204);
    edge(role, second, "PUT", 204);
    edge(second, third, "PUT", 204);
    edge(third, role, "PUT", 400);
    edge(second, role, "PUT", 400);
    assertEquals(2, result(call("GET", ROLE_HIERARCHY_URL, admin, null, 200)).size());
    edge(role, 999999, "PUT", 404);
    edge(999999, role, "PUT", 404);
    edge(role, second, "DELETE", 204);
    edge(role, second, "DELETE", 204);
    call("DELETE", url(ROLE_URL, third), admin, null, 409);
    edge(second, third, "DELETE", 204);
    call("DELETE", url(ROLE_URL, third), admin, null, 204);
  }

  /** FR-18：停用不能掩盖潜在环路；关系两端停用时拒绝新增。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-18 停用节点仍参与防环检查")
  protected void FR18_disabledIntermediateStillParticipatesInCycleCheck() throws Exception {
    long middle = role("middle"), bottom = role("bottom");
    edge(role, middle, "PUT", 204);
    edge(middle, bottom, "PUT", 204);
    call("PUT", url(ROLE_STATUS_URL, middle), admin, Map.of("enabled", false), 200);
    edge(bottom, role, "PUT", 400);
    edge(bottom, middle, "PUT", 400);
    assertEquals(2, result(call("GET", ROLE_HIERARCHY_URL, admin, null, 200)).size());
  }

  /** FR-18：并发反向加边最多成功一次，由 MySQL 行锁串行化继承图写入。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-18 并发反向继承不会形成环路")
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  protected void FR18_concurrentOppositeEdgesCannotFormCycle() throws Exception {
    try {
      opposingEdgesRace();
    } finally {
      TestDatabase.clear(db);
    }
  }

}
