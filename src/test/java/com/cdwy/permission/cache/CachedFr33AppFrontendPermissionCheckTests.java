package com.cdwy.permission.cache;

import com.cdwy.permission.fr.Fr33AppFrontendPermissionCheckTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-33 前端权限码校验：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，结构化路线重跑同一组测试。 */
@ReadCacheEnabled
public class CachedFr33AppFrontendPermissionCheckTests extends Fr33AppFrontendPermissionCheckTests {}
