package com.cdwy.permission.service.port.audit;

import java.time.Instant;
import java.util.List;

/** 运维日志查询端口，与业务审计原有 SQL 记录分开。 */
public interface OperationalLogUseCase {
  /** 白名单查询条件；分页边界由 API 验证。 */
  Page query(String requestId, String kind, String systemCode, int page, int pageSize);

  /** 脱敏后的运维日志元数据。 */
  record Entry(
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

  /** 从一开始的分页结果。 */
  record Page(int page, int pageSize, long total, List<Entry> items) {}
}
