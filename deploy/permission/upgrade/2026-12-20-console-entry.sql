-- 原管理控制台（/ui/）已删除：内置应用 rbac 的入口改为权限台账。可重复执行。
UPDATE biz_system SET base_url = '/access-registry/' WHERE code = 'rbac' AND base_url = '/ui/';
