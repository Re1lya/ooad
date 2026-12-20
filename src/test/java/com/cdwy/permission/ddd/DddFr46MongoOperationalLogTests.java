package com.cdwy.permission.ddd;

import com.cdwy.permission.fr.Fr46MongoOperationalLogTests;
import org.springframework.test.context.TestPropertySource;

/** FR-46 MongoDB 操作与请求日志 的 DDD 路线验收测试：复用对应结构化用例并在 ddd 模式下重跑。 */
@TestPropertySource(
    properties = {
      "app.backend-strategy=ddd",
      "permission.mongo.enabled=true",
      "permission.mongo.uri=mongodb://127.0.0.1:37017/task06",
      "permission.cache.enabled=true",
      "spring.data.redis.port=36379",
      "spring.data.redis.timeout=500ms"
    })
public class DddFr46MongoOperationalLogTests extends Fr46MongoOperationalLogTests {
  /** DDD 路线的应用服务日志层名。 */
  @Override
  protected String layer() {
    return "DDD-Application";
  }
}
