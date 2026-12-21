package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddFr32AppLogoutTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-32 接入应用退出：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedFr32AppLogoutTests extends DddFr32AppLogoutTests {}
