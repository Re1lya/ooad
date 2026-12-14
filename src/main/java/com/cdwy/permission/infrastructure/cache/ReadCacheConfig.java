package com.cdwy.permission.infrastructure.cache;

import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.cache.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.*;

/** 可选 Redis 读缓存；字符串 JSON 不携带任意 Java 类型信息，缓存五分钟过期。 */
@Configuration
@EnableCaching
@ConditionalOnProperty(name = "permission.cache.enabled", havingValue = "true")
public class ReadCacheConfig {
  /** 使用固定命名空间和 JSON 字符串；显式同步写入，提交后驱逐完成才返回。 */
  @Bean
  RedisCacheManager permissionCacheManager(RedisConnectionFactory connection) {
    RedisCacheConfiguration defaults =
        RedisCacheConfiguration.defaultCacheConfig()
            .entryTtl(Duration.ofMinutes(5))
            .disableCachingNullValues()
            .serializeValuesWith(
                RedisSerializationContext.SerializationPair.fromSerializer(
                    new StringRedisSerializer()));
    return RedisCacheManager.builder(
            RedisCacheWriter.create(connection, config -> config.immediateWrites()))
        .cacheDefaults(defaults)
        .initialCacheNames(java.util.Set.of("permission-reads"))
        .enableStatistics()
        .build();
  }
}
