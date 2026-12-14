package com.cdwy.permission.infrastructure.cache;

import com.cdwy.permission.infrastructure.integrity.Protection;
import com.cdwy.permission.service.port.identity.ApplicationIdentityUseCase;
import com.cdwy.permission.service.port.rbac.AuthorizationUseCase;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.*;
import org.aspectj.lang.annotation.*;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.Cache;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;
import org.springframework.web.context.request.*;
import tools.jackson.databind.json.JsonMapper;

/** 两套实现共用缓存边界；命中只省领域计算，SQL 版本和账号检查始终执行。 */
@Aspect
@Component
@Order(0)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "permission.cache.enabled", havingValue = "true")
public class ReadCacheAspect {
  private final ReadSnapshot snapshot;
  private final RedisCacheManager manager;
  private final JsonMapper json;
  private final Protection protection;

  @Value("${app.backend-strategy:structured}")
  private String strategy;

  /** 仅缓存无副作用的五类用例，目录额外从当前请求取得用户隔离键。 */
  @Around("execution(public * com.cdwy.permission.service..*(..))")
  public Object read(ProceedingJoinPoint point) throws Throwable {
    String method = point.getSignature().getName();
    Object target = point.getTarget();
    boolean identity =
        target instanceof ApplicationIdentityUseCase
            && Set.of("current", "permitted", "apiPermission", "departments").contains(method);
    boolean menu = target instanceof AuthorizationUseCase && method.equals("menu");
    if (!identity && !menu) return point.proceed();
    ServletRequestAttributes request =
        RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes r
            ? r
            : null;
    Long user = point.getArgs().length > 0 && point.getArgs()[0] instanceof Long id ? id : null;
    if (method.equals("departments"))
      user =
          request == null
              ? null
              : com.cdwy.permission.config.CurrentUser.from(request.getRequest()).id();
    if (!snapshot.usable(user)) return point.proceed();
    String before = snapshot.version();
    String key =
        strategy
            + ":"
            + user
            + ":"
            + method
            + ":"
            + protection.sign(json.writeValueAsString(point.getArgs()))
            + ":"
            + before;
    Cache cache = manager.getCache("permission-reads");
    String stored = null;
    try {
      stored = cache.get(key, String.class);
    } catch (org.springframework.dao.DataAccessException unavailable) {
      /* Redis 故障时回到实时用例。 */
    }
    if (stored != null) {
      try {
        Object value =
            json.readValue(
                stored,
                json.getTypeFactory()
                    .constructType(
                        ((MethodSignature) point.getSignature())
                            .getMethod()
                            .getGenericReturnType()));
        if (request != null) request.getResponse().setHeader("X-Read-Cache", "HIT");
        return value;
      } catch (tools.jackson.core.JacksonException invalid) {
        cache.evict(key);
      }
    }
    Object value = point.proceed();
    // 数据在计算过程中改变时不回填，旧请求不能污染新版本缓存。
    if (before.equals(snapshot.version())) {
      try {
        cache.put(key, json.writeValueAsString(value));
      } catch (org.springframework.dao.DataAccessException unavailable) {
        /* 不改变业务结果。 */
      }
    }
    if (request != null) request.getResponse().setHeader("X-Read-Cache", "MISS");
    return value;
  }

  /** 任意业务写入在最外层事务提交后清理；覆盖同步、重签、状态、授权、改密和退出。 */
  @Around(
      "execution(public * com.cdwy.permission.service..*(..)) || execution(public *"
          + " com.cdwy.permission.infrastructure.integrity.IntegrityService.resign(..))")
  public Object invalidate(ProceedingJoinPoint point) throws Throwable {
    String name = point.getSignature().getName();
    boolean write =
        Set.of(
                "create",
                "update",
                "delete",
                "status",
                "enable",
                "disable",
                "setStatus",
                "grantRole",
                "revokeRole",
                "grantPermission",
                "revokePermission",
                "inherit",
                "removeInheritance",
                "bind",
                "unbind",
                "changePassword",
                "password",
                "resetPassword",
                "logout",
                "sync",
                "importData",
                "synchronize",
                "resign",
                "initialize",
                "commit",
                "remove")
            .contains(name);
    if (!write) return point.proceed();
    Object result = point.proceed();
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              clear();
            }
          });
    } else clear();
    return result;
  }

  /** 清理失败不放宽授权：下次请求仍必须核对数据库版本。 */
  private void clear() {
    try {
      manager.getCache("permission-reads").invalidate();
    } catch (org.springframework.dao.DataAccessException unavailable) {
      /* TTL 回收旧版本。 */
    }
  }
}
