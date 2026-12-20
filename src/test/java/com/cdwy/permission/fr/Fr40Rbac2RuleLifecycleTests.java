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

/** FR-40 RBAC2 职责约束管理 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr40Rbac2RuleLifecycleTests extends ConsoleTestSupport {
  /** FR-40：职责约束参数不合法返回 INVALID_RULE（规则不保存），按 id 操作不存在的规则返回 RULE_NOT_FOUND。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-40 职责约束：类型或范围未知、成员为空引用、重复或不存在、上限越界、超过 500 个成员返回 INVALID_RULE，启停或删除不存在的规则返回 RULE_NOT_FOUND")
  protected void FR40_constraintRuleCodes() throws Exception {
    long other = create(ROLES_URL, Map.of("code", "auditor", "name", "审计员"));
    List<Object> tooMany = new ArrayList<>();
    for (long id = 1; id <= 501; id++) tooMany.add(id);
    for (Map<String, Object> body :
        List.of(
            constraint("SOD", "ROLE", null, List.of(role, other)),
            constraint("SSD", "GROUP", null, List.of(role, other)),
            constraint("SSD", "ROLE", null, Arrays.asList(role, null)),
            constraint("SSD", "ROLE", null, List.of(role, role)),
            constraint("SSD", "ROLE", null, List.of(role, MISSING)),
            constraint("SSD", "ROLE", 2, List.of(role, other)),
            constraint("SSD", "ROLE", null, tooMany)))
      expectError(HttpMethod.POST, CONSTRAINTS_URL, admin, body, 400, "INVALID_RULE");
    assertTrue(call(HttpMethod.GET, CONSTRAINTS_URL, admin, null, 200).isEmpty());
    expectError(HttpMethod.PUT, CONSTRAINT_STATUS_URL, admin, Map.of("enabled", true), 404, "RULE_NOT_FOUND", MISSING);
    expectError(HttpMethod.DELETE, CONSTRAINT_URL, admin, null, 404, "RULE_NOT_FOUND", MISSING);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-40 新建与已有规则相同的约束规则返回 RULE_EXISTS 且不写入：互斥成员不计顺序、上限未填写与填 1 相同，停用的规则也算；先决规则分先后、不看上限；类型、范围或上限不同是另一条规则")
  protected void FR40_identicalRuleIsRejected() throws Exception {
    long other = create(ROLES_URL, Map.of("code", "auditor", "name", "审计员"));
    long third = create(ROLES_URL, Map.of("code", "cashier", "name", "出纳"));
    long pair = create(CONSTRAINTS_URL, constraint("SSD", "ROLE", 1, List.of(role, other)));
    expectError(HttpMethod.POST, CONSTRAINTS_URL, admin, constraint("SSD", "ROLE", null, List.of(other, role)), 409, "RULE_EXISTS");
    call(HttpMethod.PUT, CONSTRAINT_STATUS_URL, admin, Map.of("enabled", false), 204, pair);
    expectError(HttpMethod.POST, CONSTRAINTS_URL, admin, constraint("SSD", "ROLE", 1, List.of(role, other)), 409, "RULE_EXISTS");
    create(CONSTRAINTS_URL, constraint("SSD", "ROLE", 1, List.of(role, other, third)));
    create(CONSTRAINTS_URL, constraint("SSD", "ROLE", 2, List.of(role, other, third)));
    create(CONSTRAINTS_URL, constraint("REQUIRES", "ROLE", null, List.of(role, other)));
    create(CONSTRAINTS_URL, constraint("REQUIRES", "ROLE", null, List.of(other, third)));
    create(CONSTRAINTS_URL, constraint("REQUIRES", "ROLE", null, List.of(third, other)));
    expectError(HttpMethod.POST, CONSTRAINTS_URL, admin, constraint("REQUIRES", "ROLE", 5, List.of(other, third)), 409, "RULE_EXISTS");
    create(CONSTRAINTS_URL, constraint("LIMIT", "ROLE", 3, List.of()));
    expectError(HttpMethod.POST, CONSTRAINTS_URL, admin, constraint("LIMIT", "ROLE", 3, List.of()), 409, "RULE_EXISTS");
    create(CONSTRAINTS_URL, constraint("LIMIT", "ROLE", 4, List.of()));
    create(CONSTRAINTS_URL, constraint("LIMIT", "USERS", 3, List.of(role)));
    create(CONSTRAINTS_URL, constraint("LIMIT", "PERMISSION", 3, List.of(role)));
    assertEquals(10, call(HttpMethod.GET, CONSTRAINTS_URL, admin, null, 200).size());
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-40 管理员创建、查询并删除职责约束")
  protected void FR40_manageAndValidateRules() throws Exception {
    call("GET", RULES, employee, null, 403);
    call("POST", RULES, admin, Map.of("kind", "SSD", "scope", "ROLE", "members", List.of(role, role)), 400);
    long id = rule("LIMIT", "USERS", role);
    assertEquals(1, result(call("GET", RULES, admin, null, 200)).size());
    for (boolean enabled : List.of(false, true)) {
      call("PUT", RULES + "/" + id + "/status", admin, Map.of("enabled", enabled), 204);
      assertEquals(enabled, result(call("GET", RULES, admin, null, 200)).get(0).get("enabled").asBoolean());
    }
    call("DELETE", RULES + "/" + id, admin, null, 204);
    assertEquals(0, result(call("GET", RULES, admin, null, 200)).size());
  }

  /** 职责规则停用后解除限制；现有授权不满足时不能重新启用，满足后启用即恢复约束。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-40 职责规则停用后解除限制，现有授权超限时重新启用返回冲突且规则保持停用，满足后启用即恢复约束")
  protected void FR40_disabledRuleDoesNotCount() throws Exception {
    long id = rule("LIMIT", "ROLE");
    long extra = role("extra");
    grant(url(USER_ROLE_URL, user, role), null);
    call("PUT", RULES + "/" + id + "/status", admin, Map.of("enabled", false), 204);
    grant(url(USER_ROLE_URL, user, extra), null);
    MvcResult blocked = call("PUT", RULES + "/" + id + "/status", admin, Map.of("enabled", true), 409);
    assertEquals("RBAC_CARDINALITY_EXCEEDED", result(blocked).get("code").asString());
    assertFalse(result(call("GET", RULES, admin, null, 200)).get(0).get("enabled").asBoolean());
    call("DELETE", url(USER_ROLE_URL, user, extra), admin, null, 204);
    call("PUT", RULES + "/" + id + "/status", admin, Map.of("enabled", true), 204);
    grant(url(USER_ROLE_URL, user, extra), "RBAC_CARDINALITY_EXCEEDED");
  }

  /** 无管理权限的用户不能创建规则。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-40 无管理权限的用户不能创建规则")
  protected void FR40_ordinaryUserCannotCreateConstraint() throws Exception {
    call("POST", RULES, employee, Map.of("kind", "LIMIT", "scope", "ROLE", "members", List.of(), "maximum", 1), 403);
    assertTrue(result(call("GET", RULES, admin, null, 200)).isEmpty());
  }

}
