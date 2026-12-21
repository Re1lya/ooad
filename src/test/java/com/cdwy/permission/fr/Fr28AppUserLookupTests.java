package com.cdwy.permission.fr;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.support.*;
import java.util.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;

/** FR-28 统一身份人员查询 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr28AppUserLookupTests extends IdentityTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-28 已停用的人员仍能按工号查到姓名（员工信息同步新建的人员是停用的，课程系统要能选他们登记为教师）")
  protected void FR28_disabledPeopleCanStillBeLookedUp() throws Exception {
    long zhou = result(call("GET", url(USERS_BY_KEYWORD_URL, "SG000191"), admin, null, 200)).get("items").get(0).get("id").asLong();
    call("PUT", url(USER_STATUS_URL, zhou), admin, Map.of("enabled", false), 200);
    JsonNode found = result(call("GET", url(CPM_USER_URL, "SG000191"), teacher, null, 200));
    assertEquals("周雨桐", found.get("name").asString());
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-28 已授权用户可按统一标识查询姓名工号")
  protected void FR28_lookupUserByIdentityId() throws Exception {
    JsonNode user = result(call("GET", url(CPM_USER_URL, "SG000191"), teacher, null, 200));
    assertEquals(Set.of("userId", "no", "name"), fields(user));
    assertEquals("SG000191", user.get("userId").asString());
    assertEquals("SG000191", user.get("no").asString());
    assertEquals("周雨桐", user.get("name").asString());
    JsonNode missing = result(call("GET", url(CPM_USER_URL, "nobody"), teacher, null, 404));
    assertEquals("IDENTITY_USER_NOT_FOUND", missing.get("code").asString());
    call("GET", url(CPM_USER_URL, "SG000001"), outsider, null, 403);
    call("GET", CPM_LEGACY_IDENTITY_USER_URL, teacher, null, 404);
  }

  /** 未知统一标识返回 404，无访问授权返回 403。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-28 未知统一标识返回 404，无访问授权返回 403")
  protected void FR28_unknownIdentityAndUnauthorizedReader() throws Exception {
    JsonNode missing = result(call("GET", url(CPM_USER_URL, "nobody"), teacher, null, 404));
    assertEquals("IDENTITY_USER_NOT_FOUND", missing.get("code").asString());
    call("GET", url(CPM_USER_URL, "SG000001"), outsider, null, 403);
  }

}
