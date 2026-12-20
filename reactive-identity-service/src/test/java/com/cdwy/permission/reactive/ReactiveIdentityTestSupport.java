package com.cdwy.permission.reactive;

import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.reactive.domain.RichAccount;
import com.cdwy.permission.reactive.domain.RichApplication;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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

/** FR-49、FR-50 响应式满血模型集成测试共享基类：连接隔离 MySQL 并加载主工程加解密与令牌算法。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "RUN_REACTIVE_MYSQL_TESTS", matches = "true")
public abstract class ReactiveIdentityTestSupport {
  protected static final SecureRandom RANDOM = new SecureRandom();
  protected static final String AES = randomKey();
  protected static final String HMAC = randomKey();
  protected static final String JWT = randomKey();
  protected static final SecretKey JWT_KEY = Keys.hmacShaKeyFor(JWT.getBytes(StandardCharsets.UTF_8));
  protected static final Instant EXPIRY = Instant.parse("2099-01-01T00:00:00.123456Z");
  protected static final String NAME = "集成测试人员";
  protected static final String PHONE = "13900000000";
  protected static final String PASSWORD_HASH = "$2a$10$fixture";
  @LocalServerPort
  protected int port;
  @Autowired
  protected DatabaseClient sql;
  @Autowired
  protected RichAccount accounts;
  @Autowired
  protected RichApplication applications;
  protected WebTestClient client;
  protected Object mvcProtection;
  protected Method signMethod;
  protected Method encryptMethod;
  protected Object mvcTokenService;
  protected Method issueTokenMethod;

  /** 与主工程测试共用 TEST_DB_* 环境变量，缺省值同 application-test.properties。 */
  @DynamicPropertySource
  protected static void configuration(DynamicPropertyRegistry properties) {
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
  protected void initializeSchemaAndMvcCrypto() throws Exception {
    Path root = Path.of("..").toAbsolutePath().normalize();
    URLClassLoader loader = new URLClassLoader(new java.net.URL[] {root.resolve("target/classes").toUri().toURL()},
        ReactiveIdentityTestSupport.class.getClassLoader());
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
  protected void seed() throws Exception {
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
  protected void saveAccount(boolean enabled, long version, Instant expires, String hash) throws Exception {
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
  protected void unauthorized(String bearer) {
    client.get().uri("/api/apps/course/auth/me").header("Authorization", bearer).exchange()
        .expectStatus().isUnauthorized().expectBody().jsonPath("$.code").isEqualTo("UNAUTHORIZED")
        .jsonPath("$.message").isEqualTo("账号或凭证已失效，请重新登录");
  }
  protected void error(String route, int status, String code) {
    get(route).expectStatus().isEqualTo(status).expectBody().jsonPath("$.code").isEqualTo(code);
  }
  protected WebTestClient.ResponseSpec get(String route) {
    return client.get().uri(route).header("Authorization", token(7, Set.of("course", "rbac", "unknown"))).exchange();
  }
  protected static String token(long version, Set<String> audience) {
    return "Bearer " + Jwts.builder().subject("1").issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(600)))
        .audience().add(audience).and().claim("cv", version).signWith(JWT_KEY).compact();
  }
  protected static void execute(DatabaseClient.GenericExecuteSpec sql) {
    StepVerifier.create(sql.fetch().rowsUpdated().then()).verifyComplete();
  }
  protected String sign(Object... fields) throws Exception {
    return (String) signMethod.invoke(mvcProtection, new Object[] {fields});
  }
  protected String encrypt(String text) throws Exception {
    return (String) encryptMethod.invoke(mvcProtection, text);
  }
  protected static String randomKey() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return Base64.getEncoder().encodeToString(bytes);
  }
  protected static String env(String name, String fallback) {
    String value = System.getenv(name);
    return value == null || value.isBlank() ? fallback : value;
  }
}
