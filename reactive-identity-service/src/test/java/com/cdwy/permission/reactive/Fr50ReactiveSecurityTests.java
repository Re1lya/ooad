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
  @Tag("异常")
  @DisplayName("FR-50 缺少 Bearer 令牌时返回与主工程相同的 401 错误码和提示")
  protected void FR50_missingBearerKeepsUnauthorizedContract() {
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
  @Tag("异常")
  @DisplayName("FR-50 用户角色或角色权限行的 HMAC 签名被改后，不再授予权限")
  protected void FR50_tamperedAuthorizationSignatureNeverGrants(String table) {
    get("/api/apps/course/auth/permissions/course.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(true);
    execute(sql.sql("UPDATE " + table + " SET signature = REPEAT('0',64) WHERE id=1"));
    get("/api/apps/course/auth/permissions/course.read").expectStatus().isOk().expectBody().jsonPath("$.allowed").isEqualTo(false);
    error("/api/apps/course/auth/departments", 403, "FORBIDDEN");
  }
  @Test
  @Tag("异常")
  @DisplayName("FR-50 账号业务字段或 AES-GCM 密文被改后，已签发的令牌在下一次请求即被拒绝")
  protected void FR50_tamperedAccountRejectsExistingToken() {
    execute(sql.sql("UPDATE sys_user SET job_title='tampered' WHERE id=1"));
    error("/api/apps/course/auth/me", 401, "UNAUTHORIZED");
    execute(sql.sql("UPDATE sys_user SET job_title=NULL, display_name='v1:broken' WHERE id=1"));
    error("/api/apps/course/auth/me", 401, "UNAUTHORIZED");
  }
  @Test
  @Tag("异常")
  @DisplayName("FR-50 具体接口资源停用或解绑后，通配资源的授权不能放行，返回 403")
  protected void FR50_specificApiResourceOverridesWildcardGrant() {
    execute(sql.sql("INSERT INTO api_resource(id,system_id,name,method,path,active) VALUES(4,1,'通配资源','GET','/auth/**',1)"));
    execute(sql.sql("INSERT INTO permission_api(permission_id,resource_id) VALUES(2,4)"));
    execute(sql.sql("UPDATE api_resource SET active=0 WHERE id=1"));
    error("/api/apps/course/auth/departments", 403, "FORBIDDEN");
    execute(sql.sql("UPDATE api_resource SET active=1 WHERE id=1"));
    execute(sql.sql("DELETE FROM permission_api WHERE resource_id=1"));
    error("/api/apps/course/auth/departments?page=0", 403, "FORBIDDEN");
  }
  @Test
  @Tag("等价类")
  @DisplayName("FR-50 健康检查无需令牌；业务响应不发会话 Cookie，并带 Cache-Control: no-store")
  protected void FR50_statelessResponsesSetNoSessionCookie() {
    client.get().uri("/actuator/health").exchange().expectStatus().isOk();
    get("/api/apps/course/auth/me").expectStatus().isOk().expectHeader().doesNotExist("Set-Cookie")
        .expectHeader().valueEquals("Cache-Control", "no-store");
  }
}
