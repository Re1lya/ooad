-- 第一轮检查整改分支；MySQL 8.0.29+；请先选择一个全新的空 schema。
-- 本脚本不删除、覆盖或迁移旧库。不要对原 38 表数据库运行。
-- 14 张持久化表，17 个外键，另有文末由触发器维护的授权数据版本表；JWT 不建立登录会话表。
-- 时间以 UTC 写入 datetime(6)，业务有效期由 PERMISSION_POLICY_ZONE 解释。

CREATE TABLE sys_department (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(128) NOT NULL,
    code VARCHAR(64) NULL,
    parent_id BIGINT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_department_sibling UNIQUE (parent_id,name),
    CONSTRAINT uk_department_code UNIQUE (code),
    CONSTRAINT fk_department_parent FOREIGN KEY (parent_id) REFERENCES sys_department(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE sys_user (
    signature VARCHAR(64) NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    display_name VARCHAR(768) NOT NULL,
    department_id BIGINT NULL,
    company_name VARCHAR(128) NULL,
    source_department VARCHAR(128) NULL,
    job_title VARCHAR(128) NULL,
    phone VARCHAR(256) NULL,
    person_type ENUM('EMPLOYEE','EXTERNAL','TEMPORARY') NOT NULL,
    expires_at DATETIME(6) NULL,
    enabled BIT(1) NOT NULL DEFAULT 1,
    administrator BIT(1) NOT NULL DEFAULT 0,
    credential_version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT fk_user_department FOREIGN KEY (department_id) REFERENCES sys_department(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE sys_account (
    user_id BIGINT NOT NULL,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT uk_account_username UNIQUE (username),
    CONSTRAINT fk_account_user FOREIGN KEY (user_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE sys_role (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(255) NULL,
    enabled BIT(1) NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    CONSTRAINT uk_role_code UNIQUE (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE biz_system (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    base_url VARCHAR(255) NULL,
    enabled BIT(1) NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    CONSTRAINT uk_system_code UNIQUE (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE sys_permission (
    id BIGINT NOT NULL AUTO_INCREMENT,
    system_id BIGINT NOT NULL,
    code VARCHAR(128) NOT NULL,
    name VARCHAR(128) NOT NULL,
    type ENUM('BUTTON','MENU') NOT NULL,
    menu_path VARCHAR(255) NULL,
    parent_id BIGINT NULL,
    active BIT(1) NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    CONSTRAINT uk_permission_code UNIQUE (code),
    CONSTRAINT fk_permission_system FOREIGN KEY (system_id) REFERENCES biz_system(id),
    CONSTRAINT fk_permission_parent FOREIGN KEY (parent_id) REFERENCES sys_permission(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE api_resource (
    id BIGINT NOT NULL AUTO_INCREMENT,
    system_id BIGINT NOT NULL,
    name VARCHAR(128) NOT NULL,
    code VARCHAR(64) NULL,
    operation_id VARCHAR(128) NULL,
    method VARCHAR(8) NOT NULL,
    path VARCHAR(255) NOT NULL,
    active BIT(1) NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    CONSTRAINT uk_api_route UNIQUE (system_id,method,path),
    CONSTRAINT uk_api_operation UNIQUE (system_id,operation_id),
    CONSTRAINT fk_resource_system FOREIGN KEY (system_id) REFERENCES biz_system(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE sys_user_role (
    signature VARCHAR(64) NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_sys_user_role UNIQUE (user_id,role_id),
    CONSTRAINT fk_user_role_user FOREIGN KEY (user_id) REFERENCES sys_user(id),
    CONSTRAINT fk_user_role_role FOREIGN KEY (role_id) REFERENCES sys_role(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE sys_role_permission (
    signature VARCHAR(64) NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_sys_role_permission UNIQUE (role_id,permission_id),
    CONSTRAINT fk_role_permission_role FOREIGN KEY (role_id) REFERENCES sys_role(id),
    CONSTRAINT fk_role_permission_permission FOREIGN KEY (permission_id) REFERENCES sys_permission(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE permission_api (
    id BIGINT NOT NULL AUTO_INCREMENT,
    permission_id BIGINT NOT NULL,
    resource_id BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_permission_api UNIQUE (permission_id,resource_id),
    CONSTRAINT fk_permission_api_permission FOREIGN KEY (permission_id) REFERENCES sys_permission(id),
    CONSTRAINT fk_permission_api_resource FOREIGN KEY (resource_id) REFERENCES api_resource(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

-- RBAC1：角色继承边，高级角色获得 inherited_role_id 的权限。
CREATE TABLE sys_role_hierarchy (
  id BIGINT NOT NULL AUTO_INCREMENT,
  senior_role_id BIGINT NOT NULL,
  inherited_role_id BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_role_hierarchy (senior_role_id, inherited_role_id),
  CONSTRAINT fk_hierarchy_senior FOREIGN KEY (senior_role_id) REFERENCES sys_role(id),
  CONSTRAINT fk_hierarchy_inherited FOREIGN KEY (inherited_role_id) REFERENCES sys_role(id),
  CONSTRAINT ck_hierarchy_distinct CHECK (senior_role_id <> inherited_role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

-- 审计日志（技术记录，不属于核心业务 ER）：接入应用写入的关键操作与本系统的角色继承变更。
-- 不设外键，操作人与应用以快照保存，删除账号或应用后仍可追溯。
CREATE TABLE sys_audit_log (
  id BIGINT NOT NULL AUTO_INCREMENT,
  system_code VARCHAR(64) NOT NULL,
  request_id VARCHAR(64) NULL,
  occurred_at DATETIME(6) NOT NULL,
  actor_id BIGINT NULL,
  actor_name VARCHAR(128) NULL,
  actor_roles VARCHAR(255) NULL,
  type VARCHAR(64) NOT NULL,
  object_type VARCHAR(64) NULL,
  object_id VARCHAR(128) NULL,
  target VARCHAR(255) NULL,
  before_json VARCHAR(4000) NULL,
  after_json VARCHAR(4000) NULL,
  term_id VARCHAR(128) NULL,
  course_id VARCHAR(128) NULL,
  class_id VARCHAR(128) NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_audit_request UNIQUE (system_code,request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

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

-- 授权数据版本（读缓存用）：下列 13 张授权相关表各一行。每张表的增删改触发器把本表版本写成新的 UUID_SHORT，
-- 新值从不重复，事务回滚时随数据一起恢复。读缓存只查这 13 行就能发现任何已提交的变化，包括直接 SQL。
-- 开启 binlog 时，建触发器的账号需要 SUPER 权限，或者服务器设置 log_bin_trust_function_creators=1。
-- INSERT IGNORE 与 IF NOT EXISTS 让本段在已有库上重复执行时跳过已有对象（需 MySQL 8.0.29+）。
CREATE TABLE sys_data_version (
    table_name VARCHAR(64) NOT NULL,
    version BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (table_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

INSERT IGNORE INTO sys_data_version (table_name, version) VALUES
    ('api_resource', UUID_SHORT()),
    ('biz_system', UUID_SHORT()),
    ('permission_api', UUID_SHORT()),
    ('sys_account', UUID_SHORT()),
    ('sys_department', UUID_SHORT()),
    ('sys_permission', UUID_SHORT()),
    ('sys_rbac_constraint', UUID_SHORT()),
    ('sys_rbac_member', UUID_SHORT()),
    ('sys_role', UUID_SHORT()),
    ('sys_role_hierarchy', UUID_SHORT()),
    ('sys_role_permission', UUID_SHORT()),
    ('sys_user', UUID_SHORT()),
    ('sys_user_role', UUID_SHORT());

CREATE TRIGGER IF NOT EXISTS trg_api_resource_ai AFTER INSERT ON api_resource FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'api_resource';
CREATE TRIGGER IF NOT EXISTS trg_api_resource_au AFTER UPDATE ON api_resource FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'api_resource';
CREATE TRIGGER IF NOT EXISTS trg_api_resource_ad AFTER DELETE ON api_resource FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'api_resource';
CREATE TRIGGER IF NOT EXISTS trg_biz_system_ai AFTER INSERT ON biz_system FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'biz_system';
CREATE TRIGGER IF NOT EXISTS trg_biz_system_au AFTER UPDATE ON biz_system FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'biz_system';
CREATE TRIGGER IF NOT EXISTS trg_biz_system_ad AFTER DELETE ON biz_system FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'biz_system';
CREATE TRIGGER IF NOT EXISTS trg_permission_api_ai AFTER INSERT ON permission_api FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'permission_api';
CREATE TRIGGER IF NOT EXISTS trg_permission_api_au AFTER UPDATE ON permission_api FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'permission_api';
CREATE TRIGGER IF NOT EXISTS trg_permission_api_ad AFTER DELETE ON permission_api FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'permission_api';
CREATE TRIGGER IF NOT EXISTS trg_sys_account_ai AFTER INSERT ON sys_account FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_account';
CREATE TRIGGER IF NOT EXISTS trg_sys_account_au AFTER UPDATE ON sys_account FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_account';
CREATE TRIGGER IF NOT EXISTS trg_sys_account_ad AFTER DELETE ON sys_account FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_account';
CREATE TRIGGER IF NOT EXISTS trg_sys_department_ai AFTER INSERT ON sys_department FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_department';
CREATE TRIGGER IF NOT EXISTS trg_sys_department_au AFTER UPDATE ON sys_department FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_department';
CREATE TRIGGER IF NOT EXISTS trg_sys_department_ad AFTER DELETE ON sys_department FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_department';
CREATE TRIGGER IF NOT EXISTS trg_sys_permission_ai AFTER INSERT ON sys_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_permission';
CREATE TRIGGER IF NOT EXISTS trg_sys_permission_au AFTER UPDATE ON sys_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_permission';
CREATE TRIGGER IF NOT EXISTS trg_sys_permission_ad AFTER DELETE ON sys_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_permission';
CREATE TRIGGER IF NOT EXISTS trg_sys_rbac_constraint_ai AFTER INSERT ON sys_rbac_constraint FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_constraint';
CREATE TRIGGER IF NOT EXISTS trg_sys_rbac_constraint_au AFTER UPDATE ON sys_rbac_constraint FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_constraint';
CREATE TRIGGER IF NOT EXISTS trg_sys_rbac_constraint_ad AFTER DELETE ON sys_rbac_constraint FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_constraint';
CREATE TRIGGER IF NOT EXISTS trg_sys_rbac_member_ai AFTER INSERT ON sys_rbac_member FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_member';
CREATE TRIGGER IF NOT EXISTS trg_sys_rbac_member_au AFTER UPDATE ON sys_rbac_member FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_member';
CREATE TRIGGER IF NOT EXISTS trg_sys_rbac_member_ad AFTER DELETE ON sys_rbac_member FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_member';
CREATE TRIGGER IF NOT EXISTS trg_sys_role_ai AFTER INSERT ON sys_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role';
CREATE TRIGGER IF NOT EXISTS trg_sys_role_au AFTER UPDATE ON sys_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role';
CREATE TRIGGER IF NOT EXISTS trg_sys_role_ad AFTER DELETE ON sys_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role';
CREATE TRIGGER IF NOT EXISTS trg_sys_role_hierarchy_ai AFTER INSERT ON sys_role_hierarchy FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_hierarchy';
CREATE TRIGGER IF NOT EXISTS trg_sys_role_hierarchy_au AFTER UPDATE ON sys_role_hierarchy FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_hierarchy';
CREATE TRIGGER IF NOT EXISTS trg_sys_role_hierarchy_ad AFTER DELETE ON sys_role_hierarchy FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_hierarchy';
CREATE TRIGGER IF NOT EXISTS trg_sys_role_permission_ai AFTER INSERT ON sys_role_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_permission';
CREATE TRIGGER IF NOT EXISTS trg_sys_role_permission_au AFTER UPDATE ON sys_role_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_permission';
CREATE TRIGGER IF NOT EXISTS trg_sys_role_permission_ad AFTER DELETE ON sys_role_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_permission';
CREATE TRIGGER IF NOT EXISTS trg_sys_user_ai AFTER INSERT ON sys_user FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user';
CREATE TRIGGER IF NOT EXISTS trg_sys_user_au AFTER UPDATE ON sys_user FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user';
CREATE TRIGGER IF NOT EXISTS trg_sys_user_ad AFTER DELETE ON sys_user FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user';
CREATE TRIGGER IF NOT EXISTS trg_sys_user_role_ai AFTER INSERT ON sys_user_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user_role';
CREATE TRIGGER IF NOT EXISTS trg_sys_user_role_au AFTER UPDATE ON sys_user_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user_role';
CREATE TRIGGER IF NOT EXISTS trg_sys_user_role_ad AFTER DELETE ON sys_user_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user_role';
