package com.cdwy.permission.cache;

import com.cdwy.permission.fr.Fr51AppAllApiPermissionsTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-51 接入应用全部后端权限码：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，结构化路线重跑同一组测试。 */
@ReadCacheEnabled
public class CachedFr51AppAllApiPermissionsTests extends Fr51AppAllApiPermissionsTests {}
