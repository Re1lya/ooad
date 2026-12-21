package com.cdwy.permission.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.test.context.TestPropertySource;

/** 与线上一致，打开 MongoDB 操作日志和 Redis 读缓存。 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@TestPropertySource(
    properties = {
      "permission.mongo.enabled=true",
      "permission.mongo.uri=mongodb://127.0.0.1:37017/task06",
      "permission.cache.enabled=true",
      "spring.data.redis.port=36379",
      "spring.data.redis.timeout=500ms"
    })
public @interface ReadCacheEnabled {}
