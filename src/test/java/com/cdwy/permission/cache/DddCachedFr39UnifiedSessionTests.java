package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddFr39UnifiedSessionTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-39 统一会话：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedFr39UnifiedSessionTests extends DddFr39UnifiedSessionTests {}
