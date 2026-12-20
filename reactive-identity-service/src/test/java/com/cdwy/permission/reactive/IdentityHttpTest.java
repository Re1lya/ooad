package com.cdwy.permission.reactive;

import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.reactive.domain.RichAccount;
import com.cdwy.permission.reactive.domain.RichApplication;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

/** FR-39、FR-45 与 R5：真实隔离 MySQL、完整 HTTP 过滤链和响应式领域行为。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "RUN_REACTIVE_MYSQL_TESTS", matches = "true")
class IdentityHttpTest {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String AES = randomKey();
  private static final String HMAC = randomKey();
  private static final String JWT = randomKey();
  private static final SecretKey JWT_KEY = Keys.hmacShaKeyFor(JWT.getBytes(StandardCharsets.UTF_8));
  private static final Instant EXPIRY = Instant.parse("2099-01-01T00:00:00.123456Z");
  private static final String NAME = "集成测试人员";
  private static final String PHONE = "13900000000";
  private static final String PASSWORD_HASH = "$2a$10$fixture";

  @LocalServerPort
  int port;
  @Autowired
  DatabaseClient sql;
  @Autowired
  RichAccount accounts;
  @Autowired
  RichApplication applications;
  private WebTestClient client;
  private Object mvcProtection;
  private Method signMethod;
  private Method encryptMethod;
  private Object mvcTokenService;
  private Method issueTokenMethod;

  /** 与主工程测试共用 TEST_DB_* 环境变量，缺省值同 application-test.properties。 */
  @DynamicPropertySource
  static void configuration(DynamicPropertyRegistry properties) {
    properties.add("spring.r2dbc.url", () -> "r2dbc:mysql://" + env("TEST_DB_HOST", "127.0.0.1") + ":"
        + env("TEST_DB_PORT", "3306") + "/" + env("TEST_DB_NAME", "rbac_test") + "?sslMode=REQUIRED&serverZoneId=UTC");
    properties.add("spring.r2dbc.username", () -> env("TEST_DB_USERNAME", "rbac_test"));
    properties.add("spring.r2dbc.password", () -> System.getenv("TEST_DB_PASSWORD"));
    properties.add("permission.aes.key", () -> AES);
    properties.add("permission.hmac.key", () -> HMAC);
    properties.add("permission.jwt.secret", () -> JWT);
  }

  /** 使用主工程已编译的 Protection 产生密文和签名，避免拿模块算法给自己作证。 */
  @BeforeAll
  void initializeSchemaAndMvcCrypto() throws Exception {
    Path root = Path.of("..").toAbsolutePath().normalize();
    URLClassLoader loader = new URLClassLoader(new java.net.URL[] {root.resolve("target/classes").toUri().toURL()},
        IdentityHttpTest.class.getClassLoader());
    Class<?> protection = loader.loadClass("com.cdwy.permission.infrastructure.integrity.Protection");
    Class<?> jwtSettings = loader.loadClass("com.cdwy.permission.config.JwtSettings");
    Object settings = jwtSettings.getConstructor(String.class, long.class).newInstance(JWT, 600L);
    Class<?> jwtService = loader.loadClass("com.cdwy.permission.service.auth.JwtTokenService");
    mvcTokenService = jwtService.getConstructor(jwtSettings).newInstance(settings);
    issueTokenMethod = jwtService.getMethod("issue", Long.class, long.class, Collection.class);
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("generated-test-keys",
        Map.of("permission.aes.key", AES, "permission.hmac.key", HMAC)));
    mvcProtection = protection.getConstructor(org.springframework.core.env.Environment.class).newInstance(environment);
    signMethod = protection.getMethod("sign", Object[].class);
    encryptMethod = protection.getMethod("encrypt", String.class);
    String schema = Files.readString(root.resolve("docs/first-review/database-mysql.sql"));
    List<String> statements = Stream.of(schema.split(";"))
        .map(statement -> statement.replaceAll("(?m)^--.*$", "").trim()).filter(statement -> !statement.isEmpty()).toList();
    StepVerifier.create(Flux.fromIterable(statements).concatMap(statement -> sql.sql(statement.replaceFirst("^CREATE TABLE ", "CREATE TABLE IF NOT EXISTS ")).fetch().rowsUpdated()).then())
        .verifyComplete();
    client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
        .responseTimeout(Duration.ofSeconds(20)).build();
  }

  @BeforeEach
  void seed() throws Exception {
    List<String> commands = new ArrayList<>();
    for (String table : List.of("sys_rbac_member", "sys_rbac_constraint", "sys_audit_log", "permission_api",
        "sys_role_hierarchy", "sys_role_permission", "sys_user_role", "api_resource")) commands.add("DELETE FROM " + table);
    commands.add("DELETE FROM sys_permission WHERE parent_id IS NOT NULL");
    for (String table : List.of("sys_permission",
        "sys_account", "sys_user", "sys_role", "biz_system")) commands.add("DELETE FROM " + table);
    commands.add("DELETE FROM sys_department WHERE parent_id IS NOT NULL");
    commands.add("DELETE FROM sys_department");
    commands.add("INSERT INTO biz_system(id,code,name) VALUES(1,'course','课程'),(2,'rbac','权限控制台')");
    commands.add("INSERT INTO sys_department(id,name,code) VALUES(1,'总部','A'),(3,'含%下划_线!','B')");
    commands.add("INSERT INTO sys_department(id,name,code,parent_id) VALUES(2,'研发部门','A1',1)");
    commands.add("INSERT INTO sys_role(id,code,name,enabled) VALUES(1,'senior','高级角色',1),(2,'reader','读者',1),(3,'disabled','停用角色',0),(4,'rbac-admin','管理员',1)");
    commands.add("INSERT INTO sys_role_hierarchy(id,senior_role_id,inherited_role_id) VALUES(1,1,2),(2,1,3),(3,1,4)");
    commands.add("INSERT INTO sys_permission(id,system_id,code,name,type,menu_path) VALUES(1,1,'course.root','根菜单','MENU','/course')");
    commands.add("INSERT INTO sys_permission(id,system_id,code,name,type,parent_id) VALUES(2,1,'course.read','读按钮','BUTTON',1)");
    commands.add("INSERT INTO sys_permission(id,system_id,code,name,type) VALUES(3,2,'rbac.home','控制台','MENU')");
    commands.add("INSERT INTO api_resource(id,system_id,name,code,operation_id,method,path,active) VALUES"
        + "(1,1,'目录','directory.read','listDepartments','GET','/auth/departments',1),"
        + "(2,1,'停用操作','shared.read','disabledOperation','GET','/disabled',0),"
        + "(3,1,'共享操作','shared.read','sharedOperation','GET','/shared',1)");
    commands.add("INSERT INTO permission_api(id,permission_id,resource_id) VALUES(1,2,1),(2,2,2),(3,2,3)");
    StepVerifier.create(Flux.fromIterable(commands).concatMap(statement -> sql.sql(statement).fetch().rowsUpdated()).then()).verifyComplete();
    saveAccount(true, 7, EXPIRY, PASSWORD_HASH);
    execute(sql.sql("INSERT INTO sys_user_role(id,user_id,role_id,signature) VALUES(1,1,1,:signature)")
        .bind("signature", sign("sys_user_role", 1L, 1L, 1L)));
    execute(sql.sql("INSERT INTO sys_role_permission(id,role_id,permission_id,signature) VALUES(1,2,2,:signature)")
        .bind("signature", sign("sys_role_permission", 1L, 2L, 2L)));
  }

  @Test
  void fr39MissingBearerReturnsExistingUnauthorizedContract() {
    client.get().uri("/api/me/menu").exchange().expectStatus().isUnauthorized()
        .expectBody().jsonPath("$.code").isEqualTo("UNAUTHORIZED")
        .jsonPath("$.message").isEqualTo("Token 无效或已过期，请重新登录");
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-49 五条接口读取真实 MySQL 并兼容主工程密文")
  void FR49_allFiveEndpointsReadActualMysqlAndDecryptMvcData() {
    get("/api/apps/course/auth/me").expectStatus().isOk().expectBody()
        .jsonPath("$.subject").isEqualTo("u001").jsonPath("$.name").isEqualTo(NAME)
        .jsonPath("$.roles.length()").isEqualTo(2).jsonPath("$.roles[0]").isEqualTo("senior")
        .jsonPath("$.roles[1]").isEqualTo("reader").jsonPath("$.permissions[0]").isEqualTo("course.read")
        .jsonPath("$.permissions[1]").isEqualTo("directory.read").jsonPath("$.permissions[2]").isEqualTo("shared.read");
    get("/api/apps/course/auth/permissions/course.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(true);
    get("/api/apps/course/auth/api-permissions/listDepartments").expectStatus().isOk().expectBody()
        .jsonPath("$.allowed").isEqualTo(true).jsonPath("$.operationId").isEqualTo("listDepartments");
    get("/api/me/menu?system=course").expectStatus().isOk().expectBody()
        .jsonPath("$[0].permission.code").isEqualTo("course.root").jsonPath("$[0].granted").isEqualTo(false)
        .jsonPath("$[0].children[0].permission.code").isEqualTo("course.read")
        .jsonPath("$[0].children[0].granted").isEqualTo(true);
    get("/api/apps/course/auth/departments?pageSize=1").expectStatus().isOk().expectBody()
        .jsonPath("$.page").isEqualTo(1).jsonPath("$.pageSize").isEqualTo(1).jsonPath("$.total").isEqualTo(2)
        .jsonPath("$.items[0].code").isEqualTo("A").jsonPath("$.items[0].hasChildren").isEqualTo(true);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-50 正常验证原 MVC 所签发令牌")
  void FR50_acceptsMvcTokenBeforeVersionChange() throws Exception {
    String bearer = "Bearer " + issueTokenMethod.invoke(mvcTokenService, 1L, 7L, List.of("course"));
    client.get().uri("/api/apps/course/auth/me").header("Authorization", bearer).exchange().expectStatus().isOk();
    saveAccount(true, 8, EXPIRY, PASSWORD_HASH);
    unauthorized(bearer);
  }

  @Test
  void r5StepVerifierLoadsSignedAccountAndRbacBehavior() {
    StepVerifier.create(accounts.authenticate(1, 7)).assertNext(user -> {
      assertEquals(NAME, user.name());
      assertEquals("u001", user.username());
    }).verifyComplete();
    StepVerifier.create(accounts.authenticate(1, 7).flatMap(user -> applications.permitted(user, "course", "course.read")))
        .expectNext(true).verifyComplete();
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-49 未知应用、操作或部门保留 404 错误契约")
  void FR49_unknownIdentifiersAndDeniedPermissionKeepErrorContract() {
    error("/api/apps/course/auth/api-permissions/missing", 404, "API_OPERATION_NOT_FOUND");
    error("/api/apps/unknown/auth/me", 404, "SYSTEM_NOT_FOUND");
    error("/api/me/menu?system=unknown", 404, "SYSTEM_NOT_FOUND");
    error("/api/apps/course/auth/departments?parentId=999", 404, "IDENTITY_DEPARTMENT_NOT_FOUND");
    get("/api/apps/course/auth/permissions/no.grant").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(false);
    get("/api/apps/course/auth/api-permissions/disabledOperation").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(false);
    get("/api/apps/course/auth/api-permissions/shared.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(true);
  }

  @ParameterizedTest
  @ValueSource(strings = {"page=0", "page=-1", "page=abc", "pageSize=0", "pageSize=101", "parentId=0", "parentId=-1"})
  void r5DepartmentInvalidParametersAreBadRequest(String query) {
    error("/api/apps/course/auth/departments?" + query, 400, "BAD_REQUEST");
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-49 查询分页与长参数边界")
  void FR49_departmentPaginationDefaultsChildrenAndLiteralLikeBoundaries() {
    get("/api/apps/course/auth/departments").expectStatus().isOk().expectBody().jsonPath("$.pageSize").isEqualTo(20);
    get("/api/apps/course/auth/departments?parentId=1&pageSize=100").expectStatus().isOk().expectBody()
        .jsonPath("$.total").isEqualTo(1).jsonPath("$.items[0].id").isEqualTo(2);
    get("/api/apps/course/auth/departments?page=2147483647&pageSize=100").expectStatus().isOk().expectBody()
        .jsonPath("$.items.length()").isEqualTo(0).jsonPath("$.total").isEqualTo(2);
    client.get().uri(builder -> builder.path("/api/apps/course/auth/departments").queryParam("keyword", "%_!").build())
        .header("Authorization", token(7, Set.of("course", "rbac", "unknown"))).exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.total").isEqualTo(0);
    error("/api/apps/course/auth/departments?keyword=" + "a".repeat(101), 400, "BAD_REQUEST");
    error("/api/apps/course/auth/permissions/" + "a".repeat(129), 400, "BAD_REQUEST");
    error("/api/apps/course/auth/api-permissions/" + "a".repeat(129), 400, "BAD_REQUEST");
    error("/api/me/menu?system=" + "a".repeat(65), 400, "BAD_REQUEST");
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-50 验证目标应用、非法或过期令牌")
  void FR50_invalidAudienceOrMalformedTokenIsRejected() {
    client.get().uri("/api/me/menu?system=course").header("Authorization", token(7, Set.of("course")))
        .exchange().expectStatus().isUnauthorized().expectBody().jsonPath("$.message")
        .isEqualTo("令牌不适用于当前系统，请重新登录");
    client.get().uri("/api/apps/course/auth/me").header("Authorization", "Bearer broken")
        .exchange().expectStatus().isUnauthorized();
    String expired = Jwts.builder().subject("1").issuedAt(Date.from(Instant.now().minusSeconds(30)))
        .expiration(Date.from(Instant.now().minusSeconds(1))).audience().add("course").and().claim("cv", 7)
        .signWith(JWT_KEY).compact();
    client.get().uri("/api/apps/course/auth/me").header("Authorization", "Bearer " + expired)
        .exchange().expectStatus().isUnauthorized();
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-50 凭证状态变化在下一次请求立即生效")
  void FR50_revokesTokenAtNextRequest() throws Exception {
    String previous = token(7, Set.of("course", "rbac"));
    saveAccount(false, 7, EXPIRY, PASSWORD_HASH);
    unauthorized(previous);
    saveAccount(true, 8, EXPIRY, PASSWORD_HASH + "changed");
    unauthorized(previous);
    String fresh = token(8, Set.of("course"));
    client.get().uri("/api/apps/course/auth/me").header("Authorization", fresh).exchange().expectStatus().isOk();
    saveAccount(true, 9, EXPIRY, PASSWORD_HASH + "changed");
    unauthorized(fresh);
    saveAccount(true, 7, Instant.now().minusSeconds(1).truncatedTo(java.time.temporal.ChronoUnit.MICROS), PASSWORD_HASH);
    unauthorized(previous);
  }

  @ParameterizedTest
  @ValueSource(strings = {"sys_user_role", "sys_role_permission"})
  void fr45TamperedAuthorizationSignatureNeverGrants(String table) {
    get("/api/apps/course/auth/permissions/course.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(true);
    execute(sql.sql("UPDATE " + table + " SET signature = REPEAT('0',64) WHERE id=1"));
    get("/api/apps/course/auth/permissions/course.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(false);
    error("/api/apps/course/auth/departments", 403, "FORBIDDEN");
  }

  @Test
  void fr45TamperedUserAndCiphertextImmediatelyRejectExistingToken() {
    execute(sql.sql("UPDATE sys_user SET job_title='tampered' WHERE id=1"));
    error("/api/apps/course/auth/me", 401, "UNAUTHORIZED");
    execute(sql.sql("UPDATE sys_user SET job_title=NULL, display_name='v1:broken' WHERE id=1"));
    error("/api/apps/course/auth/me", 401, "UNAUTHORIZED");
  }

  @Test
  void r5DisabledRoleAncestorAndApplicationBlockEffectivePermissions() {
    execute(sql.sql("UPDATE sys_role SET enabled=0 WHERE id=2"));
    get("/api/apps/course/auth/permissions/course.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(false);
    execute(sql.sql("UPDATE sys_role SET enabled=1 WHERE id=2"));
    execute(sql.sql("UPDATE sys_permission SET active=0 WHERE id=1"));
    get("/api/apps/course/auth/permissions/course.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(false);
    execute(sql.sql("UPDATE sys_permission SET active=1 WHERE id=1"));
    execute(sql.sql("UPDATE biz_system SET enabled=0 WHERE id=1"));
    get("/api/apps/course/auth/me").expectStatus().isOk().expectBody().jsonPath("$.roles.length()").isEqualTo(0)
        .jsonPath("$.permissions.length()").isEqualTo(0);
  }

  @Test
  void r5SpecificDisabledResourceOverridesAuthorizedWildcardAndNoAdministratorBypass() {
    execute(sql.sql("INSERT INTO api_resource(id,system_id,name,method,path,active) VALUES(4,1,'通配资源','GET','/auth/**',1)"));
    execute(sql.sql("INSERT INTO permission_api(permission_id,resource_id) VALUES(2,4)"));
    execute(sql.sql("UPDATE api_resource SET active=0 WHERE id=1"));
    error("/api/apps/course/auth/departments", 403, "FORBIDDEN");
    execute(sql.sql("UPDATE api_resource SET active=1 WHERE id=1"));
    execute(sql.sql("DELETE FROM permission_api WHERE resource_id=1"));
    error("/api/apps/course/auth/departments?page=0", 403, "FORBIDDEN");
  }

  @Test
  void r5HealthAndNoSessionCookie() {
    client.get().uri("/actuator/health").exchange().expectStatus().isOk();
    get("/api/apps/course/auth/me").expectStatus().isOk().expectHeader().doesNotExist("Set-Cookie")
        .expectHeader().valueEquals("Cache-Control", "no-store");
  }

  private void saveAccount(boolean enabled, long version, Instant expires, String hash) throws Exception {
    String signature = sign("sys_user", 1L, "u001", hash, NAME, PHONE, enabled, false, version,
        "EMPLOYEE", expires, 1L, null, null, null);
    execute(sql.sql("""
        INSERT INTO sys_user(id,display_name,phone,person_type,expires_at,enabled,administrator,
          credential_version,department_id,signature)
        VALUES(1,:name,:phone,'EMPLOYEE',:expires,:enabled,0,:version,1,:signature)
        ON DUPLICATE KEY UPDATE display_name=:name,phone=:phone,expires_at=:expires,enabled=:enabled,
          credential_version=:version,signature=:signature
        """).bind("name", encrypt(NAME)).bind("phone", encrypt(PHONE))
        .bind("expires", expires.atOffset(ZoneOffset.UTC).toLocalDateTime()).bind("enabled", enabled)
        .bind("version", version).bind("signature", signature));
    execute(sql.sql("INSERT INTO sys_account(user_id,username,password_hash) VALUES(1,'u001',:hash)"
        + " ON DUPLICATE KEY UPDATE password_hash=:hash").bind("hash", hash));
  }

  private void unauthorized(String bearer) {
    client.get().uri("/api/apps/course/auth/me").header("Authorization", bearer).exchange()
        .expectStatus().isUnauthorized().expectBody().jsonPath("$.code").isEqualTo("UNAUTHORIZED")
        .jsonPath("$.message").isEqualTo("账号或凭证已失效，请重新登录");
  }

  private void error(String route, int status, String code) {
    get(route).expectStatus().isEqualTo(status).expectBody().jsonPath("$.code").isEqualTo(code);
  }

  private WebTestClient.ResponseSpec get(String route) {
    return client.get().uri(route).header("Authorization", token(7, Set.of("course", "rbac", "unknown"))).exchange();
  }

  private static String token(long version, Set<String> audience) {
    return "Bearer " + Jwts.builder().subject("1").issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(600)))
        .audience().add(audience).and().claim("cv", version).signWith(JWT_KEY).compact();
  }

  private static void execute(DatabaseClient.GenericExecuteSpec sql) {
    StepVerifier.create(sql.fetch().rowsUpdated().then()).verifyComplete();
  }

  private String sign(Object... fields) throws Exception {
    return (String) signMethod.invoke(mvcProtection, new Object[] {fields});
  }

  private String encrypt(String text) throws Exception {
    return (String) encryptMethod.invoke(mvcProtection, text);
  }

  private static String randomKey() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return Base64.getEncoder().encodeToString(bytes);
  }

  private static String env(String name, String fallback) {
    String value = System.getenv(name);
    return value == null || value.isBlank() ? fallback : value;
  }
}
