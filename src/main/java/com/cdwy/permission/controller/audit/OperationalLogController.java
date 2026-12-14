package com.cdwy.permission.controller.audit;

import com.cdwy.permission.config.BusinessAccess;
import com.cdwy.permission.service.port.audit.OperationalLogUseCase;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

/** 运维日志分页查询，仅有控制台审计查看权限的用户可访问。 */
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name = "permission.mongo.enabled", havingValue = "true")
@BusinessAccess(BusinessAccess.CONSOLE)
@RequestMapping("/api/observability/logs")
public class OperationalLogController {
  private final OperationalLogUseCase logs;

  /** 只接受普通字符串筛选，避免 Mongo 运算符和无限列表。 */
  @GetMapping
  public com.cdwy.permission.vo.audit.OperationalLogPageVO query(
      @RequestParam(required = false)
      @Pattern(regexp = "[a-f0-9]{8}")
      String requestId,
      @RequestParam(required = false)
      @Pattern(regexp = "REQUEST|LAYER|AUDIT")
      String kind,
      @RequestParam(required = false)
      @Size(max = 64)
      String systemCode,
      @RequestParam(defaultValue = "1")
      @Min(1)
      int page,
      @RequestParam(defaultValue = "20")
      @Min(1)
      @Max(100)
      int pageSize) {
    return com.cdwy.permission.vo.audit.OperationalLogPageVO.from(
        logs.query(requestId, kind, systemCode, page, pageSize));
  }
}
