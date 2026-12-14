package com.cdwy.permission;

import org.springframework.test.context.TestPropertySource;

/** DDD 路线执行相同的 FR-46～48 行为验收。 */
@TestPropertySource(
    properties = {
      "app.backend-strategy=ddd",
      "permission.mongo.enabled=true",
      "permission.mongo.uri=mongodb://127.0.0.1:37017/task06",
      "permission.cache.enabled=true",
      "spring.data.redis.port=36379",
      "spring.data.redis.timeout=500ms"
    })
class DddMongoRedisTests extends MongoRedisTests {
  @Override
  String layer() {
    return "DDD-Application";
  }
}
