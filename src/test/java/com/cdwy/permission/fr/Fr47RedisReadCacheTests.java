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

/** FR-47 Redis 读缓存命中与隔离 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr47RedisReadCacheTests extends MongoRedisTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-47 五类高频 API 首填和二次 Redis 命中")
  protected void FR47_cacheHitAllRoutes() throws Exception {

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
  @Tag("等价类")
  @DisplayName("FR-47 用户、应用与所有目录参数的键彼此隔离")
  protected void FR47_parameterAndUserIsolation() throws Exception {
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

  /** Redis 到期后重算并重设五分钟 TTL。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-47 Redis 到期后重算并重设五分钟 TTL")
  protected void FR47_redisExpiryRecomputesReading() throws Exception {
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
  protected void FR47_malformedQueryNeverPopulatesCache() throws Exception {
    org.springframework.data.redis.core.StringRedisTemplate template =
        context.getBean(org.springframework.data.redis.core.StringRedisTemplate.class);
    Set<String> previous = template.keys("permission-reads::*");
    call("GET", BASE + "/auth/departments?pageSize=101", teacher, null, 400);
    assertEquals(previous, template.keys("permission-reads::*"));
  }

}
