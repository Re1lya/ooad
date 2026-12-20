package com.cdwy.permission;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.test.context.TestPropertySource;

/** FR-46～48：沿用完整身份用例，额外检查真实 MongoDB 与 Redis。 */
@TestPropertySource(
    properties = {
      "permission.mongo.enabled=true",
      "permission.mongo.uri=mongodb://127.0.0.1:37017/task06",
      "permission.cache.enabled=true",
      "spring.data.redis.port=36379",
      "spring.data.redis.timeout=500ms"
    })
class MongoRedisTests extends ApplicationIdentityTests {
  @Autowired
    org.springframework.context.ApplicationContext context;

  private MongoTemplate mongo() {
    return context.getBean(MongoTemplate.class);
  }

  private RedisConnectionFactory redis() {
    return context.getBean(RedisConnectionFactory.class);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-46 请求日志真实落库且只保留元数据")
  void FR46_mongoMetadataOnly() throws Exception {
    assertTrue(context.containsBean("mongoEventRepository"), "Mongo 日志未装配");
    // 先排空夹具初始化日志，避免把有界队列的允许丢弃误判为正常单请求失败。
    org.springframework.context.ApplicationContext app = context;
    java.util.concurrent.ThreadPoolExecutor writer =
        (java.util.concurrent.ThreadPoolExecutor)
            org.springframework.test.util.ReflectionTestUtils.getField(
                app.getBean(com.cdwy.permission.infrastructure.logging.mongo.MongoJournal.class),
                "writer");
    assertNotNull(writer);
    for (int attempt = 0; attempt < 400; attempt++) {
      if (writer.getQueue().isEmpty() && writer.getActiveCount() == 0) break;
      Thread.sleep(50);
    }
    assertTrue(writer.getQueue().isEmpty() && writer.getActiveCount() == 0, "初始化日志未排空");
    mongo().dropCollection("request_events");
    String targetRequestId =
        call("GET", BASE + "/auth/me", teacher, null, 200).getResponse().getHeader("X-Request-Id");
    List<Document> rows = new ArrayList<>();
    for (int attempt = 0; attempt < 100; attempt++) {
      rows =
          mongo()
              .getCollection("request_events")
              .find(new Document("requestId", targetRequestId))
              .into(new ArrayList<>());
      if (rows.stream().anyMatch(d -> "REQUEST".equals(d.getString("kind")))
          && rows.stream().anyMatch(d -> "LAYER".equals(d.getString("kind")))) break;
      Thread.sleep(50);
    }
    assertTrue(rows.stream().anyMatch(d -> "REQUEST".equals(d.getString("kind"))));
    assertTrue(rows.stream().anyMatch(d -> "LAYER".equals(d.getString("kind"))));
    String stored = rows.toString();
    for (String sensitive : List.of(PASSWORD, teacher, "林思远", "Bearer "))
      assertFalse(stored.contains(sensitive));
    assertTrue(
        rows.stream()
            .noneMatch(
                d ->
                    d.containsKey("Authorization")
                        || d.containsKey("password")
                        || d.containsKey("body")));
    assertTrue(rows.stream().allMatch(d -> d.containsKey("requestId") && d.containsKey("at")));
    String requestId =
        rows.stream()
            .filter(d -> "REQUEST".equals(d.getString("kind")))
            .findFirst()
            .orElseThrow()
            .getString("requestId");
    assertEquals(
        1,
        result(
                call(
                    "GET",
                    "/api/observability/logs?kind=REQUEST&requestId=" + requestId,
                    admin,
                    null,
                    200))
            .get("total")
            .asLong());
    call("GET", "/api/observability/logs", login("SG000191", PASSWORD), null, 403);
    call("GET", "/api/observability/logs?page=0", admin, null, 400);
    call("GET", "/api/observability/logs?pageSize=101", admin, null, 400);
    call("GET", "/api/observability/logs?kind=INVALID", admin, null, 400);
    call("GET", "/api/observability/logs?pageSize=1&systemCode=" + CPM, admin, null, 200);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-47 五类高频 API 首填和二次 Redis 命中")
  void FR47_cacheHitAllRoutes() throws Exception {

    for (String path :
        List.of(
            BASE + "/auth/me",
            BASE + "/auth/permissions/MCO",
            BASE + "/auth/api-permissions/listAdminCourses",
            BASE + "/auth/departments",
            "/api/me/menu?system=rbac")) {
      String token = path.startsWith("/api/me") ? admin : teacher;
      org.springframework.test.web.servlet.MvcResult first = call("GET", path, token, null, 200);
      assertEquals("MISS", first.getResponse().getHeader("X-Read-Cache"), path);
      org.springframework.test.web.servlet.MvcResult second = call("GET", path, token, null, 200);
      assertEquals("HIT", second.getResponse().getHeader("X-Read-Cache"), path);
      assertEquals(
          first.getResponse().getContentAsString(), second.getResponse().getContentAsString());
    }
    try (org.springframework.data.redis.connection.RedisConnection connection =
        redis().getConnection()) {
      assertTrue(connection.serverCommands().dbSize() >= 5);
    }
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-48 缓存不能绕过继承撤销、授权篡改和凭证撤销")
  void FR48_cacheNeverPreservesRevokedAccess() throws Exception {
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
  void FR48_revocationAccountStatusAndPassword() throws Exception {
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

  @Test
  @Tag("等价类")
  @DisplayName("FR-47 用户、应用与所有目录参数的键彼此隔离")
  void FR47_parameterAndUserIsolation() throws Exception {
    String path = BASE + "/auth/permissions/MCO";
    call("GET", path, teacher, null, 200);
    assertFalse(result(call("GET", path, outsider, null, 200)).get("allowed").asBoolean());
    assertEquals(
        "MISS",
        call("GET", BASE + "/auth/departments?pageSize=1", teacher, null, 200)
            .getResponse()
            .getHeader("X-Read-Cache"));
    assertEquals(
        1,
        result(call("GET", BASE + "/auth/departments?pageSize=1", teacher, null, 200))
            .get("pageSize")
            .asInt());
    assertEquals(
        20,
        result(call("GET", BASE + "/auth/departments?pageSize=20", teacher, null, 200))
            .get("pageSize")
            .asInt());
    String both = appLogin("SG000001", List.of(CPM, "oa"));
    assertFalse(
        result(call("GET", "/api/apps/oa/auth/permissions/MCO", both, null, 200))
            .get("allowed")
            .asBoolean());
  }

  /** 真正提交事务后检查物理驱逐，不以版本键变化替代提交回调验证。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-48 真实提交授权变更后驱逐 Redis，下一请求即时收回权限")
  void FR48_committedWriteEvictsRedis() throws Exception {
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
  void FR48_bindingAndUserRoleChanges() throws Exception {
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
  /** 日志分页接受 1 与 100，拒绝超界值。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-46 日志分页接受 1 与 100，拒绝超界值")
  void FR46_logPageSizeEndpoints() throws Exception {
    for (int size : List.of(1, 100)) {
      org.springframework.test.web.servlet.MvcResult output =
          call("GET", "/api/observability/logs?pageSize=" + size, admin, null, 200);
      assertEquals(size, result(output).get("pageSize").asInt());
    }
    call("GET", "/api/observability/logs?pageSize=101", admin, null, 400);
  }

  /** Redis 到期后重算并重设五分钟 TTL。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-47 Redis 到期后重算并重设五分钟 TTL")
  void FR47_redisExpiryRecomputesReading() throws Exception {
    String path = BASE + "/auth/permissions/MCO";
    org.springframework.data.redis.core.StringRedisTemplate template =
        context.getBean(org.springframework.data.redis.core.StringRedisTemplate.class);
    Set<String> previous = java.util.Objects.requireNonNull(template.keys("permission-reads::*"));
    assertEquals("MISS", call("GET", path, teacher, null, 200).getResponse().getHeader("X-Read-Cache"));
    Set<String> cacheKeys = java.util.Objects.requireNonNull(template.keys("permission-reads::*"));
    String cacheKey = cacheKeys.stream().filter(key -> !previous.contains(key))
        .filter(key -> key.contains(":permitted:")).findFirst().orElseThrow();
    assertTrue(template.getExpire(cacheKey) > 0 && template.getExpire(cacheKey) <= 300);
    assertTrue(template.expire(cacheKey, java.time.Duration.ofMillis(1)));
    for (int attempt = 0; attempt < 50 && Boolean.TRUE.equals(template.hasKey(cacheKey)); attempt++) {
      Thread.sleep(20);
    }
    assertFalse(template.hasKey(cacheKey));
    assertEquals("MISS", call("GET", path, teacher, null, 200).getResponse().getHeader("X-Read-Cache"));
    assertEquals("HIT", call("GET", path, teacher, null, 200).getResponse().getHeader("X-Read-Cache"));
  }

  /** 非法分页参数不会写入 Redis。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-47 非法分页参数不会写入 Redis")
  void FR47_malformedQueryNeverPopulatesCache() throws Exception {
    org.springframework.data.redis.core.StringRedisTemplate template =
        context.getBean(org.springframework.data.redis.core.StringRedisTemplate.class);
    Set<String> previous = template.keys("permission-reads::*");
    call("GET", BASE + "/auth/departments?pageSize=101", teacher, null, 400);
    assertEquals(previous, template.keys("permission-reads::*"));
  }

  /** 旧令牌在上一请求仍命中，改密后的第一请求即拒绝。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-48 旧令牌在上一请求仍命中，改密后的第一请求即拒绝")
  void FR48_credentialChangesRejectWarmReadOnNextRequest() throws Exception {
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
  void FR48_directSqlChangesRecomputeNextRead() throws Exception {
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
  void FR48_rolledBackVersionIsNeverReused() throws Exception {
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
  void FR48_bulkStatusCommitEvictsReadCache() throws Exception {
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

  private void assertRead(String path, String cache, boolean allowed) throws Exception {
    org.springframework.test.web.servlet.MvcResult output = call("GET", path, teacher, null, 200);
    assertEquals(cache, output.getResponse().getHeader("X-Read-Cache"), path);
    assertEquals(allowed, result(output).get("allowed").asBoolean(), path);
  }
}
