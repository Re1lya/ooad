package com.cdwy.permission.cache;

import com.cdwy.permission.fr.Fr37AppCorsTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-37 浏览器跨域：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，结构化路线重跑同一组测试。 */
@ReadCacheEnabled
public class CachedFr37AppCorsTests extends Fr37AppCorsTests {}
