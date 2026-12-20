package com.cdwy.permission.infrastructure.integrity;

import java.time.LocalDateTime;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/** 仅用于已核对、尚未加密与签名的整库离线升级。 */
public final class LegacyUpgrade {
  private LegacyUpgrade() {}

  /** 只从进程配置读取数据库连接和两把独立密钥，不启动 Web、JPA 或管理员初始化。 */
  public static void run() {
    StandardEnvironment env = new StandardEnvironment();
    DriverManagerDataSource source = new DriverManagerDataSource(
        env.getRequiredProperty("permission.db.url"),
        env.getRequiredProperty("permission.db.username"),
        env.getRequiredProperty("permission.db.password"));
    TransactionTemplate tx = new TransactionTemplate(
        new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
    Protection crypto = new Protection(env);
    tx.executeWithoutResult(status -> apply(new JdbcTemplate(source), crypto));
  }

  public static void apply(JdbcTemplate db, Protection crypto) {
    if (!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
      throw new IllegalStateException("升级需要独立事务");
    Integer existing = db.queryForObject("""
        select (select count(*) from sys_user u left join sys_account a on a.user_id=u.id
                where u.signature is not null or u.display_name like 'v1:%'
                   or u.phone like 'v1:%' or a.user_id is null)
             + (select count(*) from sys_user_role where signature is not null)
             + (select count(*) from sys_role_permission where signature is not null)
        """, Integer.class);
    if (existing != 0) throw new IllegalStateException("发现已处理的记录或人员缺少账号，终止升级");

    db.query("select u.*, a.username, a.password_hash from sys_user u join sys_account a on a.user_id=u.id for update",
        (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
          long id = rs.getLong("id");
          String name = rs.getString("display_name");
          String phone = rs.getString("phone");
          // 对应 Hibernate UTC 时区下的 DATETIME(6)。
          LocalDateTime expires = rs.getObject("expires_at", LocalDateTime.class);
          String signature = crypto.sign("sys_user", id, rs.getString("username"),
              rs.getString("password_hash"), name, phone, rs.getBoolean("enabled"),
              rs.getBoolean("administrator"), rs.getLong("credential_version"), rs.getString("person_type"),
              expires == null ? null : expires.toInstant(java.time.ZoneOffset.UTC),
              rs.getObject("department_id", Long.class), rs.getString("company_name"),
              rs.getString("job_title"), rs.getString("source_department"));
          check(db.update("update sys_user set display_name=?, phone=?, signature=? where id=? and signature is null",
              crypto.encrypt(name), crypto.encrypt(phone), signature, id));
        });
    signEdges(db, crypto, "sys_user_role", "user_id,role_id");
    signEdges(db, crypto, "sys_role_permission", "role_id,permission_id");
  }

  private static void signEdges(JdbcTemplate db, Protection crypto, String table, String columns) {
    db.query("select id," + columns + " from " + table + " for update",
        (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
          long id = rs.getLong(1);
          String signature = crypto.sign(table, id, rs.getLong(2), rs.getLong(3));
          check(db.update("update " + table + " set signature=? where id=? and signature is null", signature, id));
        });
  }

  private static void check(int updated) {
    if (updated != 1) throw new IllegalStateException("旧记录发生变化，终止升级");
  }
}
