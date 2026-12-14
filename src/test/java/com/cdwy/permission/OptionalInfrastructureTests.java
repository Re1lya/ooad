package com.cdwy.permission;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

/** FR-46～47：H2 默认演示模式无外部日志与缓存依赖。 */
@SpringBootTest(
    properties = {
      "permission.jwt.secret=optional-infrastructure-test-secret-32-bytes",
      "permission.mongo.enabled=false",
      "permission.cache.enabled=false"
    })
class OptionalInfrastructureTests {
  @Autowired
  ApplicationContext context;

  /** 不建立 Mongo 客户端或 Redis 读缓存，保持 H2 自动建表启动。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-46 默认 H2 模式不装配 Mongo 和 Redis 业务基础设施")
  void FR46_h2NeedsNoExternalInfrastructure() {
    assertFalse(context.containsBean("mongoClient"));
    assertFalse(context.containsBean("mongoEventRepository"));
    assertFalse(context.containsBean("mongoJournal"));
    assertFalse(context.containsBean("permissionCacheManager"));
    assertFalse(context.containsBean("operationalLogController"));
    assertNotNull(context.getBean(javax.sql.DataSource.class));
  }
}
