package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddNfrIdentityLoggingTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** NFR-11 接入应用菜单切换分层日志与密码不入日志：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedNfrIdentityLoggingTests extends DddNfrIdentityLoggingTests {}
