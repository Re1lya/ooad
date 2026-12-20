package com.cdwy.permission.infrastructure.cache;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;

/**
 * 读写事务提交后清空读缓存。监听事务管理器，不按方法名判断，批量启停、重签、导入等任何写入都会触发；只读事务不清理。
 * 版本键已保证不会读到旧值，这里在提交后同步回收旧条目。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "permission.cache.enabled", havingValue = "true")
public class ReadCacheEviction implements TransactionExecutionListener {
  private final RedisCacheManager manager;

  @Override
  public void afterCommit(TransactionExecution transaction, Throwable commitFailure) {
    if (transaction.isReadOnly()) return;
    try {
      manager.getCache("permission-reads").invalidate();
    } catch (DataAccessException unavailable) {
      /* Redis 故障不影响已提交的写入；旧条目的版本已失效，随 TTL 回收。 */
    }
  }
}
