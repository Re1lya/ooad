package com.cdwy.permission.infrastructure.logging.mongo;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** 只保存服务端白名单元数据；不设请求体、参数、异常文本或认证头字段。 */
@Document("request_events")
public record MongoEvent(
    @Id
    String id,
    String requestId,
    String menu,
    String actorId,
    String actorName,
    String systemCode,
    String httpMethod,
    String path,
    String kind,
    String operation,
    long elapsedMs,
    int status,
    Instant at) {}
