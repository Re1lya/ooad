-- 先停服备份、离线核对旧记录，执行一次。旧记录在显式回填前不生效。
ALTER TABLE sys_user MODIFY display_name VARCHAR(768) NOT NULL, MODIFY phone VARCHAR(256) NULL, ADD signature VARCHAR(64) NULL;
ALTER TABLE sys_user_role ADD signature VARCHAR(64) NULL;
ALTER TABLE sys_role_permission ADD signature VARCHAR(64) NULL;
CREATE TABLE sys_rbac_constraint (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  kind VARCHAR(32) NOT NULL,
  scope VARCHAR(32) NOT NULL,
  maximum INT NULL,
  enabled BIT(1) NOT NULL
) ENGINE=InnoDB;
CREATE TABLE sys_rbac_member (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  constraint_id BIGINT NOT NULL,
  role_id BIGINT NULL,
  permission_id BIGINT NULL,
  CONSTRAINT fk_rule FOREIGN KEY (constraint_id) REFERENCES sys_rbac_constraint(id),
  CONSTRAINT fk_rule_role FOREIGN KEY (role_id) REFERENCES sys_role(id),
  CONSTRAINT fk_rule_permission FOREIGN KEY (permission_id) REFERENCES sys_permission(id)
) ENGINE=InnoDB;
