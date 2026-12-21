package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddFr33AppFrontendPermissionCheckTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-33 前端权限码校验：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedFr33AppFrontendPermissionCheckTests extends DddFr33AppFrontendPermissionCheckTests {}
