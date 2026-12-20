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

/** FR-31 接入应用登录 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr31AppLoginTests extends IdentityTestSupport {
  /** FR-31：接入应用登录时，令牌目标 systems 必须包含当前应用，且每个目标都已登记。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-31 接入应用登录：systems 不含当前应用 LOGIN_TARGET_NOT_IN_SYSTEMS，含未登记应用 LOGIN_SYSTEM_UNKNOWN")
  protected void FR31_applicationLoginTargets() throws Exception {
    expectError(
        HttpMethod.POST,
        APP_LOGIN_URL,
        null,
        Map.of("username", "SG000001", "password", PASSWORD, "systems", List.of("oa")),
        400,
        "LOGIN_TARGET_NOT_IN_SYSTEMS",
        CPM);
    expectError(
        HttpMethod.POST,
        APP_LOGIN_URL,
        null,
        Map.of("username", "SG000001", "password", PASSWORD, "systems", List.of(CPM, "nowhere")),
        400,
        "LOGIN_SYSTEM_UNKNOWN",
        CPM);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-31 登录不需要令牌，响应只有 accessToken、tokenType、expiresIn")
  protected void FR31_loginReturnsTokenContract() throws Exception {
    JsonNode token =
        result(
            call(
                "POST",
                CPM_LOGIN_URL,
                null,
                Map.of("username", "SG000001", "password", PASSWORD, "systems", List.of(CPM)),
                200));
    assertEquals(Set.of("accessToken", "tokenType", "expiresIn"), fields(token));
    assertEquals("Bearer", token.get("tokenType").asString());
    assertTrue(token.get("expiresIn").asLong() > 0);
    assertEquals(3, token.get("accessToken").asString().split("\\.").length);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-31 密码错误 401 UNAUTHORIZED；systems 缺当前应用、含未登记应用、为空或请求多出字段都 400")
  protected void FR31_loginRejectsBadCredentialsAndSystems() throws Exception {
    JsonNode wrong =
        result(
            call(
                "POST",
                CPM_LOGIN_URL,
                null,
                Map.of("username", "SG000001", "password", "wrong", "systems", List.of(CPM)),
                401));
    assertEquals("UNAUTHORIZED", wrong.get("code").asString());
    assertFalse(wrong.get("message").asString().isBlank());
    JsonNode missing =
        result(
            call(
                "POST",
                CPM_LOGIN_URL,
                null,
                Map.of("username", "SG000001", "password", PASSWORD, "systems", List.of("oa")),
                400));
    assertEquals("LOGIN_TARGET_NOT_IN_SYSTEMS", missing.get("code").asString());
    call(
        "POST",
        CPM_LOGIN_URL,
        null,
        Map.of("username", "SG000001", "password", PASSWORD, "systems", List.of(CPM, "nowhere")),
        400);
    call(
        "POST",
        CPM_LOGIN_URL,
        null,
        Map.of("username", "SG000001", "password", PASSWORD, "systems", List.of()),
        400);
    call(
        "POST",
        CPM_LOGIN_URL,
        null,
        Map.of("username", "SG000001", "password", PASSWORD, "systems", List.of(CPM), "extra", 1),
        400);
  }

  @Test
  @Tag("等价类")
  @Tag("异常")
  @DisplayName("FR-31 令牌只能用于 aud 中的系统：课程令牌不能调控制台，控制台令牌不能调课程身份接口")
  protected void FR31_tokenAudienceIsEnforced() throws Exception {
    call("GET", ME_URL, teacher, null, 401);
    call("GET", CPM_ME_URL, login("SG000001", PASSWORD), null, 401);
    call("GET", url(APP_ME_URL, "oa"), teacher, null, 401);
    String both = appLogin("SG000001", List.of(CPM, "oa"));
    assertEquals(
        Set.of("OA-HOME"),
        texts(result(call("GET", url(APP_ME_URL, "oa"), both, null, 200)).get("permissions")));
    call("GET", CPM_ME_URL, both, null, 200);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-31 接入应用登录：登录名 128 个字符、密码 256 个字符以内按账号校验返回 401，各超出一位返回 400；systems 只含当前应用即可登录")
  protected void FR31_loginFieldBoundaries() throws Exception {
    call("POST", CPM_LOGIN_URL, null, Map.of("username", "u".repeat(128), "password", PASSWORD, "systems", List.of(CPM)), 401);
    call("POST", CPM_LOGIN_URL, null, Map.of("username", "u".repeat(129), "password", PASSWORD, "systems", List.of(CPM)), 400);
    call("POST", CPM_LOGIN_URL, null, Map.of("username", "SG000001", "password", "p".repeat(256), "systems", List.of(CPM)), 401);
    call("POST", CPM_LOGIN_URL, null, Map.of("username", "SG000001", "password", "p".repeat(257), "systems", List.of(CPM)), 400);
    call("GET", CPM_ME_URL, appLogin("SG000001", List.of(CPM)), null, 200);
  }

}
