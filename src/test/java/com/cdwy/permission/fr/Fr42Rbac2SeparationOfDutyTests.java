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

/** FR-42 RBAC2 静态职责分离 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr42Rbac2SeparationOfDutyTests extends ConsoleTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-42 只命中集合一个成员可以授权，继承引入第二个即拒绝")
  protected void FR42_inheritedSeparationAndNewEdges() throws Exception {
    long a = role("a"), b = role("b");
    rule("SSD", "ROLE", a, b);
    rule("SSD", "PERMISSION", menu, button);
    edge(role, a, "PUT", 204);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, b), "RBAC_MUTUAL_EXCLUSION");
    grant(url(ROLE_INHERIT_URL, role, b), "RBAC_MUTUAL_EXCLUSION");
    grant(url(ROLE_PERMISSION_URL, a, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, button), "RBAC_MUTUAL_EXCLUSION");
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-42 重新启用权限造成职责冲突时拒绝并保留原状态")
  protected void FR42_reactivatingPermissionMustRespectSeparation() throws Exception {
    grant(url(ROLE_PERMISSION_URL, role, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
    String status = PERMISSIONS_URL + "/" + button + "/status";
    call("PUT", status, admin, Map.of("active", false), 200);
    rule("SSD", "PERMISSION", menu, button);
    MvcResult denied = call("PUT", status, admin, Map.of("active", true), 409);
    assertTrue(result(denied).toString().contains("RBAC_MUTUAL_EXCLUSION"));
    assertFalse(db.queryForObject("select active from sys_permission where id=?", Boolean.class, button));
  }

  /** 互斥规则不限制集合之外的角色。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-42 互斥规则不限制集合之外的角色")
  protected void FR42_unrelatedRolesMayCoexist() throws Exception {
    long alternative = role("alternative");
    long unrelated = role("unrelated");
    rule("SSD", "ROLE", role, alternative);
    grant(url(USER_ROLE_URL, user, unrelated), null);
    grant(url(USER_ROLE_URL, user, role), null);
    assertEquals(2, result(call("GET", USERS_URL + "/" + user + "/roles", admin, null, 200)).size());
  }

  /** 互斥权限按用户合并：分属两个角色、经继承获得都算同时持有。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-42 互斥权限按用户全部角色合并检查，分属两个角色或经继承获得都拒绝")
  protected void FR42_permissionSeparationMergesRolesOfOneUser() throws Exception {
    long a = role("a"), b = role("b");
    long other =
        create(USERS_URL, Map.of("username", "other", "displayName", "员工", "password", PASSWORD));
    rule("SSD", "PERMISSION", menu, button);
    grant(url(ROLE_PERMISSION_URL, a, menu), null);
    grant(url(ROLE_PERMISSION_URL, b, button), null);
    grant(url(USER_ROLE_URL, user, a), null);
    grant(url(USER_ROLE_URL, other, b), null);
    grant(url(USER_ROLE_URL, user, b), "RBAC_MUTUAL_EXCLUSION");
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(ROLE_INHERIT_URL, role, b), "RBAC_MUTUAL_EXCLUSION");
    grant(url(ROLE_PERMISSION_URL, role, button), "RBAC_MUTUAL_EXCLUSION");
    assertEquals(2, roleCount(user));
    assertEquals(0, result(call("GET", url(ROLE_EFFECTIVE_PERMISSIONS_URL, role), admin, null, 200)).size());
  }

  /** 上限 t：恰好持有 t 个成员允许，第 t+1 个无论直接分配还是经继承获得都拒绝。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-42 互斥集合上限 2：持有 2 个允许，第 3 个无论直接分配还是经继承获得都拒绝")
  protected void FR42_thresholdAllowsUpToLimit() throws Exception {
    long a = role("a"), b = role("b"), c = role("c"), lead = role("lead");
    long other =
        create(USERS_URL, Map.of("username", "other", "displayName", "员工", "password", PASSWORD));
    create(RULES, ruleBody("SSD", "ROLE", 2, a, b, c));
    grant(url(USER_ROLE_URL, user, a), null);
    grant(url(USER_ROLE_URL, user, b), null);
    grant(url(USER_ROLE_URL, user, c), "RBAC_MUTUAL_EXCLUSION");
    edge(lead, a, "PUT", 204);
    edge(lead, b, "PUT", 204);
    grant(url(USER_ROLE_URL, other, lead), null);
    grant(url(ROLE_INHERIT_URL, lead, c), "RBAC_MUTUAL_EXCLUSION");
    assertEquals(2, roleCount(user));
  }

  /** 上限须在 1 到成员数减一之间，否则规则不起作用或无法满足。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-42 互斥上限取 1 到成员数减一；0、等于成员数、按角色的用户计都返回 INVALID_RULE")
  protected void FR42_thresholdMustLeaveRoomForConflict() throws Exception {
    long a = role("a"), b = role("b"), c = role("c");
    for (Map<String, Object> body :
        List.of(
            ruleBody("SSD", "ROLE", 0, a, b, c),
            ruleBody("SSD", "ROLE", 3, a, b, c),
            ruleBody("SSD", "ROLE", 2, a, b),
            ruleBody("SSD", "USERS", 1, a, b)))
      assertEquals("INVALID_RULE", result(call("POST", RULES, admin, body, 400)).get("code").asString());
    assertTrue(result(call("GET", RULES, admin, null, 200)).isEmpty());
    create(RULES, ruleBody("SSD", "ROLE", 2, a, b, c));
    create(RULES, ruleBody("SSD", "ROLE", 1, a, b));
    assertEquals(2, result(call("GET", RULES, admin, null, 200)).size());
  }

  /** 未填写上限时按两两互斥处理。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-42 互斥规则未填写上限时同一用户只能持有其中一个成员")
  protected void FR42_missingThresholdMeansMutualExclusion() throws Exception {
    long a = role("a"), b = role("b"), c = role("c");
    create(RULES, ruleBody("SSD", "ROLE", null, a, b, c));
    grant(url(USER_ROLE_URL, user, a), null);
    grant(url(USER_ROLE_URL, user, c), "RBAC_MUTUAL_EXCLUSION");
    assertTrue(result(call("GET", RULES, admin, null, 200)).get(0).get("maximum").isNull());
  }

  /** 新规则按现有授权检查：超过上限不保存，未超过正常创建。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-42 现有授权超过新规则的上限时创建失败且规则不保存，未超过时正常创建")
  protected void FR42_newRuleIsCheckedAgainstExistingAssignments() throws Exception {
    long a = role("a"), b = role("b"), c = role("c");
    grant(url(USER_ROLE_URL, user, a), null);
    grant(url(USER_ROLE_URL, user, b), null);
    MvcResult denied = call("POST", RULES, admin, ruleBody("SSD", "ROLE", 1, a, b, c), 409);
    assertEquals("RBAC_MUTUAL_EXCLUSION", result(denied).get("code").asString());
    assertTrue(result(call("GET", RULES, admin, null, 200)).isEmpty());
    create(RULES, ruleBody("SSD", "ROLE", 2, a, b, c));
    assertEquals(1, result(call("GET", RULES, admin, null, 200)).size());
  }

}
