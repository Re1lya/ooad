package com.cdwy.permission.infrastructure.logging.mongo;

import com.mongodb.client.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

/** 显式启用才连接 MongoDB，默认演示环境不创建客户端。 */
@Configuration
@ConditionalOnProperty(name = "permission.mongo.enabled", havingValue = "true")
@EnableMongoRepositories(basePackageClasses = MongoEventRepository.class)
public class MongoLoggingConfig {
  /** 限制连接等待，Mongo 故障不会长时间占用请求线程。 */
  @Bean(destroyMethod = "close")
  MongoClient mongoClient(
      @Value("${permission.mongo.uri:mongodb://127.0.0.1:27017/permission_logs}")
      String uri) {
    com.mongodb.ConnectionString connection = new com.mongodb.ConnectionString(uri);
    return MongoClients.create(
        com.mongodb.MongoClientSettings.builder()
            .applyConnectionString(connection)
            .applyToClusterSettings(
                b -> b.serverSelectionTimeout(300, java.util.concurrent.TimeUnit.MILLISECONDS))
            .applyToSocketSettings(
                b ->
                    b.connectTimeout(300, java.util.concurrent.TimeUnit.MILLISECONDS)
                        .readTimeout(500, java.util.concurrent.TimeUnit.MILLISECONDS))
            .build());
  }

  /** 数据库由 URI 指定，拒绝遗漏以免写错库。 */
  @Bean
  MongoTemplate mongoTemplate(
      MongoClient client,
      @Value("${permission.mongo.uri:mongodb://127.0.0.1:27017/permission_logs}")
      String uri) {
    return new MongoTemplate(
        client,
        java.util.Objects.requireNonNull(new com.mongodb.ConnectionString(uri).getDatabase()));
  }
}
