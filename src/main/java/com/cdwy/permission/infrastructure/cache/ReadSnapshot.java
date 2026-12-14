package com.cdwy.permission.infrastructure.cache;

import com.cdwy.permission.infrastructure.integrity.Protection;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 从 SQL 真值生成授权版本，涵盖直接 SQL 篡改；只输出 HMAC 摘要，不输出行或密钥。 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "permission.cache.enabled", havingValue = "true")
public class ReadSnapshot {
  private final JdbcTemplate jdbc;
  private final Protection protection;
  private static final List<String> TABLES =
      List.of(
          "sys_user",
          "sys_account",
          "sys_role",
          "biz_system",
          "sys_permission",
          "api_resource",
          "sys_user_role",
          "sys_role_permission",
          "permission_api",
          "sys_role_hierarchy",
          "sys_department",
          "sys_rbac_constraint",
          "sys_rbac_member");

  /** 固定表名、固定排序；字段变更、删除、重签与直接 SQL 都会产生新版本。 */
  public String version() {
    List<String> state = new ArrayList<>();
    for (String table : TABLES) {
      state.add(table);
      jdbc.query(
          "select * from "
              + table
              + " order by "
              + (table.equals("sys_account") ? "user_id" : "id"),
          (org.springframework.jdbc.core.RowCallbackHandler)
              rs -> {
                int columns = rs.getMetaData().getColumnCount();
                for (int i = 1; i <= columns; i++) {
                  Object value = rs.getObject(i);
                  state.add(
                      protection.sign(
                          value instanceof byte[] bytes
                              ? java.util.HexFormat.of().formatHex(bytes)
                              : value));
                }
              });
    }
    return protection.sign(state.toArray());
  }

  /** 时间流逝也会使账号失效，不能只依赖字段版本；HTTP 另逐次验证凭证与签名。 */
  public boolean usable(Long user) {
    if (user == null) return false;
    return Boolean.TRUE.equals(
        jdbc.query(
            "select enabled, expires_at from sys_user where id=?",
            rs -> {
              if (!rs.next()) return false;
              java.sql.Timestamp expiry = rs.getTimestamp("expires_at");
              return rs.getBoolean("enabled")
                  && (expiry == null || expiry.toInstant().isAfter(java.time.Instant.now()));
            },
            user));
  }
}
