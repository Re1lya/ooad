package com.cdwy.permission.reactive;

import io.jsonwebtoken.Jwts;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** FR-50：响应式 Spring Security JWT、凭证版本与 AES/HMAC 防篡改校验测试。 */
public class Fr50ReactiveSecurityTests extends ReactiveIdentityTestSupport {
  @Test
  protected void fr39MissingBearerReturnsExistingUnauthorizedContract() {
    client.get().uri("/api/me/menu").exchange().expectStatus().isUnauthorized()
        .expectBody().jsonPath("$.code").isEqualTo("UNAUTHORIZED")
        .jsonPath("$.message").isEqualTo("Token 无效或已过期，请重新登录");
  }
  @Test
  @Tag("等价类")
  @DisplayName("FR-50 正常验证原 MVC 所签发令牌")
  protected void FR50_acceptsMvcTokenBeforeVersionChange() throws Exception {
    String bearer = "Bearer " + issueTokenMethod.invoke(mvcTokenService, 1L, 7L, List.of("course"));
    client.get().uri("/api/apps/course/auth/me").header("Authorization", bearer).exchange().expectStatus().isOk();
    saveAccount(true, 8, EXPIRY, PASSWORD_HASH);
    unauthorized(bearer);
  }
  @Test
  @Tag("异常")
  @DisplayName("FR-50 验证目标应用、非法或过期令牌")
  protected void FR50_invalidAudienceOrMalformedTokenIsRejected() {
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
  protected void FR50_revokesTokenAtNextRequest() throws Exception {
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
  protected void fr45TamperedAuthorizationSignatureNeverGrants(String table) {
    get("/api/apps/course/auth/permissions/course.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(true);
    execute(sql.sql("UPDATE " + table + " SET signature = REPEAT('0',64) WHERE id=1"));
    get("/api/apps/course/auth/permissions/course.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(false);
    error("/api/apps/course/auth/departments", 403, "FORBIDDEN");
  }
  @Test
  protected void fr45TamperedUserAndCiphertextImmediatelyRejectExistingToken() {
    execute(sql.sql("UPDATE sys_user SET job_title='tampered' WHERE id=1"));
    error("/api/apps/course/auth/me", 401, "UNAUTHORIZED");
    execute(sql.sql("UPDATE sys_user SET job_title=NULL, display_name='v1:broken' WHERE id=1"));
    error("/api/apps/course/auth/me", 401, "UNAUTHORIZED");
  }
  @Test
  protected void r5SpecificDisabledResourceOverridesAuthorizedWildcardAndNoAdministratorBypass() {
    execute(sql.sql("INSERT INTO api_resource(id,system_id,name,method,path,active) VALUES(4,1,'通配资源','GET','/auth/**',1)"));
    execute(sql.sql("INSERT INTO permission_api(permission_id,resource_id) VALUES(2,4)"));
    execute(sql.sql("UPDATE api_resource SET active=0 WHERE id=1"));
    error("/api/apps/course/auth/departments", 403, "FORBIDDEN");
    execute(sql.sql("UPDATE api_resource SET active=1 WHERE id=1"));
    execute(sql.sql("DELETE FROM permission_api WHERE resource_id=1"));
    error("/api/apps/course/auth/departments?page=0", 403, "FORBIDDEN");
  }
  @Test
  protected void r5HealthAndNoSessionCookie() {
    client.get().uri("/actuator/health").exchange().expectStatus().isOk();
    get("/api/apps/course/auth/me").expectStatus().isOk().expectHeader().doesNotExist("Set-Cookie")
        .expectHeader().valueEquals("Cache-Control", "no-store");
  }
}
