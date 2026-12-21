package com.cdwy.permission.ddd;

import com.cdwy.permission.fr.Fr47RedisReadCacheTests;
import org.springframework.test.context.TestPropertySource;

/** FR-47 Redis 读缓存命中与隔离 的 DDD 路线验收测试：复用对应结构化用例并在 ddd 模式下重跑。 */
@TestPropertySource(properties = "app.backend-strategy=ddd")
public class DddFr47RedisReadCacheTests extends Fr47RedisReadCacheTests {
  /** DDD 路线的应用服务日志层名。 */
  @Override
  protected String layer() {
    return "DDD-Application";
  }
}
