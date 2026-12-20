-- 互斥职责（SSD）上限：sys_rbac_constraint.maximum 对 SSD 规则改为“最多可同时持有的成员数”，空值按 1（两两互斥）。
-- 此前 SSD 规则忽略 maximum，接口可能存入任意数值；在切换新镜像之前执行，把已有 SSD 规则恢复为两两互斥，行为与升级前一致。
-- 表结构不变；可重复执行。
UPDATE sys_rbac_constraint SET maximum = NULL WHERE kind = 'SSD' AND maximum IS NOT NULL;
