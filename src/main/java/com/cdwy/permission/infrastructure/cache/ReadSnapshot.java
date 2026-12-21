package com.cdwy.permission.infrastructure.cache;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 授权数据版本。13 张授权相关表的触发器在每次增删改后把本表版本写成新的 UUID_SHORT，直接 SQL 修改同样触发；
 * 读取只查 13 行的 sys_data_version，不再扫描业务表。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "permission.cache.enabled", havingValue = "true")
public class ReadSnapshot {
  private final JdbcTemplate jdbc;

  /**
   * 各表版本按表名拼接后取 SHA-256。新版本值从不重复：事务回滚时版本随数据恢复到旧值，之后的修改也不会与回滚掉的版本相撞。
   */
  public String version() {
    return jdbc.queryForObject(
        "select sha2(group_concat(table_name, ':', version order by table_name), 256)"
            + " from sys_data_version",
        String.class);
  }

  /** 时间流逝也会使账号失效，不能只依赖字段版本；HTTP 另逐次验证凭证与签名。 */
  public boolean usable(Long user) {
    if (user == null) return false;
    return Boolean.TRUE.equals(
        jdbc.query(
            "select enabled, expires_at from sys_user where id=?",
            rs -> {
              if (!rs.next()) return false;
              // 与 Hibernate 一致，按 UTC 解读 DATETIME(6)，不随 JVM 时区变化。
              java.time.LocalDateTime expiry =
                  rs.getObject("expires_at", java.time.LocalDateTime.class);
              return rs.getBoolean("enabled")
                  && (expiry == null
                      || expiry.toInstant(java.time.ZoneOffset.UTC).isAfter(java.time.Instant.now()));
            },
            user));
  }
}
