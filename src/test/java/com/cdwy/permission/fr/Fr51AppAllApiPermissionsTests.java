package com.cdwy.permission.fr;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.support.*;
import java.util.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;

/** FR-51 接入应用全部后端权限码 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr51AppAllApiPermissionsTests extends IdentityTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-51 全部后端权限码只有 operationIds：直接与继承得到的菜单按钮所绑定启用接口的权限码，不含菜单按钮码、未登记权限码的接口和其他应用")
  protected void FR51_listsEveryCallableAuthorityCode() throws Exception {
    long notGranted = permission("MTRD", "删除学期", "BUTTON", menu);
    bind(notGranted, resource("删除学期", "DELETE", "/terms/{termId}", "TD", "deleteTerm"));
    JsonNode body = result(call("GET", CPM_API_PERMISSIONS_URL, teacher, null, 200));
    assertEquals(Set.of("operationIds"), fields(body));
    Set<String> codes = authorityCodes(teacher);
    assertEquals(Set.of("CV", "CR", "UL"), codes);
    Set<String> me = texts(result(call("GET", CPM_ME_URL, teacher, null, 200)).get("permissions"));
    assertTrue(me.containsAll(codes), "与 /auth/me 返回的后端权限码一致");
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-51 没有可调用接口时为空数组；同一权限码的多个接口只列一次，最后一个启用的接口停用后该码消失；应用停用后为空")
  protected void FR51_emptySharedAndLastActiveResource() throws Exception {
    assertEquals(Set.of(), authorityCodes(outsider));
    long first = resourceId("CR");
    long second = resource("复核课程", "PUT", "/courses/{courseId}/review", "CR", "recheckCourse");
    bind(button, second);
    assertEquals(Set.of("CV", "CR", "UL"), authorityCodes(teacher));
    call("PUT", url(RESOURCE_STATUS_URL, first), admin, Map.of("active", false), 200);
    assertEquals(Set.of("CV", "CR", "UL"), authorityCodes(teacher));
    call("PUT", url(RESOURCE_STATUS_URL, second), admin, Map.of("active", false), 200);
    assertEquals(Set.of("CV", "UL"), authorityCodes(teacher));
    call("PUT", url(SYSTEM_STATUS_URL, cpm), admin, Map.of("enabled", false), 200);
    assertEquals(Set.of(), authorityCodes(teacher));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-51 没有令牌、用控制台令牌、或令牌不包含该应用时返回 401；退出后旧令牌返回 401")
  protected void FR51_requiresTokenOfThisApplication() throws Exception {
    call("GET", CPM_API_PERMISSIONS_URL, null, null, 401);
    call("GET", CPM_API_PERMISSIONS_URL, admin, null, 401);
    call("GET", url(APP_API_PERMISSIONS_URL, "oa"), teacher, null, 401);
    String session = appLogin("SG000001", List.of(CPM));
    call("POST", CPM_LOGOUT_URL, session, null, 204);
    call("GET", CPM_API_PERMISSIONS_URL, session, null, 401);
  }

}
