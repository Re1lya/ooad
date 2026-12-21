package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddFr27AppCurrentIdentityTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-27 接入应用身份查询：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedFr27AppCurrentIdentityTests extends DddFr27AppCurrentIdentityTests {}
