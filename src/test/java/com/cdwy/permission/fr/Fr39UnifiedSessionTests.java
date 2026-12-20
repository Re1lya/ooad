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

/** FR-39 统一会话 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr39UnifiedSessionTests extends IdentityTestSupport {
  @Test
  @Tag("异常")
  @DisplayName("FR-39 会话结束后，用旧令牌再次退出返回 401；重新登录后可以继续使用")
  protected void FR39_endedSessionCannotBeUsedAgain() throws Exception {
    call("POST", CPM_LOGOUT_URL, teacher, null, 204);
    call("POST", CPM_LOGOUT_URL, teacher, null, 401);
    call("GET", CPM_ME_URL, appLogin("SG000001", List.of(CPM)), null, 200);
  }

  @Test
  @Tag("等价类")
  @Tag("边界值")
  @DisplayName("FR-39 统一会话：管理员停用后，本人在控制台和各接入应用的令牌同时失效，重新启用也不恢复旧令牌")
  protected void FR39_disablingEndsTheSessionInEverySystem() throws Exception {
    String console = login("SG000001", PASSWORD);
    String both = appLogin("SG000001", List.of(CPM, "oa"));
    call("GET", ME_URL, console, null, 200);
    call("GET", url(APP_ME_URL, "oa"), both, null, 200);

    call("PUT", url(USER_STATUS_URL, lin), admin, Map.of("enabled", false), 200);
    call("GET", ME_URL, console, null, 401);
    call("GET", CPM_ME_URL, teacher, null, 401);
    call("GET", url(APP_ME_URL, "oa"), both, null, 401);
    call("POST", CPM_LOGIN_URL, null, appLoginBody("SG000001", List.of(CPM)), 401);

    call("PUT", url(USER_STATUS_URL, lin), admin, Map.of("enabled", true), 200);
    call("GET", CPM_ME_URL, teacher, null, 401);
    call("GET", ME_URL, console, null, 401);
    call("GET", CPM_ME_URL, appLogin("SG000001", List.of(CPM)), null, 200);
    call("GET", CPM_ME_URL, outsider, null, 200);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-39 统一会话：在任一接入应用退出，本人在控制台和其他应用的令牌一起失效")
  protected void FR39_logoutInOneApplicationEndsTheSessionEverywhere() throws Exception {
    String console = login("SG000001", PASSWORD);
    String oa = appLogin("SG000001", List.of(CPM, "oa"));
    call("POST", CPM_LOGOUT_URL, teacher, null, 204);
    call("GET", ME_URL, console, null, 401);
    call("GET", url(APP_ME_URL, "oa"), oa, null, 401);
    call("GET", CPM_ME_URL, outsider, null, 200);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-39 统一会话：管理员重置密码后各系统的旧令牌失效，旧密码不能再登录")
  protected void FR39_passwordResetEndsTheSessionEverywhere() throws Exception {
    String console = login("SG000001", PASSWORD);
    call("PUT", url(USER_PASSWORD_URL, lin), admin, Map.of("password", "Reset-Pass!2026"), 204);
    call("GET", ME_URL, console, null, 401);
    call("GET", CPM_ME_URL, teacher, null, 401);
    call("POST", CPM_LOGIN_URL, null, appLoginBody("SG000001", List.of(CPM)), 401);
    call("GET", CPM_ME_URL, appLogin("SG000001", List.of(CPM), "Reset-Pass!2026"), null, 200);
  }

}
