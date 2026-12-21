package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddFr31AppLoginTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-31 接入应用登录：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedFr31AppLoginTests extends DddFr31AppLoginTests {}
