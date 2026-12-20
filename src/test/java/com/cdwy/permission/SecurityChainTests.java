package com.cdwy.permission;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.service.auth.AdminBootstrapService;
import com.cdwy.permission.service.port.auth.AuthenticationUseCase;
import com.cdwy.permission.service.port.error.AuthenticationFailedException;
import com.cdwy.permission.service.port.error.ForbiddenException;
import com.cdwy.permission.service.port.rbac.AuthorizationUseCase;
import com.cdwy.permission.support.RequestTransactionBoundary;
import com.cdwy.permission.support.TestDatabase;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * NFR-01、NFR-07、NFR-11、FR-37、FR-38：接口的认证与授权在 Spring Security 过滤链中完成。
 *
 * <ul>
 *   <li>401、403 与控制器抛出同类异常时一致：错误体 {@code {code, message}}，消息就是令牌校验或授权用例给出的原因，响应不缓存；
 *   <li>两个登录接口不检查令牌；/api 下没有对应接口的路径返回统一的 404；/api 以外的路径不需要令牌；
 *   <li>跨域预检不需要令牌，跨域请求认证失败时浏览器仍能读到 401；
 *   <li>认证通过后日志带操作人。
 * </ul>
 *
 * <p>测试数据：首次管理员 admin，以及没有任何授权的普通用户 member。
 */
@ActiveProfiles("test")
@Transactional
@Import(RequestTransactionBoundary.class)
@SpringBootTest(
    properties = {
      "permission.jwt.secret=" + SecurityChainTests.SIGNING_SECRET,
      "permission.cors.allowed-origins=" + SecurityChainTests.COURSE_ORIGIN
    })
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SecurityChainTests {
  static final String SIGNING_SECRET = "first-review-integration-signing-secret-32-bytes";
  static final String COURSE_ORIGIN = "http://course.example";
  static final String PASSWORD = "Review-2026!";
  static final String CPM = "course-project-management";
  private static final String APP_LOGIN_URL = "/api/apps/{systemCode}/auth/login";
  private static final String APP_ME_URL = "/api/apps/{systemCode}/auth/me";
  private static final String DEMO_COURSES_URL = "/api/demo/courses";
  private static final String LOGIN_URL = "/api/auth/login";
  private static final String ME_URL = "/api/me";
  private static final String REGISTRY_PAGE_URL = "/access-registry/index.html";
  private static final String UNKNOWN_URL = "/api/no-such-endpoint";
  private static final String UNKNOWN_CHILD_URL = "/api/users/{id}/no-such-child";
  private static final String UNREGISTERED_URL = "/api/test/unregistered";
  private static final String USERS_URL = "/api/users";
  private static final String USER_STATUS_URL = "/api/users/{id}/status";

  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;
  @Autowired JdbcTemplate db;
  @Autowired AdminBootstrapService bootstrap;
  @Autowired AuthenticationUseCase authentication;
  @Autowired AuthorizationUseCase authorization;

  String admin, member;
  long adminId, memberId;

  @BeforeEach
  void fixture() throws Exception {
    TestDatabase.clear(db);
    bootstrap.initialize("admin", PASSWORD);
    admin = login("admin");
    adminId = db.queryForObject("select user_id from sys_account where username = 'admin'", Long.class);
    MvcResult created =
        call(
                HttpMethod.POST,
                USERS_URL,
                bearer(admin),
                Map.of("username", "member", "displayName", "普通成员", "password", PASSWORD))
            .andExpect(status().isCreated())
            .andReturn();
    memberId = body(created).get("id").asLong();
    member = login("member");
  }

  @Test
  @Tag("异常")
  @DisplayName("NFR-01 缺少令牌、非 Bearer、签名被改、令牌面向其他系统、账号已停用都返回 401，消息与令牌校验用例给出的原因一致，响应不缓存")
  void NFR01_rejectedCredentialsCarryUseCaseReason() throws Exception {
    String foreign = forge(adminId, version(adminId), List.of(CPM));
    String tampered = admin.substring(0, admin.length() - 4) + (admin.endsWith("AAAA") ? "BBBB" : "AAAA");
    List<String> headers =
        Arrays.asList(null, "Basic YWRtaW46eA==", bearer(tampered), bearer(foreign));
    for (String header : headers)
      expectUnauthorized(call(HttpMethod.GET, USERS_URL, header, null), header, "rbac");
    call(HttpMethod.PUT, url(USER_STATUS_URL, memberId), bearer(admin), Map.of("enabled", false))
        .andExpect(status().isOk());
    expectUnauthorized(call(HttpMethod.GET, ME_URL, bearer(member), null), bearer(member), "rbac");
  }

  @Test
  @Tag("边界值")
  @DisplayName("NFR-01 令牌的目标系统须包含被调用的系统：同时面向 rbac 与课程系统的令牌可用于控制台，只面向课程系统的不行，控制台令牌不能调用接入应用接口")
  void NFR01_tokenMustTargetCalledSystem() throws Exception {
    long version = version(adminId);
    call(HttpMethod.GET, ME_URL, bearer(forge(adminId, version, List.of(CPM, "rbac"))), null)
        .andExpect(status().isOk());
    String courseOnly = bearer(forge(adminId, version, List.of(CPM)));
    expectUnauthorized(call(HttpMethod.GET, ME_URL, courseOnly, null), courseOnly, "rbac");
    expectUnauthorized(
        call(HttpMethod.GET, url(APP_ME_URL, CPM), bearer(admin), null), bearer(admin), CPM);
  }

  @Test
  @Tag("异常")
  @DisplayName("NFR-01 FR-38 已登录但无权、管理员调用未注册为 API 资源的接口、接口未登记访问规则都返回 403，消息与授权用例给出的原因一致")
  void NFR01_forbiddenCarriesUseCaseReason() throws Exception {
    expectForbidden(
        call(HttpMethod.GET, USERS_URL, bearer(member), null),
        reason(() -> authorization.requireApi(memberId, "rbac", "GET", USERS_URL)));
    expectForbidden(
        call(HttpMethod.GET, DEMO_COURSES_URL, bearer(admin), null),
        reason(() -> authorization.requireApi(adminId, "course", "GET", DEMO_COURSES_URL)));
    expectForbidden(call(HttpMethod.GET, UNREGISTERED_URL, bearer(admin), null), "此接口未登记访问规则");
  }

  @Test
  @Tag("边界值")
  @DisplayName("NFR-07 /api 下没有对应接口的路径：未登录与已登录都返回统一的 404 错误体；携带无效令牌时先按凭证返回 401")
  void NFR07_unknownApiPathReturnsUnifiedNotFound() throws Exception {
    JsonNode anonymous = expectNotFound(call(HttpMethod.GET, UNKNOWN_URL, null, null));
    JsonNode signedIn = expectNotFound(call(HttpMethod.GET, UNKNOWN_URL, bearer(admin), null));
    expectNotFound(call(HttpMethod.GET, url(UNKNOWN_CHILD_URL, memberId), bearer(admin), null));
    assertEquals(anonymous, signedIn);
    assertFalse(anonymous.get("message").asString().isBlank());
    String invalid = bearer("not-a-token");
    expectUnauthorized(call(HttpMethod.GET, UNKNOWN_URL, invalid, null), invalid, "rbac");
  }

  @Test
  @Tag("边界值")
  @DisplayName("NFR-01 两个登录接口不检查 Authorization 头：携带无效令牌照常登录或进入参数校验")
  void NFR01_loginEndpointsIgnoreAuthorizationHeader() throws Exception {
    MvcResult console =
        call(
                HttpMethod.POST,
                LOGIN_URL,
                bearer("not-a-token"),
                Map.of("username", "admin", "password", PASSWORD))
            .andExpect(status().isOk())
            .andReturn();
    assertFalse(body(console).get("accessToken").asString().isBlank());
    MvcResult app =
        call(HttpMethod.POST, url(APP_LOGIN_URL, CPM), bearer("not-a-token"), Map.of())
            .andExpect(status().isBadRequest())
            .andReturn();
    assertEquals("BAD_REQUEST", body(app).get("code").asString());
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-37 跨域预检不需要令牌；跨域请求未登录时返回 401 并带跨域响应头，课程前端能读到错误")
  void FR37_preflightNeedsNoTokenAndFailuresStayReadable() throws Exception {
    mvc.perform(
            options(url(APP_ME_URL, CPM))
                .header(HttpHeaders.ORIGIN, COURSE_ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, COURSE_ORIGIN));
    MvcResult denied =
        mvc.perform(get(url(APP_ME_URL, CPM)).header(HttpHeaders.ORIGIN, COURSE_ORIGIN))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, COURSE_ORIGIN))
            .andReturn();
    assertEquals("UNAUTHORIZED", body(denied).get("code").asString());
  }

  @Test
  @Tag("等价类")
  @DisplayName("NFR-01 /api 以外的路径（前端页面）不需要令牌，也不检查 Authorization 头")
  void NFR01_nonApiPathsArePublic() throws Exception {
    mvc.perform(get(REGISTRY_PAGE_URL)).andExpect(status().isOk());
    mvc.perform(get(REGISTRY_PAGE_URL).header(HttpHeaders.AUTHORIZATION, bearer("not-a-token")))
        .andExpect(status().isOk());
  }

  @Test
  @Tag("等价类")
  @DisplayName("NFR-11 认证通过的请求日志带操作人 ID，认证失败的请求不带")
  void NFR11_requestLogCarriesAuthenticatedUser(CapturedOutput output) throws Exception {
    call(HttpMethod.GET, ME_URL, bearer(admin), null).andExpect(status().isOk());
    call(HttpMethod.GET, USERS_URL, null, null).andExpect(status().isUnauthorized());
    assertTrue(logLine(output, "请求结束 GET /api/me 状态=200").contains("[user=" + adminId + "]"));
    assertTrue(logLine(output, "请求结束 GET /api/users 状态=401").contains("[user=-]"));
  }

  /** 401：统一错误体，消息与令牌校验用例对同一请求头、同一目标系统给出的原因一致，响应不缓存。 */
  void expectUnauthorized(ResultActions response, String header, String audience)
      throws Exception {
    String expected =
        assertThrows(
                AuthenticationFailedException.class,
                () -> authentication.resolve(header, audience))
            .getMessage();
    JsonNode error =
        body(
            response
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn());
    assertEquals("UNAUTHORIZED", error.get("code").asString());
    assertEquals(expected, error.get("message").asString());
  }

  /** 403：统一错误体，消息为授权给出的原因，响应不缓存。 */
  void expectForbidden(ResultActions response, String message) throws Exception {
    JsonNode error =
        body(
            response
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn());
    assertEquals("FORBIDDEN", error.get("code").asString());
    assertEquals(message, error.get("message").asString());
  }

  /** 404：统一错误体，响应不缓存。 */
  JsonNode expectNotFound(ResultActions response) throws Exception {
    JsonNode error =
        body(
            response
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn());
    assertEquals("NOT_FOUND", error.get("code").asString());
    return error;
  }

  /** 授权用例拒绝时给出的原因。 */
  static String reason(Runnable check) {
    return assertThrows(ForbiddenException.class, check::run).getMessage();
  }

  /** 捕获的输出中包含指定内容的那一行。 */
  static String logLine(CapturedOutput output, String content) {
    return output.getOut().lines().filter(line -> line.contains(content)).findFirst().orElseThrow();
  }

  long version(long user) {
    return db.queryForObject(
        "select credential_version from sys_user where id = ?", Long.class, user);
  }

  /** 用测试密钥签发令牌：标识与凭证版本取自账号，目标系统按需指定。 */
  static String forge(long user, long version, List<String> audience) {
    Instant now = Instant.now();
    return io.jsonwebtoken.Jwts.builder()
        .subject(Long.toString(user))
        .audience()
        .add(audience)
        .and()
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plusSeconds(600)))
        .claim("cv", version)
        .signWith(
            io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                SIGNING_SECRET.getBytes(StandardCharsets.UTF_8)))
        .compact();
  }

  static String bearer(String token) {
    return "Bearer " + token;
  }

  ResultActions call(HttpMethod method, String path, String authorization, Object body)
      throws Exception {
    MockHttpServletRequestBuilder request =
        request(method, path).contentType(MediaType.APPLICATION_JSON);
    if (authorization != null) request.header(HttpHeaders.AUTHORIZATION, authorization);
    if (body != null) request.content(json.writeValueAsString(body));
    return mvc.perform(request);
  }

  JsonNode body(MvcResult result) throws Exception {
    return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
  }

  String login(String username) throws Exception {
    return body(
            call(
                    HttpMethod.POST,
                    LOGIN_URL,
                    null,
                    Map.of("username", username, "password", PASSWORD))
                .andExpect(status().isOk())
                .andReturn())
        .get("accessToken")
        .asString();
  }
}
