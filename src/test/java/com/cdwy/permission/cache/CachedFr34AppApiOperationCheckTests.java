package com.cdwy.permission.cache;

import com.cdwy.permission.fr.Fr34AppApiOperationCheckTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-34 接口调用权限校验：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，结构化路线重跑同一组测试。 */
@ReadCacheEnabled
public class CachedFr34AppApiOperationCheckTests extends Fr34AppApiOperationCheckTests {}
