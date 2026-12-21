package com.cdwy.permission.fr;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.support.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpMethod;

/** FR-04 人员身份与有效期 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr04PersonTypeWindowTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @Tag("边界值")
  @Tag("异常")
  @DisplayName("FR-04 NFR-06 外部与临时人员共用用户实体，期限受配置上限约束，过期后不能登录")
  protected void FR04_externalAndTemporaryPeopleUseSharedUserEntityAndConfiguredValidityLimits() throws Exception {
    java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
    call(
        "POST",
        USERS_URL,
        admin,
        Map.of(
            "username",
            "external",
            "displayName",
            "外部",
            "password",
            PASSWORD,
            "personType",
            "EXTERNAL"),
        400);
    call(
        "POST",
        USERS_URL,
        admin,
        Map.of(
            "username",
            "external",
            "displayName",
            "外部",
            "password",
            PASSWORD,
            "personType",
            "EXTERNAL",
            "expiresOn",
            today.plusDays(8).toString()),
        400);
    long external =
        create(
            USERS_URL,
            Map.of(
                "username",
                "external",
                "displayName",
                "外部",
                "password",
                PASSWORD,
                "personType",
                "EXTERNAL",
                "expiresOn",
                today.plusDays(7).toString()));
    assertEquals(
        "EXTERNAL",
        result(call("GET", url(USER_URL, external), admin, null, 200))
            .get("personType")
            .asString());
    call(
        "POST",
        USERS_URL,
        admin,
        Map.of(
            "username",
            "temp",
            "displayName",
            "临时",
            "password",
            PASSWORD,
            "personType",
            "TEMPORARY",
            "expiresOn",
            today.plusDays(4).toString()),
        400);
    // 同一账号只改到期时刻：未到期可以登录，过期一秒即拒绝。
    expireAt(external, Instant.now().plusSeconds(3600));
    assertFalse(login("external", PASSWORD).isBlank());
    expireAt(external, Instant.now().minusSeconds(1));
    call(
        "POST", LOGIN_URL, null, Map.of("username", "external", "password", PASSWORD), 401);
  }

  /** 页面只能按天设期限，这里经仓储写入精确的到期时刻；实体监听器同时重算签名，登录结果只取决于是否到期。 */
  private void expireAt(long id, Instant at) {
    var row = users.findById(id).orElseThrow();
    row.setExpiresAt(at);
    users.saveAndFlush(row);
  }

  /** 合法期限内外部人员可正常登录。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-04 合法期限内外部人员可正常登录")
  protected void FR04_externalWorkerWithValidWindowCanLogIn() throws Exception {
    String expiry = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).plusDays(1).toString();
    create(USERS_URL, Map.of("username", "external-ok", "displayName", "外部人员", "personType", "EXTERNAL", "expiresOn", expiry, "password", PASSWORD));
    assertFalse(login("external-ok", PASSWORD).isBlank());
  }

  /** FR-04：正式员工不设期限；外部、临时人员必须设期限，且不超过配置的上限。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-04 人员期限不符合人员类型或超过上限时返回 ACCESS_WINDOW_INVALID")
  protected void FR04_accessWindowCodes() throws Exception {
    Map<String, Object> employee = user("employee");
    employee.put("expiresOn", LocalDate.now().plusDays(1).toString());
    expectError(HttpMethod.POST, USERS_URL, admin, employee, 400, "ACCESS_WINDOW_INVALID");
    Map<String, Object> external = user("external");
    external.put("personType", "EXTERNAL");
    expectError(HttpMethod.POST, USERS_URL, admin, external, 400, "ACCESS_WINDOW_INVALID");
    Map<String, Object> temporary = user("temporary");
    temporary.put("personType", "TEMPORARY");
    temporary.put("expiresOn", LocalDate.now().plusDays(30).toString());
    expectError(HttpMethod.POST, USERS_URL, admin, temporary, 400, "ACCESS_WINDOW_INVALID");
  }

}
