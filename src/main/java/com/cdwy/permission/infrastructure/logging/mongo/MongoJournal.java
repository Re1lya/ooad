package com.cdwy.permission.infrastructure.logging.mongo;

import com.cdwy.permission.service.port.audit.OperationalLogUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.HandlerMapping;

/** Mongo 日志入口：元数据白名单、身份脱敏与固定查询条件。 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "permission.mongo.enabled", havingValue = "true")
public class MongoJournal implements OperationalLogUseCase {
  private final MongoEventRepository repository;
  private final MongoTemplate mongo;

  private final java.util.concurrent.ThreadPoolExecutor writer =
      new java.util.concurrent.ThreadPoolExecutor(
          1,
          1,
          0,
          java.util.concurrent.TimeUnit.SECONDS,
          new java.util.concurrent.ArrayBlockingQueue<>(512),
          r -> {
            Thread thread = new Thread(r, "mongo-journal");
            thread.setDaemon(true);
            return thread;
          },
          new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());

  /** 关闭时等待已接受的事件，故障或队列满只影响 Mongo 副本。 */
  @jakarta.annotation.PreDestroy
  public void stop() throws InterruptedException {
    writer.shutdown();
    writer.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS);
  }

  /** 使用匹配的路由模板，禁止把路径实参和查询串当成日志。 */
  public void record(
      HttpServletRequest request, String kind, String operation, long elapsed, int status) {
    Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    String path = pattern == null ? "/api/unmatched" : pattern.toString();
    String user = MDC.get("userId");
    Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
    String system =
        variables instanceof Map<?, ?> map && map.get("systemCode") instanceof String code
            ? code
            : "rbac";
    // 用户提交的菜单和应用编码不存明文，防止把密钥伪装成普通字段注入。
    String menu = MDC.get("menu");
    menu = menu == null || menu.equals("-") ? "-" : "menu-" + digest(menu);
    system = system.equals("rbac") ? system : "app-" + digest(system);
    MongoEvent event =
        new MongoEvent(
            null,
            MDC.get("requestId"),
            menu,
            user != null && user.matches("[0-9]+") ? user : null,
            user == null ? null : "user-" + user,
            system,
            request.getMethod(),
            path,
            kind,
            operation,
            elapsed,
            status,
            Instant.now());
    writer.execute(
        () -> {
          try {
            repository.save(event);
          } catch (org.springframework.dao.DataAccessException unavailable) {
            /* logback 仍输出，异步 Mongo 故障不阻塞业务。 */
          }
        });
  }

  /** 标识使用摘要，仍允许按应用稳定筛选。 */
  private static String digest(String value) {
    try {
      return java.util.HexFormat.of()
          .formatHex(
              java.security.MessageDigest.getInstance("SHA-256")
                  .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
          .substring(0, 16);
    } catch (java.security.NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** 固定字段查询；不接受客户端 Mongo 运算符，按时间及 ID 稳定倒序。 */
  @Override
  public Page query(String requestId, String kind, String systemCode, int page, int pageSize) {
    Query query = new Query();
    if (requestId != null) query.addCriteria(Criteria.where("requestId").is(requestId));
    if (kind != null) query.addCriteria(Criteria.where("kind").is(kind));
    if (systemCode != null)
      query.addCriteria(
          Criteria.where("systemCode")
              .is(systemCode.equals("rbac") ? systemCode : "app-" + digest(systemCode)));
    long total = mongo.count(query, MongoEvent.class);
    query
        .with(Sort.by(Sort.Direction.DESC, "at", "id"))
        .skip((long) (page - 1) * pageSize)
        .limit(pageSize);
    return new Page(
        page,
        pageSize,
        total,
        mongo.find(query, MongoEvent.class).stream()
            .map(
                e ->
                    new Entry(
                        e.id(),
                        e.requestId(),
                        e.menu(),
                        e.actorId(),
                        e.actorName(),
                        e.systemCode(),
                        e.httpMethod(),
                        e.path(),
                        e.kind(),
                        e.operation(),
                        e.elapsedMs(),
                        e.status(),
                        e.at()))
            .toList());
  }
}
