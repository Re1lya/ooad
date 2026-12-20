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

/** FR-48 读缓存变更与事务提交失效 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr48ReadCacheInvalidationTests extends MongoRedisTestSupport {
  @Test
  @Tag("异常")
  @DisplayName("FR-48 缓存不能绕过继承撤销、授权篡改和凭证撤销")
  protected void FR48_cacheNeverPreservesRevokedAccess() throws Exception {
    String path = BASE + "/auth/permissions/MCO";
    assertTrue(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    call("GET", path, teacher, null, 200);
    call("DELETE", "/api/roles/" + adminRole + "/inherits/" + teacherRole, admin, null, 204);
    assertFalse(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    call("PUT", "/api/roles/" + adminRole + "/inherits/" + teacherRole, admin, null, 204);
    assertTrue(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    db.update(
        "update sys_role_permission set signature = ? where role_id=?",
        "0".repeat(64),
        teacherRole);
    assertFalse(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    call("POST", BASE + "/auth/logout", teacher, null, 204);
    call("GET", path, teacher, null, 401);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-48 角色权限撤回、账号停用与改密使缓存立即失效")
  protected void FR48_revocationAccountStatusAndPassword() throws Exception {
    String path = BASE + "/auth/permissions/MCO";
    call("GET", path, teacher, null, 200);
    call("DELETE", "/api/roles/" + teacherRole + "/permissions/" + menu, admin, null, 204);
    assertFalse(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    call("PUT", "/api/roles/" + teacherRole + "/permissions/" + menu, admin, null, 204);
    assertTrue(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    call("PUT", "/api/users/" + lin + "/status", admin, Map.of("enabled", false), 200);
    call("GET", path, teacher, null, 401);
    call("PUT", "/api/users/" + lin + "/status", admin, Map.of("enabled", true), 200);
    teacher = appLogin("SG000001", List.of(CPM));
    call("GET", path, teacher, null, 200);
    call("PUT", "/api/users/" + lin + "/password", admin, Map.of("password", "Another-2026!"), 204);
    call("GET", path, teacher, null, 401);
  }

  /** 真正提交事务后检查物理驱逐，不以版本键变化替代提交回调验证。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-48 真实提交授权变更后驱逐 Redis，下一请求即时收回权限")
  protected void FR48_committedWriteEvictsRedis() throws Exception {
    org.springframework.test.context.transaction.TestTransaction.flagForCommit();
    org.springframework.test.context.transaction.TestTransaction.end();
    try {
      String path = BASE + "/auth/permissions/MCO";
      call("GET", path, teacher, null, 200);
      assertEquals(
          "HIT", call("GET", path, teacher, null, 200).getResponse().getHeader("X-Read-Cache"));
      org.springframework.data.redis.core.StringRedisTemplate template =
          context.getBean(org.springframework.data.redis.core.StringRedisTemplate.class);
      assertEquals(
          36379,
          ((org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory) redis())
              .getPort());
      Set<String> keys = template.keys("permission-reads::*");
      assertFalse(keys.isEmpty());
      for (String key : keys) {
        assertTrue(
            key.contains(
                context.getEnvironment().getProperty("app.backend-strategy", "structured") + ":"));
        Long ttl = template.getExpire(key);
        assertNotNull(ttl);
        assertTrue(ttl > 0 && ttl <= 300);
      }
      call("DELETE", "/api/roles/" + adminRole + "/inherits/" + teacherRole, admin, null, 204);
      Set<String> remaining = template.keys("permission-reads::*");
      assertTrue(remaining.isEmpty(), () -> "事务已提交但 Redis 旧值未清理 " + remaining);
      org.springframework.test.web.servlet.MvcResult result = call("GET", path, teacher, null, 200);
      assertEquals("MISS", result.getResponse().getHeader("X-Read-Cache"));
      assertFalse(result(result).get("allowed").asBoolean());
    } finally {
      com.cdwy.permission.support.TestDatabase.clear(db);
      org.springframework.test.context.transaction.TestTransaction.start();
    }
  }

  /** 绑定和直接角色授权变化必须同时影响缓存中的身份与接口结论。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-48 API 绑定与用户角色撤回在下一请求生效")
  protected void FR48_bindingAndUserRoleChanges() throws Exception {
    String path = BASE + "/auth/api-permissions/listAdminCourses";
    long resource =
        db.queryForObject(
            "select id from api_resource where operation_id=? and system_id=?",
            Long.class,
            "listAdminCourses",
            cpm);
    assertTrue(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    call("GET", path, teacher, null, 200);
    call("DELETE", "/api/permissions/" + menu + "/resources/" + resource, admin, null, 204);
    assertFalse(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    bind(menu, resource);
    assertTrue(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    call("DELETE", "/api/users/" + lin + "/roles/" + adminRole, admin, null, 204);
    assertFalse(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
    call("PUT", "/api/users/" + lin + "/roles/" + adminRole, admin, null, 204);
    assertTrue(result(call("GET", path, teacher, null, 200)).get("allowed").asBoolean());
  }

  /** 旧令牌在上一请求仍命中，改密后的第一请求即拒绝。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-48 旧令牌在上一请求仍命中，改密后的第一请求即拒绝")
  protected void FR48_credentialChangesRejectWarmReadOnNextRequest() throws Exception {
    String path = BASE + "/auth/permissions/MCO";
    call("GET", path, teacher, null, 200);
    assertEquals("HIT", call("GET", path, teacher, null, 200).getResponse().getHeader("X-Read-Cache"));
    call("PUT", "/api/users/" + lin + "/password", admin, Map.of("password", "Fresh-2026!"), 204);
    call("GET", path, teacher, null, 401);
  }

  /** 不经应用、直接用 SQL 增删改授权相关表：下一请求不命中旧条目并按新数据重算，再下一请求命中新条目。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-48 直接 SQL 增删改授权数据后下一请求立即重算")
  protected void FR48_directSqlChangesRecomputeNextRead() throws Exception {
    String path = BASE + "/auth/permissions/MCO";
    call("GET", path, teacher, null, 200);
    assertRead(path, "HIT", true);
    db.update(
        "delete from sys_role_hierarchy where senior_role_id=? and inherited_role_id=?",
        adminRole,
        teacherRole);
    assertRead(path, "MISS", false);
    assertRead(path, "HIT", false);
    db.update(
        "insert into sys_role_hierarchy (senior_role_id, inherited_role_id) values (?, ?)",
        adminRole,
        teacherRole);
    assertRead(path, "MISS", true);
    db.update("update sys_permission set code=? where id=?", "MCO-RENAMED", menu);
    assertRead(path, "MISS", false);
  }

  /**
   * 回滚掉的版本不会被之后的修改重用：保存点内的修改使条目按中间版本写入，回滚后同一张表的另一次修改必须得到新版本，
   * 不能命中按回滚前状态写入的条目。
   */
  @Test
  @Tag("边界值")
  @DisplayName("FR-48 回滚后的新修改得到新版本，不命中回滚前写入的条目")
  protected void FR48_rolledBackVersionIsNeverReused() throws Exception {
    String path = BASE + "/auth/permissions/MCO";
    long observer = create("/api/roles", Map.of("code", "observer", "name", "观察员"));
    call("GET", path, teacher, null, 200);
    javax.sql.DataSource source = context.getBean(javax.sql.DataSource.class);
    java.sql.Connection connection =
        org.springframework.jdbc.datasource.DataSourceUtils.getConnection(source);
    try {
      java.sql.Savepoint savepoint = connection.setSavepoint();
      db.update(
          "insert into sys_role_hierarchy (senior_role_id, inherited_role_id) values (?, ?)",
          adminRole,
          observer);
      assertRead(path, "MISS", true);
      connection.rollback(savepoint);
    } finally {
      org.springframework.jdbc.datasource.DataSourceUtils.releaseConnection(connection, source);
    }
    assertRead(path, "HIT", true);
    db.update(
        "delete from sys_role_hierarchy where senior_role_id=? and inherited_role_id=?",
        adminRole,
        teacherRole);
    assertRead(path, "MISS", false);
  }

  /** 批量启停走真实提交：提交后旧条目立即清除；只读请求的提交不清除。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-48 批量启停提交后清除读缓存，只读请求提交后仍命中")
  protected void FR48_bulkStatusCommitEvictsReadCache() throws Exception {
    org.springframework.test.context.transaction.TestTransaction.flagForCommit();
    org.springframework.test.context.transaction.TestTransaction.end();
    try {
      org.springframework.data.redis.core.StringRedisTemplate template =
          context.getBean(org.springframework.data.redis.core.StringRedisTemplate.class);
      String path = BASE + "/auth/permissions/MCO";
      call("GET", path, teacher, null, 200);
      call("GET", "/api/users", admin, null, 200);
      assertRead(path, "HIT", true);
      call("PUT", "/api/users/status", admin, Map.of("enabled", false), 200);
      Set<String> remaining = template.keys("permission-reads::*");
      assertTrue(remaining.isEmpty(), () -> "批量停用已提交但 Redis 旧值未清理 " + remaining);
      call("GET", path, teacher, null, 401);
      call("PUT", "/api/users/status", admin, Map.of("enabled", true), 200);
      teacher = appLogin("SG000001", List.of(CPM));
      assertRead(path, "MISS", true);
    } finally {
      com.cdwy.permission.support.TestDatabase.clear(db);
      org.springframework.test.context.transaction.TestTransaction.start();
    }
  }

}
