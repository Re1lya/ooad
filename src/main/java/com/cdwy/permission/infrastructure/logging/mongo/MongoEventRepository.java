package com.cdwy.permission.infrastructure.logging.mongo;

import org.springframework.data.mongodb.repository.MongoRepository;

/** 日志文档的 Spring Data MongoDB 仓储。 */
public interface MongoEventRepository extends MongoRepository<MongoEvent, String> {}
