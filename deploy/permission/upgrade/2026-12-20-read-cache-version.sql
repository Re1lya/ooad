-- 读缓存版本表（2026-12-20）。在权限系统库执行，例如 mysql -uroot cdwy_rbac < 本文件。
-- 可重复执行：版本表已存在时保留原有行，触发器先删后建。
-- 执行账号：开启 binlog 且 log_bin_trust_function_creators=0 时，普通账号建触发器会报 1419，
-- 所以用 MySQL root 经 docker exec 执行，触发器的 DEFINER 为 root，不改服务器参数。
-- 顺序：1 备份库  2 执行本脚本  3 核对 sys_data_version 13 行、本库触发器 39 个  4 再换新镜像。
-- 旧镜像不读版本表，先执行本脚本不影响正在运行的旧版本。应用账号需要本表的 SELECT 权限。
-- 回退：换回旧镜像即可，版本表与触发器可以保留，只是每次写入多更新一行。
CREATE TABLE IF NOT EXISTS sys_data_version (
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

DROP TRIGGER IF EXISTS trg_api_resource_ai;
CREATE TRIGGER trg_api_resource_ai AFTER INSERT ON api_resource FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'api_resource';
DROP TRIGGER IF EXISTS trg_api_resource_au;
CREATE TRIGGER trg_api_resource_au AFTER UPDATE ON api_resource FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'api_resource';
DROP TRIGGER IF EXISTS trg_api_resource_ad;
CREATE TRIGGER trg_api_resource_ad AFTER DELETE ON api_resource FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'api_resource';
DROP TRIGGER IF EXISTS trg_biz_system_ai;
CREATE TRIGGER trg_biz_system_ai AFTER INSERT ON biz_system FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'biz_system';
DROP TRIGGER IF EXISTS trg_biz_system_au;
CREATE TRIGGER trg_biz_system_au AFTER UPDATE ON biz_system FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'biz_system';
DROP TRIGGER IF EXISTS trg_biz_system_ad;
CREATE TRIGGER trg_biz_system_ad AFTER DELETE ON biz_system FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'biz_system';
DROP TRIGGER IF EXISTS trg_permission_api_ai;
CREATE TRIGGER trg_permission_api_ai AFTER INSERT ON permission_api FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'permission_api';
DROP TRIGGER IF EXISTS trg_permission_api_au;
CREATE TRIGGER trg_permission_api_au AFTER UPDATE ON permission_api FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'permission_api';
DROP TRIGGER IF EXISTS trg_permission_api_ad;
CREATE TRIGGER trg_permission_api_ad AFTER DELETE ON permission_api FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'permission_api';
DROP TRIGGER IF EXISTS trg_sys_account_ai;
CREATE TRIGGER trg_sys_account_ai AFTER INSERT ON sys_account FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_account';
DROP TRIGGER IF EXISTS trg_sys_account_au;
CREATE TRIGGER trg_sys_account_au AFTER UPDATE ON sys_account FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_account';
DROP TRIGGER IF EXISTS trg_sys_account_ad;
CREATE TRIGGER trg_sys_account_ad AFTER DELETE ON sys_account FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_account';
DROP TRIGGER IF EXISTS trg_sys_department_ai;
CREATE TRIGGER trg_sys_department_ai AFTER INSERT ON sys_department FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_department';
DROP TRIGGER IF EXISTS trg_sys_department_au;
CREATE TRIGGER trg_sys_department_au AFTER UPDATE ON sys_department FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_department';
DROP TRIGGER IF EXISTS trg_sys_department_ad;
CREATE TRIGGER trg_sys_department_ad AFTER DELETE ON sys_department FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_department';
DROP TRIGGER IF EXISTS trg_sys_permission_ai;
CREATE TRIGGER trg_sys_permission_ai AFTER INSERT ON sys_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_permission';
DROP TRIGGER IF EXISTS trg_sys_permission_au;
CREATE TRIGGER trg_sys_permission_au AFTER UPDATE ON sys_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_permission';
DROP TRIGGER IF EXISTS trg_sys_permission_ad;
CREATE TRIGGER trg_sys_permission_ad AFTER DELETE ON sys_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_permission';
DROP TRIGGER IF EXISTS trg_sys_rbac_constraint_ai;
CREATE TRIGGER trg_sys_rbac_constraint_ai AFTER INSERT ON sys_rbac_constraint FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_constraint';
DROP TRIGGER IF EXISTS trg_sys_rbac_constraint_au;
CREATE TRIGGER trg_sys_rbac_constraint_au AFTER UPDATE ON sys_rbac_constraint FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_constraint';
DROP TRIGGER IF EXISTS trg_sys_rbac_constraint_ad;
CREATE TRIGGER trg_sys_rbac_constraint_ad AFTER DELETE ON sys_rbac_constraint FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_constraint';
DROP TRIGGER IF EXISTS trg_sys_rbac_member_ai;
CREATE TRIGGER trg_sys_rbac_member_ai AFTER INSERT ON sys_rbac_member FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_member';
DROP TRIGGER IF EXISTS trg_sys_rbac_member_au;
CREATE TRIGGER trg_sys_rbac_member_au AFTER UPDATE ON sys_rbac_member FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_member';
DROP TRIGGER IF EXISTS trg_sys_rbac_member_ad;
CREATE TRIGGER trg_sys_rbac_member_ad AFTER DELETE ON sys_rbac_member FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_rbac_member';
DROP TRIGGER IF EXISTS trg_sys_role_ai;
CREATE TRIGGER trg_sys_role_ai AFTER INSERT ON sys_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role';
DROP TRIGGER IF EXISTS trg_sys_role_au;
CREATE TRIGGER trg_sys_role_au AFTER UPDATE ON sys_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role';
DROP TRIGGER IF EXISTS trg_sys_role_ad;
CREATE TRIGGER trg_sys_role_ad AFTER DELETE ON sys_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role';
DROP TRIGGER IF EXISTS trg_sys_role_hierarchy_ai;
CREATE TRIGGER trg_sys_role_hierarchy_ai AFTER INSERT ON sys_role_hierarchy FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_hierarchy';
DROP TRIGGER IF EXISTS trg_sys_role_hierarchy_au;
CREATE TRIGGER trg_sys_role_hierarchy_au AFTER UPDATE ON sys_role_hierarchy FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_hierarchy';
DROP TRIGGER IF EXISTS trg_sys_role_hierarchy_ad;
CREATE TRIGGER trg_sys_role_hierarchy_ad AFTER DELETE ON sys_role_hierarchy FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_hierarchy';
DROP TRIGGER IF EXISTS trg_sys_role_permission_ai;
CREATE TRIGGER trg_sys_role_permission_ai AFTER INSERT ON sys_role_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_permission';
DROP TRIGGER IF EXISTS trg_sys_role_permission_au;
CREATE TRIGGER trg_sys_role_permission_au AFTER UPDATE ON sys_role_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_permission';
DROP TRIGGER IF EXISTS trg_sys_role_permission_ad;
CREATE TRIGGER trg_sys_role_permission_ad AFTER DELETE ON sys_role_permission FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_role_permission';
DROP TRIGGER IF EXISTS trg_sys_user_ai;
CREATE TRIGGER trg_sys_user_ai AFTER INSERT ON sys_user FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user';
DROP TRIGGER IF EXISTS trg_sys_user_au;
CREATE TRIGGER trg_sys_user_au AFTER UPDATE ON sys_user FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user';
DROP TRIGGER IF EXISTS trg_sys_user_ad;
CREATE TRIGGER trg_sys_user_ad AFTER DELETE ON sys_user FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user';
DROP TRIGGER IF EXISTS trg_sys_user_role_ai;
CREATE TRIGGER trg_sys_user_role_ai AFTER INSERT ON sys_user_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user_role';
DROP TRIGGER IF EXISTS trg_sys_user_role_au;
CREATE TRIGGER trg_sys_user_role_au AFTER UPDATE ON sys_user_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user_role';
DROP TRIGGER IF EXISTS trg_sys_user_role_ad;
CREATE TRIGGER trg_sys_user_role_ad AFTER DELETE ON sys_user_role FOR EACH ROW
    UPDATE sys_data_version SET version = UUID_SHORT() WHERE table_name = 'sys_user_role';
