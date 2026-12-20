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
    // 库中时间按 UTC 存储（hibernate.jdbc.time_zone=UTC），直接写库时同样按 UTC 写入。
    db.update(
        "update sys_user set expires_at=? where id=?",
        java.time.LocalDateTime.ofInstant(Instant.now().minusSeconds(1), java.time.ZoneOffset.UTC),
        external);
    call(
        "POST", LOGIN_URL, null, Map.of("username", "external", "password", PASSWORD), 401);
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
