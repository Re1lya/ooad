package com.cdwy.permission.cache;

import com.cdwy.permission.fr.Fr27AppCurrentIdentityTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-27 接入应用身份查询：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，结构化路线重跑同一组测试。 */
@ReadCacheEnabled
public class CachedFr27AppCurrentIdentityTests extends Fr27AppCurrentIdentityTests {}
