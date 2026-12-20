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

/** FR-46 MongoDB 操作与请求日志 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr46MongoOperationalLogTests extends MongoRedisTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-46 请求日志真实落库且只保留元数据")
  protected void FR46_mongoMetadataOnly() throws Exception {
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

  /** 日志分页接受 1 与 100，拒绝超界值。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-46 日志分页接受 1 与 100，拒绝超界值")
  protected void FR46_logPageSizeEndpoints() throws Exception {
    for (int size : List.of(1, 100)) {
      org.springframework.test.web.servlet.MvcResult output =
          call("GET", "/api/observability/logs?pageSize=" + size, admin, null, 200);
      assertEquals(size, result(output).get("pageSize").asInt());
    }
    call("GET", "/api/observability/logs?pageSize=101", admin, null, 400);
  }

}
