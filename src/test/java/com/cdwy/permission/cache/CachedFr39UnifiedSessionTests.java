package com.cdwy.permission.cache;

import com.cdwy.permission.fr.Fr39UnifiedSessionTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-39 统一会话：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，结构化路线重跑同一组测试。 */
@ReadCacheEnabled
public class CachedFr39UnifiedSessionTests extends Fr39UnifiedSessionTests {}
