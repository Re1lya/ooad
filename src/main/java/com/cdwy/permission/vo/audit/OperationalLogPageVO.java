package com.cdwy.permission.vo.audit;

import com.cdwy.permission.service.port.audit.OperationalLogUseCase;
import java.time.Instant;
import java.util.List;

/** 运维日志分页响应，不暴露 Mongo 文档或驱动类型。 */
public record OperationalLogPageVO(int page, int pageSize, long total, List<EntryVO> items) {
  /** 日志元数据响应。 */
  public record EntryVO(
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

  /** 不可变 record 按字段显式构造（CloneFactory 不复制 final 字段）；仅映射元数据白名单。 */
  public static OperationalLogPageVO from(OperationalLogUseCase.Page page) {
    return new OperationalLogPageVO(
        page.page(),
        page.pageSize(),
        page.total(),
        page.items().stream()
            .map(
                e ->
                    new EntryVO(
                        e.id(),
                        e.requestId(),
                        e.menu(),
                        e.actorId(),
                        e.actorName(),
                        e.systemCode(),
                        e.httpMethod(),
                        e.path(),
                        e.kind(),
                        e.operation(),
                        e.elapsedMs(),
                        e.status(),
                        e.at()))
            .toList());
  }
}
