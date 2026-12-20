package com.cdwy.permission;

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

/** NFR-01、NFR-02、NFR-03、NFR-05、NFR-07 跨功能非功能需求与通用错误契约测试（结构化路线）。 */
public class NfrContractTests extends ConsoleTestSupport {
  @Test
  @Tag("异常")
  @DisplayName("NFR-01 错误凭证、缺少或畸形令牌、过期或伪造令牌一律返回 401")
  protected void NFR01_badCredentialsMissingMalformedExpiredAndForgedTokensReturn401() throws Exception {
    call("POST", LOGIN_URL, null, Map.of("username", "worker", "password", "wrong"), 401);
    call("POST", LOGIN_URL, null, Map.of("username", "missing", "password", PASSWORD), 401);
    call("GET", ME_URL, null, null, 401);
    call("GET", ME_URL, "not-a-jwt", null, 401);
    javax.crypto.SecretKey key =
        Keys.hmacShaKeyFor(
            "first-review-integration-signing-secret-32-bytes".getBytes(StandardCharsets.UTF_8));
    String expired =
        Jwts.builder()
            .subject("" + user)
            .claim("cv", 0)
            .issuedAt(Date.from(Instant.now().minusSeconds(60)))
            .expiration(Date.from(Instant.now().minusSeconds(1)))
            .signWith(key)
            .compact();
    call("GET", ME_URL, expired, null, 401);
    String forged =
        Jwts.builder()
            .subject("" + user)
            .claim("cv", 0)
            .issuedAt(new Date())
            .expiration(Date.from(Instant.now().plusSeconds(60)))
            .signWith(Jwts.SIG.HS256.key().build())
            .compact();
    call("GET", ME_URL, forged, null, 401);
  }
  @Test
  @Tag("异常")
  @DisplayName("NFR-02 响应不含密码摘要与凭证版本，请求也不能夹带管理员身份")
  protected void NFR02_loginResponseCannotExposePasswordOrCredentialVersionOrAdminAssignment() throws Exception {
    String body =
        call(
                "POST",
                LOGIN_URL,
                null,
                Map.of("username", "worker", "password", PASSWORD),
                200)
            .getResponse()
            .getContentAsString();
    assertFalse(body.contains("passwordHash"));
    assertFalse(body.contains("credentialVersion"));
    call(
        "POST",
        USERS_URL,
        admin,
        Map.of(
            "username",
            "escalate",
            "displayName",
            "不能提权",
            "password",
            PASSWORD,
            "administrator",
            true),
        400);
  }
  @Test
  @Tag("异常")
  @DisplayName("NFR-01 普通用户不能调用管理接口，管理员也不会自动获得业务接口权限")
  protected void NFR01_ordinaryUsersCannotManageAndAdministratorHasNoAutomaticBusinessGrant() throws Exception {
    call("GET", USERS_URL, employee, null, 403);
    call("POST", ROLES_URL, employee, Map.of("code", "hack", "name", "不能创建"), 403);
    call("GET", DEMO_COURSES_URL, admin, null, 403);
  }
  @Test
  @Tag("异常")
  @DisplayName("NFR-01 初始化不能把普通账号提升为管理员，已删除的接口不再注册")
  protected void NFR01_initializationCannotEscalateOrdinaryUserAndRemovedEndpointsAreNotRegistered() {
    assertThrows(IllegalStateException.class, () -> bootstrap.initialize("worker", PASSWORD));
    List<String> registered =
        routes.getHandlerMethods().keySet().stream()
            .flatMap(r -> r.getPatternValues().stream())
            .toList();
    for (String old :
        List.of(
            "imports/departments",
            "imports/users",
            "imports/permissions",
            "reviews",
            "sessions",
            "approvals",
            "integration",
            "oidc",
            "refresh",
            "offline")) assertTrue(registered.stream().noneMatch(p -> p.contains(old)), old);
    assertFalse(context.containsBean("loginSessionRepository"));
  }
  @Test
  @Tag("等价类")
  @DisplayName("NFR-05 导出实际路由与 MySQL 库结构，供需求追踪文档生成")
  protected void NFR05_exportOpenApiInputsRoutesAndActualSchemaForDocumentation() throws Exception {
    Map<String, List<Map<String, Object>>> schemas = new LinkedHashMap<>();
    for (String table :
        db.queryForList(
            "select table_name from information_schema.tables where table_schema = database()"
                + " and table_type = 'BASE TABLE' order by table_name",
            String.class))
      schemas.put(
          table,
          db.queryForList(
              "select column_name as COLUMN_NAME, data_type as DATA_TYPE, is_nullable as"
                  + " IS_NULLABLE from information_schema.columns where table_schema = database()"
                  + " and table_name = ? order by ordinal_position",
              table));
    List<Map<String, Object>> exported =
        routes.getHandlerMethods().entrySet().stream()
            .filter(
                e ->
                    e.getValue()
                        .getBeanType()
                        .getPackageName()
                        .startsWith("com.cdwy.permission.controller"))
            .flatMap(
                e ->
                    e.getKey().getPatternValues().stream()
                        .map(
                            p ->
                                Map.of(
                                    "path",
                                    p,
                                    "methods",
                                    e.getKey().getMethodsCondition().getMethods().stream()
                                        .map(Enum::name)
                                        .toList(),
                                    "controller",
                                    e.getValue().getBeanType().getSimpleName(),
                                    "method",
                                    e.getValue().getMethod().getName())))
            .toList();
    java.nio.file.Path out = java.nio.file.Path.of("target/first-review");
    java.nio.file.Files.createDirectories(out);
    java.nio.file.Files.writeString(
        out.resolve("schema.json"),
        json.writerWithDefaultPrettyPrinter().writeValueAsString(schemas));
    java.nio.file.Files.writeString(
        out.resolve("routes.json"),
        json.writerWithDefaultPrettyPrinter().writeValueAsString(exported));
  }
  @Test
  @Tag("等价类")
  @DisplayName("NFR-01 用测试密钥按签发规则构造的令牌可以通过校验（作为下一组异常用例的对照）")
  protected void NFR01_wellFormedTokenIsAccepted() throws Exception {
    Instant now = Instant.now();
    call("GET", ME_URL, forge(user, 0L, List.of("rbac"), now, now.plusSeconds(600)), null, 200);
  }
  @Test
  @Tag("异常")
  @DisplayName("NFR-01 签名正确但字段不合规的令牌一律 401：缺凭证版本、缺目标系统、签发时间在未来、缺签发时间、用户标识为 0 或不是数字")
  protected void NFR01_signedTokensWithInvalidClaimsAreRejected() throws Exception {
    Instant now = Instant.now();
    Instant later = now.plusSeconds(600);
    call("GET", ME_URL, forge(user, null, List.of("rbac"), now, later), null, 401);
    call("GET", ME_URL, forge(user, 0L, null, now, later), null, 401);
    call("GET", ME_URL, forge(user, 0L, List.of("rbac"), now.plusSeconds(300), later), null, 401);
    call("GET", ME_URL, forge(user, 0L, List.of("rbac"), null, later), null, 401);
    call("GET", ME_URL, forge(0L, 0L, List.of("rbac"), now, later), null, 401);
    call("GET", ME_URL, forge("abc", 0L, List.of("rbac"), now, later), null, 401);
    call("GET", ME_URL, forge(user, 1L, List.of("rbac"), now, later), null, 401);
  }
  /** NFR-01：未登录、凭证错误与越权分别返回 UNAUTHORIZED、FORBIDDEN。 */
  @Test
  @Tag("异常")
  @DisplayName("NFR-01 未登录或凭证错误返回 UNAUTHORIZED，普通用户调用管理接口返回 FORBIDDEN")
  protected void NFR01_authenticationAndAuthorizationCodes() throws Exception {
    expectError(HttpMethod.GET, USERS_URL, null, null, 401, "UNAUTHORIZED");
    expectError(
        HttpMethod.POST,
        LOGIN_URL,
        null,
        Map.of("username", "worker", "password", "Wrong-2026!"),
        401,
        "UNAUTHORIZED");
    expectError(HttpMethod.GET, USERS_URL, workerToken, null, 403, "FORBIDDEN");
  }
  /** NFR-07：请求格式问题在 API 层拦截，统一返回 BAD_REQUEST，不进入业务层。 */
  @Test
  @Tag("异常")
  @DisplayName("NFR-07 字段校验失败、JSON 无法解析、未知字段、参数越界或类型不符都返回 BAD_REQUEST")
  protected void NFR07_malformedRequestsReturnBadRequest() throws Exception {
    expectError(HttpMethod.POST, ROLES_URL, admin, Map.of("code", "Bad Code", "name", "x"), 400, "BAD_REQUEST");
    expectError(
        HttpMethod.PUT, ROLE_URL, admin, Map.of("name", "教师", "enabled", false), 400, "BAD_REQUEST", role);
    assertBadRequest(authorized(request(HttpMethod.POST, ROLES_URL)).content("{"));
    assertBadRequest(authorized(request(HttpMethod.GET, USERS_URL)).param("page", "0"));
    assertBadRequest(authorized(request(HttpMethod.GET, USERS_URL)).param("pageSize", "101"));
    assertBadRequest(authorized(request(HttpMethod.GET, USERS_URL)).param("pageSize", "abc"));
  }
  /** NFR-03：并发写入漏过业务检查时，由数据库唯一约束兜底，并翻译为 409 DATA_CONFLICT。 */
  @Test
  @Tag("异常")
  @DisplayName("NFR-03 业务检查之外的唯一约束冲突由数据库拦截，统一翻译为 DATA_CONFLICT")
  protected void NFR03_uniqueViolationFallsBackToDataConflict() {
    Role duplicate = new Role();
    duplicate.setCode("teacher");
    duplicate.setName("并发写入的同编码角色");
    DataIntegrityViolationException error =
        assertThrows(DataIntegrityViolationException.class, () -> roles.saveAndFlush(duplicate));
    ResponseEntity<Map<String, String>> response = new ApiExceptionHandler().constraint(error);
    assertEquals(409, response.getStatusCode().value());
    assertEquals("DATA_CONFLICT", response.getBody().get("code"));
  }
  /** NFR-07：所有按 id 操作的接口，id 不存在时返回 404 和对应对象的业务码；两个 id 的接口分别覆盖。 */
  @Test
  @Tag("异常")
  @DisplayName("NFR-07 所有按 id 操作的接口对不存在的 id 返回 404 与对应的 *_NOT_FOUND 业务码")
  protected void NFR07_everyByIdEndpointRejectsMissingIds() {
    Map<String, Object> userUpdate = Map.of("displayName", "不存在", "personType", "EMPLOYEE");
    Map<String, Object> rename = Map.of("name", "不存在");
    Map<String, Object> enabled = Map.of("enabled", true);
    Map<String, Object> active = Map.of("active", true);
    List<Executable> checks = new ArrayList<>();
    missing(checks, HttpMethod.GET, USER_URL, null, "USER_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, USER_URL, userUpdate, "USER_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.DELETE, USER_URL, null, "USER_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, USER_STATUS_URL, enabled, "USER_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, USER_PASSWORD_URL, Map.of("password", PASSWORD), "USER_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.GET, USER_ROLES_URL, null, "USER_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.GET, USER_ORIGINS_URL, null, "USER_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, USER_ROLE_URL, null, "USER_NOT_FOUND", MISSING, role);
    missing(checks, HttpMethod.PUT, USER_ROLE_URL, null, "ROLE_NOT_FOUND", worker, MISSING);
    missing(checks, HttpMethod.DELETE, USER_ROLE_URL, null, "USER_NOT_FOUND", MISSING, role);
    missing(checks, HttpMethod.DELETE, USER_ROLE_URL, null, "ROLE_NOT_FOUND", worker, MISSING);
    missing(checks, HttpMethod.PUT, DEPARTMENT_URL, rename, "DEPARTMENT_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.DELETE, DEPARTMENT_URL, null, "DEPARTMENT_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, SYSTEM_URL, rename, "SYSTEM_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.DELETE, SYSTEM_URL, null, "SYSTEM_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, SYSTEM_STATUS_URL, enabled, "SYSTEM_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, ROLE_URL, rename, "ROLE_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.DELETE, ROLE_URL, null, "ROLE_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, ROLE_STATUS_URL, enabled, "ROLE_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.GET, ROLE_PERMISSIONS_URL, null, "ROLE_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.GET, ROLE_EFFECTIVE_URL, null, "ROLE_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, ROLE_PERMISSION_URL, null, "ROLE_NOT_FOUND", MISSING, menu);
    missing(checks, HttpMethod.PUT, ROLE_PERMISSION_URL, null, "PERMISSION_NOT_FOUND", role, MISSING);
    missing(checks, HttpMethod.DELETE, ROLE_PERMISSION_URL, null, "ROLE_NOT_FOUND", MISSING, menu);
    missing(checks, HttpMethod.DELETE, ROLE_PERMISSION_URL, null, "PERMISSION_NOT_FOUND", role, MISSING);
    missing(checks, HttpMethod.PUT, ROLE_INHERIT_URL, null, "ROLE_NOT_FOUND", MISSING, role);
    missing(checks, HttpMethod.PUT, ROLE_INHERIT_URL, null, "ROLE_NOT_FOUND", role, MISSING);
    missing(checks, HttpMethod.DELETE, ROLE_INHERIT_URL, null, "ROLE_NOT_FOUND", MISSING, role);
    missing(checks, HttpMethod.DELETE, ROLE_INHERIT_URL, null, "ROLE_NOT_FOUND", role, MISSING);
    missing(
        checks,
        HttpMethod.PUT,
        PERMISSION_URL,
        Map.of("name", "不存在", "type", "MENU", "menuPath", "/missing"),
        "PERMISSION_NOT_FOUND",
        MISSING);
    missing(checks, HttpMethod.DELETE, PERMISSION_URL, null, "PERMISSION_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, PERMISSION_STATUS_URL, active, "PERMISSION_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.GET, PERMISSION_RESOURCES_URL, null, "PERMISSION_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, PERMISSION_RESOURCE_URL, null, "PERMISSION_NOT_FOUND", MISSING, resource);
    missing(checks, HttpMethod.PUT, PERMISSION_RESOURCE_URL, null, "API_RESOURCE_NOT_FOUND", menu, MISSING);
    missing(checks, HttpMethod.DELETE, PERMISSION_RESOURCE_URL, null, "PERMISSION_NOT_FOUND", MISSING, resource);
    missing(checks, HttpMethod.DELETE, PERMISSION_RESOURCE_URL, null, "API_RESOURCE_NOT_FOUND", menu, MISSING);
    missing(checks, HttpMethod.PUT, RESOURCE_URL, rename, "API_RESOURCE_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.DELETE, RESOURCE_URL, null, "API_RESOURCE_NOT_FOUND", MISSING);
    missing(checks, HttpMethod.PUT, RESOURCE_STATUS_URL, active, "API_RESOURCE_NOT_FOUND", MISSING);
    assertAll(checks);
  }
}
