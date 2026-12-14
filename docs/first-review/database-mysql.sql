-- 第一轮检查整改分支；MySQL 8.0.16+；请先选择一个全新的空 schema。
-- 本脚本不删除、覆盖或迁移旧库。不要对原 38 表数据库运行。
-- 14 张持久化表，17 个外键；JWT 不建立登录会话表。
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
