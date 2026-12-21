package com.cdwy.permission.cache;

import com.cdwy.permission.fr.Fr28AppUserLookupTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-28 统一身份人员查询：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，结构化路线重跑同一组测试。 */
@ReadCacheEnabled
public class CachedFr28AppUserLookupTests extends Fr28AppUserLookupTests {}
