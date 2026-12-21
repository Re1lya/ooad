package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddFr51AppAllApiPermissionsTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-51 接入应用全部后端权限码：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedFr51AppAllApiPermissionsTests extends DddFr51AppAllApiPermissionsTests {}
