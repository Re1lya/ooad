package com.cdwy.permission.fr;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.support.*;
import java.util.*;
import org.junit.jupiter.api.*;

/** FR-41 RBAC2 基数约束 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr41Rbac2CardinalityTests extends ConsoleTestSupport {
  @Test
  @Tag("异常")
  @DisplayName("FR-41 三类直接基数超过上限均被拒绝")
  protected void FR41_directLimitsAndIdempotence() throws Exception {
    String code = "RBAC_CARDINALITY_EXCEEDED";
    long other = create(USERS_URL, Map.of("username", "other", "displayName", "员工", "password", PASSWORD));
    rule("LIMIT", "USERS", role);
    rule("LIMIT", "ROLE");
    rule("LIMIT", "PERMISSION", role);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, other, role), code);
    grant(url(USER_ROLE_URL, user, role("other")), code);
    grant(url(ROLE_PERMISSION_URL, role, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, button), code);
  }

  /** 用户上限按配置角色分别计算。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-41 用户上限按配置角色分别计算")
  protected void FR41_countsSeparateMemberAssignments() throws Exception {
    long extra = role("extra");
    rule("LIMIT", "USERS", role);
    rule("LIMIT", "USERS", extra);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, extra), null);
    assertEquals(2, result(call("GET", USERS_URL + "/" + user + "/roles", admin, null, 200)).size());
  }

  /** 恰好达到上限时重复赋角色仍仅有一条直接关系。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-41 恰好达到上限时重复赋角色仍仅有一条直接关系")
  protected void FR41_duplicateAtLimitRemainsOneAssignment() throws Exception {
    rule("LIMIT", "ROLE");
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, role), null);
    assertEquals(1, db.queryForObject("select count(*) from sys_user_role where user_id=?", Integer.class, user));
  }

}
