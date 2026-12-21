package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddFr35AppDepartmentDirectoryTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-35 部门目录查询：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedFr35AppDepartmentDirectoryTests extends DddFr35AppDepartmentDirectoryTests {}
