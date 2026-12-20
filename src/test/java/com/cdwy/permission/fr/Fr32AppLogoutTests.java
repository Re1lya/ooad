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

/** FR-32 接入应用退出 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr32AppLogoutTests extends IdentityTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-32 已登录用户成功退出后能重新登录")
  protected void FR32_logoutInvalidatesIssuedTokens() throws Exception {
    MvcResult out = call("POST", CPM_LOGOUT_URL, teacher, null, 204);
    assertEquals(0, out.getResponse().getContentLength());
    call("GET", CPM_ME_URL, teacher, null, 401);
    call("POST", CPM_LOGOUT_URL, null, null, 401);
    String again = appLogin("SG000001", List.of(CPM));
    call("GET", CPM_ME_URL, again, null, 200);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-32 同一应用里有两个令牌时，用其中一个退出，另一个也失效")
  protected void FR32_logoutEndsEveryTokenOfTheApplication() throws Exception {
    String second = appLogin("SG000001", List.of(CPM));
    call("POST", CPM_LOGOUT_URL, teacher, null, 204);
    call("GET", CPM_ME_URL, second, null, 401);
  }

  /** 没有 Bearer 令牌不能调用退出接口。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-32 没有 Bearer 令牌不能调用退出接口")
  protected void FR32_anonymousLogoutIsRejected() throws Exception {
    call("POST", CPM_LOGOUT_URL, null, null, 401);
    call("GET", CPM_ME_URL, teacher, null, 200);
  }

}
