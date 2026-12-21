package com.cdwy.permission.fr;

import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.infrastructure.logging.mongo.MongoEventRepository;
import com.cdwy.permission.infrastructure.logging.mongo.MongoJournal;
import com.cdwy.permission.support.*;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

/** FR-46 MongoDB 操作与请求日志 的结构化路线验收测试（等价类、边界值与异常）。 */
@ExtendWith(OutputCaptureExtension.class)
public class Fr46MongoOperationalLogTests extends MongoRedisTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-46 请求日志真实落库且只保留元数据")
  protected void FR46_mongoMetadataOnly() throws Exception {
    assertTrue(context.containsBean("mongoEventRepository"), "Mongo 日志未装配");
    // 先排空夹具初始化日志，避免把有界队列的允许丢弃误判为正常单请求失败。
    awaitIdle(writer());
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

  /** 写入线程被占用时，日志最多排队 512 条；之后的日志直接丢弃，业务请求不等待。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-46 写入线程忙时日志最多排队 512 条，第 513 条直接丢弃，业务请求照常返回")
  protected void FR46_journalQueueHoldsAtMost512Events() throws Exception {
    MongoJournal journal = context.getBean(MongoJournal.class);
    ThreadPoolExecutor writer = writer();
    awaitIdle(writer);
    CountDownLatch busy = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    writer.execute(
        () -> {
          busy.countDown();
          try {
            release.await();
          } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
          }
        });
    assertTrue(busy.await(10, TimeUnit.SECONDS), "写入线程没有开始执行");
    try {
      assertEquals(0, writer.getQueue().size());
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/me");
      for (int i = 0; i < 512; i++) journal.record(request, "LAYER", "queue-limit", 0, 200);
      assertEquals(512, writer.getQueue().size());
      journal.record(request, "LAYER", "queue-limit", 0, 200);
      assertEquals(512, writer.getQueue().size());
      call("GET", BASE + "/auth/me", teacher, null, 200);
      assertEquals(512, writer.getQueue().size());
    } finally {
      release.countDown();
    }
    awaitIdle(writer);
    mongo().dropCollection("request_events");
  }

  /** MongoDB 写入失败只影响日志副本：业务照常返回，logback 照常输出，写入线程继续处理后续日志。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-46 MongoDB 写入失败时业务请求照常返回，logback 仍输出请求日志，写入线程继续处理后续日志")
  protected void FR46_mongoFailureKeepsBusinessAndLogback(CapturedOutput output) throws Exception {
    MongoJournal journal = context.getBean(MongoJournal.class);
    ThreadPoolExecutor writer = writer();
    awaitIdle(writer);
    Object repository = ReflectionTestUtils.getField(journal, "repository");
    AtomicInteger attempts = new AtomicInteger();
    ReflectionTestUtils.setField(journal, "repository", unavailable(attempts));
    try {
      int before = 0;
      for (int round = 0; round < 2; round++) {
        String requestId =
            call("GET", BASE + "/auth/me", teacher, null, 200)
                .getResponse()
                .getHeader("X-Request-Id");
        awaitIdle(writer);
        assertTrue(attempts.get() > before, "写入线程没有继续处理日志");
        before = attempts.get();
        assertTrue(
            output
                .getOut()
                .lines()
                .anyMatch(line -> line.contains(requestId) && line.contains("请求结束 GET")),
            "logback 没有输出请求日志");
      }
    } finally {
      ReflectionTestUtils.setField(journal, "repository", repository);
    }
  }

  /** 日志写入线程池（单线程、有界队列）。 */
  private ThreadPoolExecutor writer() {
    ThreadPoolExecutor writer =
        (ThreadPoolExecutor)
            ReflectionTestUtils.getField(context.getBean(MongoJournal.class), "writer");
    assertNotNull(writer);
    return writer;
  }

  /** 等写入线程处理完已排队的日志。 */
  private static void awaitIdle(ThreadPoolExecutor writer) throws InterruptedException {
    for (int attempt = 0; attempt < 400; attempt++) {
      if (writer.getQueue().isEmpty() && writer.getActiveCount() == 0) break;
      Thread.sleep(50);
    }
    assertTrue(writer.getQueue().isEmpty() && writer.getActiveCount() == 0, "日志未排空");
  }

  /** 模拟 MongoDB 不可用：每次保存都抛出数据访问异常，并记下尝试次数。 */
  private static MongoEventRepository unavailable(AtomicInteger attempts) {
    return (MongoEventRepository)
        Proxy.newProxyInstance(
            MongoEventRepository.class.getClassLoader(),
            new Class<?>[] {MongoEventRepository.class},
            (proxy, method, args) -> {
              if (method.getDeclaringClass() == Object.class)
                return switch (method.getName()) {
                  case "equals" -> proxy == args[0];
                  case "hashCode" -> System.identityHashCode(proxy);
                  default -> "MongoDB 不可用";
                };
              attempts.incrementAndGet();
              throw new DataAccessResourceFailureException("MongoDB 不可用");
            });
  }
}
