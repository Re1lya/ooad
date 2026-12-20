package com.cdwy.permission.ddd;

import com.cdwy.permission.fr.Fr48ReadCacheInvalidationTests;
import org.springframework.test.context.TestPropertySource;

/** FR-48 读缓存变更与事务提交失效 的 DDD 路线验收测试：复用对应结构化用例并在 ddd 模式下重跑。 */
@TestPropertySource(
    properties = {
      "app.backend-strategy=ddd",
      "permission.mongo.enabled=true",
      "permission.mongo.uri=mongodb://127.0.0.1:37017/task06",
      "permission.cache.enabled=true",
      "spring.data.redis.port=36379",
      "spring.data.redis.timeout=500ms"
    })
public class DddFr48ReadCacheInvalidationTests extends Fr48ReadCacheInvalidationTests {
  /** DDD 路线的应用服务日志层名。 */
  @Override
  protected String layer() {
    return "DDD-Application";
  }
}
