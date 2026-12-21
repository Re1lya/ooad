package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddFr28AppUserLookupTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-28 统一身份人员查询：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedFr28AppUserLookupTests extends DddFr28AppUserLookupTests {}
