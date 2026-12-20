package com.cdwy.permission.support;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * FR-46、FR-47、FR-48 集成测试基类：在统一身份夹具基础上启用真实 MongoDB 日志与 Redis 读缓存。
 */
@TestPropertySource(
    properties = {
      "permission.mongo.enabled=true",
      "permission.mongo.uri=mongodb://127.0.0.1:37017/task06",
      "permission.cache.enabled=true",
      "spring.data.redis.port=36379",
      "spring.data.redis.timeout=500ms"
    })
public abstract class MongoRedisTestSupport extends IdentityTestSupport {
  @Autowired
  protected ApplicationContext context;

  /** 返回当前测试上下文的 MongoTemplate。 */
  protected MongoTemplate mongo() {
    return context.getBean(MongoTemplate.class);
  }

  /** 返回当前测试上下文的 RedisConnectionFactory。 */
  protected RedisConnectionFactory redis() {
    return context.getBean(RedisConnectionFactory.class);
  }

  /** 校验权限查询响应的缓存命中标记与授权结论。 */
  protected void assertRead(String path, String cache, boolean allowed) throws Exception {
    MvcResult output = call("GET", path, teacher, null, 200);
    assertEquals(cache, output.getResponse().getHeader("X-Read-Cache"), path);
    assertEquals(allowed, result(output).get("allowed").asBoolean(), path);
  }
}
