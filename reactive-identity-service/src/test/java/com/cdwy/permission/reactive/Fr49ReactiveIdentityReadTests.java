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

/** FR-49：WebFlux + R2DBC 满血模型五类高频只读查询测试。 */
public class Fr49ReactiveIdentityReadTests extends ReactiveIdentityTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-49 五条接口读取真实 MySQL 并兼容主工程密文")
  protected void FR49_allFiveEndpointsReadActualMysqlAndDecryptMvcData() {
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
  protected void r5StepVerifierLoadsSignedAccountAndRbacBehavior() {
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
  protected void FR49_unknownIdentifiersAndDeniedPermissionKeepErrorContract() {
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
  protected void r5DepartmentInvalidParametersAreBadRequest(String query) {
    error("/api/apps/course/auth/departments?" + query, 400, "BAD_REQUEST");
  }
  @Test
  @Tag("边界值")
  @DisplayName("FR-49 查询分页与长参数边界")
  protected void FR49_departmentPaginationDefaultsChildrenAndLiteralLikeBoundaries() {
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
  protected void r5DisabledRoleAncestorAndApplicationBlockEffectivePermissions() {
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
}
