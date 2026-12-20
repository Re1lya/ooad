-- 工作台改为每个登录用户自带的页面，不再是 rbac 应用的菜单权限，它用到的系统信息接口改为只需登录。
-- 删除原菜单“工作台”（rbac.overview）及其角色授权、接口绑定，以及不再登记的接口 GET /api/system-info。可重复执行。
-- 回退到旧镜像时，旧版本启动登记会重新建立这个菜单和接口，并授予内置管理员角色。
DELETE rp FROM sys_role_permission rp
  JOIN sys_permission p ON p.id = rp.permission_id
  JOIN biz_system s ON s.id = p.system_id
 WHERE s.code = 'rbac' AND p.code = 'rbac.overview';
DELETE pa FROM permission_api pa
  JOIN sys_permission p ON p.id = pa.permission_id
  JOIN biz_system s ON s.id = p.system_id
 WHERE s.code = 'rbac' AND p.code = 'rbac.overview';
DELETE pa FROM permission_api pa
  JOIN api_resource r ON r.id = pa.resource_id
  JOIN biz_system s ON s.id = r.system_id
 WHERE s.code = 'rbac' AND r.method = 'GET' AND r.path = '/api/system-info';
DELETE p FROM sys_permission p
  JOIN biz_system s ON s.id = p.system_id
 WHERE s.code = 'rbac' AND p.code = 'rbac.overview';
DELETE r FROM api_resource r
  JOIN biz_system s ON s.id = r.system_id
 WHERE s.code = 'rbac' AND r.method = 'GET' AND r.path = '/api/system-info';
